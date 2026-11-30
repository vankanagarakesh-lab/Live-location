package com.example

import com.example.data.LiveLocateRepository
import com.example.data.PermissionStatus
import com.example.data.RequestStatus
import com.example.data.SessionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LiveLocateUnitTest {

    @Test
    fun `hashIdentifier normalizes email case and phone formatting consistently`() {
        val emailHash1 = LiveLocateRepository.hashIdentifier("  Alex.Rivera@Example.com ")
        val emailHash2 = LiveLocateRepository.hashIdentifier("alex.rivera@example.com")
        assertNotNull(emailHash1)
        assertEquals(64, emailHash1!!.length)
        assertEquals(emailHash1, emailHash2)

        val phoneHash1 = LiveLocateRepository.hashIdentifier("+91 98765-43210")
        val phoneHash2 = LiveLocateRepository.hashIdentifier("+919876543210")
        assertNotNull(phoneHash1)
        assertEquals(phoneHash1, phoneHash2)
        assertNotEquals(emailHash1, phoneHash1)

        assertNull(LiveLocateRepository.hashIdentifier("123"))
    }

    @Test
    fun `extractTokenFromInput parses https app link and custom scheme deep link`() {
        val httpsToken = LiveLocateRepository.extractTokenFromInput("https://livelocate.app/request/AbCdEf1234567890?ref=share")
        val schemeToken = LiveLocateRepository.extractTokenFromInput("livelocate://request/AbCdEf1234567890")
        assertEquals("AbCdEf1234567890", httpsToken)
        assertEquals("AbCdEf1234567890", schemeToken)
    }

    @Test
    fun `safe enum parsing falls back gracefully on unknown values`() {
        assertEquals(RequestStatus.PENDING, RequestStatus.safeParse("UNKNOWN"))
        assertEquals(PermissionStatus.REVOKED, PermissionStatus.safeParse("UNKNOWN"))
        assertEquals(SessionStatus.OFFLINE, SessionStatus.safeParse("UNKNOWN"))
    }
}
