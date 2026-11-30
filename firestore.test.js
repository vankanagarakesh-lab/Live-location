const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const REQUESTER_UID = "john_requester_123";
const TARGET_UID = "alex_target_456";
const INTRUDER_UID = "eve_intruder_789";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any LiveLocate collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(TARGET_UID).get());
  await assertFails(unauth.collection("identity_lookup").doc("abc123").get());
  await assertFails(unauth.collection("location_requests").doc("token_123456789012").get());
  await assertFails(unauth.collection("location_permissions").doc(`${REQUESTER_UID}__${TARGET_UID}`).get());
  await assertFails(unauth.collection("location_sessions").doc(TARGET_UID).get());
  await assertFails(unauth.collection("latest_locations").doc(TARGET_UID).get());
});

test("User profile & identity_lookup enforce PII isolation and zero list scraping", async () => {
  const targetDb = testEnv.authenticatedContext(TARGET_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    targetDb.collection("users").doc(TARGET_UID).set({
      userId: TARGET_UID,
      displayName: "Alex Rivera",
      email: "alex@example.com",
      phoneNumber: "+919876543210",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Intruder cannot read target's PII or list users
  await assertFails(intruderDb.collection("users").doc(TARGET_UID).get());
  await assertFails(intruderDb.collection("users").get());

  // Hash lookup allows exact get, forbids list enumeration
  const hashId = "a".repeat(64);
  await assertSucceeds(
    targetDb.collection("identity_lookup").doc(hashId).set({
      userId: TARGET_UID,
      displayName: "Alex Rivera",
      identifierType: "PHONE",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(intruderDb.collection("identity_lookup").doc(hashId).get());
  await assertFails(intruderDb.collection("identity_lookup").get());
});

test("Location requests and persistent permissions enforce consent and revocation", async () => {
  const johnDb = testEnv.authenticatedContext(REQUESTER_UID).firestore();
  const alexDb = testEnv.authenticatedContext(TARGET_UID).firestore();
  const eveDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();
  const now = new Date(Date.now() - 5000);
  const token = "req_token_9876543210";

  // John creates a pending consent request
  await assertSucceeds(
    johnDb.collection("location_requests").doc(token).set({
      requesterId: REQUESTER_UID,
      requesterName: "John",
      requesterContact: "john@example.com",
      targetHint: "+91 98765 43210",
      targetId: "",
      status: "PENDING",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Filtered list query succeeds; unfiltered list fails
  await assertSucceeds(
    johnDb.collection("location_requests").where("requesterId", "==", REQUESTER_UID).get()
  );
  await assertFails(johnDb.collection("location_requests").get());

  // Before authorization exists, checking deterministic permission doc returns cleanly (does not throw PERMISSION_DENIED)
  const permId = `${REQUESTER_UID}__${TARGET_UID}`;
  await assertSucceeds(johnDb.collection("location_permissions").doc(permId).get());

  // Before authorization exists, John CANNOT read Alex's session or latest location!
  await assertFails(johnDb.collection("location_sessions").doc(TARGET_UID).get());
  await assertFails(johnDb.collection("latest_locations").doc(TARGET_UID).get());

  // Alex opens the request, approves it, and creates ACTIVE permission
  await assertSucceeds(
    alexDb.collection("location_requests").doc(token).update({
      targetId: TARGET_UID,
      status: "APPROVED",
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Terminal state locking: request cannot be modified again after APPROVED
  await assertFails(
    alexDb.collection("location_requests").doc(token).update({
      targetId: TARGET_UID,
      status: "DECLINED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Intruder cannot forge permission on behalf of Alex
  await assertFails(
    eveDb.collection("location_permissions").doc(permId).set({
      requesterId: INTRUDER_UID,
      requesterName: "Eve",
      requesterContact: "eve@example.com",
      targetId: TARGET_UID,
      targetName: "Alex",
      targetContact: "alex@example.com",
      status: "ACTIVE",
      requestToken: token,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    alexDb.collection("location_permissions").doc(permId).set({
      requesterId: REQUESTER_UID,
      requesterName: "John",
      requesterContact: "john@example.com",
      targetId: TARGET_UID,
      targetName: "Alex",
      targetContact: "alex@example.com",
      status: "ACTIVE",
      requestToken: token,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alex starts Foreground Location Service -> creates session & pushes real GPS
  await assertSucceeds(
    alexDb.collection("location_sessions").doc(TARGET_UID).set({
      targetId: TARGET_UID,
      status: "ACTIVE",
      deviceId: "pixel_device_01",
      startedAt: now,
      lastUpdateAt: now,
      lastHeartbeatAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    alexDb.collection("latest_locations").doc(TARGET_UID).set({
      targetId: TARGET_UID,
      latitude: 13.0827,
      longitude: 80.2707,
      accuracy: 8.0,
      speed: 4.2,
      heading: 120.0,
      gpsTimestamp: 1732960000000,
      trail: [{ lat: 13.0827, lng: 80.2707, ts: 1732960000000 }],
      updatedAt: now,
    })
  );

  // Now John (with ACTIVE authorization) CAN read Alex's session & latest location!
  await assertSucceeds(johnDb.collection("location_sessions").doc(TARGET_UID).get());
  await assertSucceeds(johnDb.collection("latest_locations").doc(TARGET_UID).get());

  // Eve (NO authorization) STILL CANNOT read Alex's session or latest location!
  await assertFails(eveDb.collection("location_sessions").doc(TARGET_UID).get());
  await assertFails(eveDb.collection("latest_locations").doc(TARGET_UID).get());

  // Alex taps Revoke Access -> status = REVOKED
  const revokeTs = new Date(Date.now() - 500);
  await assertSucceeds(
    alexDb.collection("location_permissions").doc(permId).update({
      status: "REVOKED",
      revokedAt: revokeTs,
      updatedAt: revokeTs,
    })
  );

  // Immediately after revoke, John CANNOT read Alex's session or latest location!
  await assertFails(johnDb.collection("location_sessions").doc(TARGET_UID).get());
  await assertFails(johnDb.collection("latest_locations").doc(TARGET_UID).get());
});

test("Latest location rejects invalid GPS bounds, oversized trail, and future timestamps", async () => {
  const alexDb = testEnv.authenticatedContext(TARGET_UID).firestore();
  const now = new Date(Date.now() - 1000);

  // Invalid latitude > 90
  await assertFails(
    alexDb.collection("latest_locations").doc(TARGET_UID).set({
      targetId: TARGET_UID,
      latitude: 120.0,
      longitude: 80.2707,
      accuracy: 8.0,
      speed: 0.0,
      heading: 0.0,
      gpsTimestamp: 1732960000000,
      trail: [],
      updatedAt: now,
    })
  );

  // Oversized trail > 25 points
  const bigTrail = Array.from({ length: 26 }, (_, i) => ({
    lat: 13.0 + i * 0.001,
    lng: 80.0,
    ts: 1732960000000 + i * 1000,
  }));
  await assertFails(
    alexDb.collection("latest_locations").doc(TARGET_UID).set({
      targetId: TARGET_UID,
      latitude: 13.0827,
      longitude: 80.2707,
      accuracy: 8.0,
      speed: 0.0,
      heading: 0.0,
      gpsTimestamp: 1732960000000,
      trail: bigTrail,
      updatedAt: now,
    })
  );

  // Future timestamp
  await assertFails(
    alexDb.collection("latest_locations").doc(TARGET_UID).set({
      targetId: TARGET_UID,
      latitude: 13.0827,
      longitude: 80.2707,
      accuracy: 8.0,
      speed: 0.0,
      heading: 0.0,
      gpsTimestamp: 1732960000000,
      trail: [],
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});
