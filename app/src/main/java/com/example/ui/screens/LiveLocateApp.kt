package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.auth.AuthScreen
import com.example.auth.signOut
import com.example.data.LiveLocatePreferences
import com.example.data.LiveLocateRepository
import com.example.location.LiveLocationService
import com.example.ui.LiveLocateViewModel
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.NavySurface
import com.example.ui.theme.NavySurfaceElevated
import com.example.ui.theme.OfflineRed
import com.example.ui.theme.OnCyanDark
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

enum class LiveLocateTab {
    TRACK, SHARE
}

@Composable
fun LiveLocateApp(
    pendingDeepLinkToken: String?,
    openShareTabRequested: Boolean,
    onDeepLinkConsumed: () -> Unit,
    onShareTabHandled: () -> Unit
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            pendingDeepLinkToken = pendingDeepLinkToken,
            onAuthSuccess = {
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        key(user.uid) {
            AuthenticatedLiveLocateShell(
                currentUserId = user.uid,
                currentUserName = user.displayName ?: user.email?.substringBefore("@") ?: "LiveLocate User",
                currentUserEmail = user.email.orEmpty(),
                pendingDeepLinkToken = pendingDeepLinkToken,
                openShareTabRequested = openShareTabRequested,
                onDeepLinkConsumed = onDeepLinkConsumed,
                onShareTabHandled = onShareTabHandled
            )
        }
    }
}

@Composable
private fun AuthenticatedLiveLocateShell(
    currentUserId: String,
    currentUserName: String,
    currentUserEmail: String,
    pendingDeepLinkToken: String?,
    openShareTabRequested: Boolean,
    onDeepLinkConsumed: () -> Unit,
    onShareTabHandled: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: LiveLocateViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                LiveLocateViewModel(
                    repository = LiveLocateRepository(db),
                    preferences = LiveLocatePreferences(app),
                    currentUserId = currentUserId,
                    currentUserName = currentUserName,
                    currentUserEmail = currentUserEmail
                )
            }
        }
    )

    var selectedTab by remember { mutableStateOf(LiveLocateTab.TRACK) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val selectedTarget by viewModel.selectedTargetPermission.collectAsStateWithLifecycle()
    val watchedSnapshot by viewModel.watchedTargetState.collectAsStateWithLifecycle()
    val lookupQuery by viewModel.lookupQuery.collectAsStateWithLifecycle()
    val isLookingUp by viewModel.isLookingUp.collectAsStateWithLifecycle()
    val lookupError by viewModel.lookupError.collectAsStateWithLifecycle()
    val generatedRequest by viewModel.generatedRequest.collectAsStateWithLifecycle()
    val requesterAuthorizations by viewModel.requesterAuthorizations.collectAsStateWithLifecycle()
    val sentRequests by viewModel.sentRequests.collectAsStateWithLifecycle()
    val targetAuthorizations by viewModel.targetAuthorizations.collectAsStateWithLifecycle()
    val serviceTelemetry by viewModel.serviceTelemetry.collectAsStateWithLifecycle()
    val incomingConsentState by viewModel.incomingConsentState.collectAsStateWithLifecycle()
    val savedPhone by viewModel.savedPhoneNumber.collectAsStateWithLifecycle()
    val staleTimeout by viewModel.staleTimeoutSeconds.collectAsStateWithLifecycle()
    val offlineTimeout by viewModel.offlineTimeoutSeconds.collectAsStateWithLifecycle()

    LaunchedEffect(pendingDeepLinkToken) {
        if (!pendingDeepLinkToken.isNullOrBlank()) {
            selectedTab = LiveLocateTab.SHARE
            viewModel.closeMapViewer()
            viewModel.openConsentLink(pendingDeepLinkToken)
            onDeepLinkConsumed()
        }
    }

    LaunchedEffect(openShareTabRequested) {
        if (openShareTabRequested) {
            selectedTab = LiveLocateTab.SHARE
            viewModel.closeMapViewer()
            onShareTabHandled()
        }
    }

    if (selectedTarget != null) {
        LiveMapViewerScreen(
            snapshot = watchedSnapshot,
            onBack = { viewModel.closeMapViewer() }
        )
    } else {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(NavyBackground)
        ) {
            val useNavigationRail = maxWidth >= 680.dp

            Scaffold(
                containerColor = NavyBackground,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!useNavigationRail) {
                        NavigationBar(
                            containerColor = NavySurface,
                            tonalElevation = 0.dp,
                            modifier = Modifier.navigationBarsPadding()
                        ) {
                            NavigationBarItem(
                                selected = selectedTab == LiveLocateTab.TRACK,
                                onClick = { selectedTab = LiveLocateTab.TRACK },
                                icon = {
                                    Icon(
                                        imageVector = if (selectedTab == LiveLocateTab.TRACK) Icons.Filled.LocationOn else Icons.Outlined.LocationOn,
                                        contentDescription = "Track"
                                    )
                                },
                                label = { Text("Track") },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyanPrimary,
                                    selectedTextColor = CyanPrimary,
                                    indicatorColor = CyanPrimary.copy(alpha = 0.16f),
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag("nav_track_tab")
                            )
                            NavigationBarItem(
                                selected = selectedTab == LiveLocateTab.SHARE,
                                onClick = { selectedTab = LiveLocateTab.SHARE },
                                icon = {
                                    Icon(
                                        imageVector = if (selectedTab == LiveLocateTab.SHARE) Icons.Filled.Security else Icons.Outlined.Security,
                                        contentDescription = "Share"
                                    )
                                },
                                label = {
                                    Text(if (serviceTelemetry.isServiceRunning) "Share (LIVE)" else "Share")
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyanPrimary,
                                    selectedTextColor = CyanPrimary,
                                    indicatorColor = CyanPrimary.copy(alpha = 0.16f),
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag("nav_share_tab")
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = NavySurface,
                            modifier = Modifier
                                .fillMaxHeight()
                                .statusBarsPadding()
                        ) {
                            Spacer(Modifier.height(16.dp))
                            NavigationRailItem(
                                selected = selectedTab == LiveLocateTab.TRACK,
                                onClick = { selectedTab = LiveLocateTab.TRACK },
                                icon = {
                                    Icon(
                                        imageVector = if (selectedTab == LiveLocateTab.TRACK) Icons.Filled.LocationOn else Icons.Outlined.LocationOn,
                                        contentDescription = "Track"
                                    )
                                },
                                label = { Text("Track") },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = CyanPrimary,
                                    selectedTextColor = CyanPrimary,
                                    indicatorColor = CyanPrimary.copy(alpha = 0.16f),
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                )
                            )
                            NavigationRailItem(
                                selected = selectedTab == LiveLocateTab.SHARE,
                                onClick = { selectedTab = LiveLocateTab.SHARE },
                                icon = {
                                    Icon(
                                        imageVector = if (selectedTab == LiveLocateTab.SHARE) Icons.Filled.Security else Icons.Outlined.Security,
                                        contentDescription = "Share"
                                    )
                                },
                                label = { Text("Share") },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = CyanPrimary,
                                    selectedTextColor = CyanPrimary,
                                    indicatorColor = CyanPrimary.copy(alpha = 0.16f),
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                )
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when (selectedTab) {
                            LiveLocateTab.TRACK -> TrackScreen(
                                lookupQuery = lookupQuery,
                                isLookingUp = isLookingUp,
                                lookupError = lookupError,
                                generatedRequest = generatedRequest,
                                authorizationsState = requesterAuthorizations,
                                sentRequestsState = sentRequests,
                                onLookupQueryChange = viewModel::updateLookupQuery,
                                onSubmitLookup = viewModel::submitTrackLookup,
                                onDismissGeneratedRequest = viewModel::dismissGeneratedRequest,
                                onSelectAuthorization = viewModel::selectTargetForMap,
                                onOpenConsentTokenInShare = { token ->
                                    selectedTab = LiveLocateTab.SHARE
                                    viewModel.openConsentLink(token)
                                },
                                onOpenSettings = { showSettingsDialog = true },
                                onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                            )
                            LiveLocateTab.SHARE -> ShareScreen(
                                telemetry = serviceTelemetry,
                                incomingConsentState = incomingConsentState,
                                targetAuthorizationsState = targetAuthorizations,
                                savedPhoneNumber = savedPhone,
                                onOpenConsentLink = viewModel::openConsentLink,
                                onApproveConsent = viewModel::approveConsentRequest,
                                onDeclineConsent = viewModel::declineConsentRequest,
                                onClearConsentState = viewModel::clearIncomingConsent,
                                onRevokePermission = { permId ->
                                    viewModel.revokeAuthorization(permId)
                                },
                                onSavePhoneNumber = viewModel::savePhoneIdentifier,
                                onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSettingsDialog) {
        SettingsAndAccountDialog(
            userName = currentUserName,
            userEmail = currentUserEmail,
            staleSeconds = staleTimeout,
            offlineSeconds = offlineTimeout,
            onDismiss = { showSettingsDialog = false },
            onSaveTimeouts = { stale, offline ->
                viewModel.updateTimeouts(stale, offline)
                showSettingsDialog = false
            },
            onSignOut = {
                showSettingsDialog = false
                if (serviceTelemetry.isServiceRunning) {
                    LiveLocationService.stop(context, revoked = false)
                }
                signOut(credentialManager = credentialManager, scope = scope)
            }
        )
    }
}

@Composable
private fun SettingsAndAccountDialog(
    userName: String,
    userEmail: String,
    staleSeconds: Long,
    offlineSeconds: Long,
    onDismiss: () -> Unit,
    onSaveTimeouts: (Long, Long) -> Unit,
    onSignOut: () -> Unit
) {
    var staleSlider by remember(staleSeconds) { mutableFloatStateOf(staleSeconds.toFloat()) }
    var offlineSlider by remember(offlineSeconds) { mutableFloatStateOf(offlineSeconds.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NavySurfaceElevated,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text("Account & Live Timeouts", color = TextPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    color = NavySurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(userName, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        if (userEmail.isNotBlank()) {
                            Text(userEmail, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        }
                    }
                }

                Text(
                    text = "Stale threshold: ${staleSlider.toLong()}s without GPS/heartbeat",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary
                )
                Slider(
                    value = staleSlider,
                    onValueChange = {
                        staleSlider = it
                        if (offlineSlider < it + 15f) offlineSlider = it + 15f
                    },
                    valueRange = 10f..90f,
                    colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
                )

                Text(
                    text = "Offline threshold: ${offlineSlider.toLong()}s without update",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary
                )
                Slider(
                    value = offlineSlider,
                    onValueChange = {
                        offlineSlider = it.coerceAtLeast(staleSlider + 15f)
                    },
                    valueRange = 25f..300f,
                    colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary)
                )

                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, OfflineRed.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("sign_out_button")
                ) {
                    Text("Sign Out", color = OfflineRed, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveTimeouts(staleSlider.toLong(), offlineSlider.toLong()) },
                colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = OnCyanDark)
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = TextSecondary)
            }
        }
    )
}
