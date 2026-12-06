package com.trsproject.android

import com.trsproject.android.data.model.CallLog
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class CallLogUnitTest {

    @Test
    fun testCallLogDefaults() {
        val callLog = CallLog(id = "log_1", phoneNumber = "+17818690609")
        assertEquals("log_1", callLog.id)
        assertEquals("+17818690609", callLog.phoneNumber)
        assertEquals("OUTGOING", callLog.direction)
        assertEquals("COMPLETED", callLog.status)
        assertEquals(0, callLog.durationSeconds)
    }

    @Test
    fun testCallLogModification() {
        val callLog = CallLog(id = "log_1", phoneNumber = "+17818690609")
        val updated = callLog.copy(
            direction = "INCOMING",
            status = "FAILED",
            durationSeconds = 45,
            contactName = "John Doe"
        )

        assertEquals("INCOMING", updated.direction)
        assertEquals("FAILED", updated.status)
        assertEquals(45, updated.durationSeconds)
        assertEquals("John Doe", updated.contactName)
    }

    @Test
    fun testCallLogSerialization() {
        val callLog = CallLog(
            id = "log_1",
            userId = "user_123",
            callSid = "CA12345",
            contactName = "Jane Doe",
            phoneNumber = "+17818690609",
            direction = "OUTGOING",
            status = "COMPLETED",
            durationSeconds = 120,
            startedAt = "2026-03-30T12:00:00Z"
        )
        val jsonString = Json.encodeToString(callLog)
        assertNotNull(jsonString)

        val decoded = Json.decodeFromString<CallLog>(jsonString)
        assertEquals(callLog, decoded)
    }
}
