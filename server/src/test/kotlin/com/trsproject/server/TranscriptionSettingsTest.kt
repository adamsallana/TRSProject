package com.trsproject.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TranscriptionSettingsTest {

    @Test
    fun `missing or unknown values fall back to defaults`() {
        assertEquals(TranscriptionSettings(), TranscriptionSettings.from(null, null))
        assertEquals(TranscriptionSettings(), TranscriptionSettings.from("whisper\"/><Hangup/>", "maybe"))
    }

    @Test
    fun `parses engine case-insensitively and partial flag`() {
        val settings = TranscriptionSettings.from(" Deepgram ", "FALSE")
        assertEquals(TranscriptionEngine.DEEPGRAM, settings.engine)
        assertFalse(settings.partialResults)
    }

    @Test
    fun `query round-trips`() {
        val settings = TranscriptionSettings(TranscriptionEngine.DEEPGRAM, partialResults = false)
        assertEquals("engine=deepgram&partial=false", settings.toQuery())
        assertEquals(settings, TranscriptionSettings.from("deepgram", "false"))
    }

    @Test
    fun `realtime TwiML uses the engine's speech model and partial flag`() {
        val google = realtimeTwiml(TranscriptionSettings())
        assertTrue("transcriptionEngine=\"google\"" in google)
        assertTrue("speechModel=\"telephony\"" in google)
        assertTrue("partialResults=\"true\"" in google)

        val deepgram = realtimeTwiml(TranscriptionSettings(TranscriptionEngine.DEEPGRAM, partialResults = false))
        assertTrue("transcriptionEngine=\"deepgram\"" in deepgram)
        assertTrue("speechModel=\"nova-3\"" in deepgram)
        assertTrue("partialResults=\"false\"" in deepgram)
        assertTrue("/api/transcription-callback?engine=deepgram&amp;partial=false\"" in deepgram)
    }

    @Test
    fun `gather TwiML uses each engine's Gather model`() {
        val google = gatherTwiml(TranscriptionSettings())
        assertTrue("speechModel=\"phone_call\"" in google)
        assertTrue("enhanced=\"true\"" in google)

        val deepgram = gatherTwiml(TranscriptionSettings(TranscriptionEngine.DEEPGRAM))
        assertTrue("speechModel=\"deepgram_nova-3\"" in deepgram)
        assertFalse("enhanced=" in deepgram)
    }

    @Test
    fun `gather TwiML drops the partial callback when partials are off and keeps settings in URLs`() {
        assertTrue("partialResultCallback=" in gatherTwiml(TranscriptionSettings()))

        val off = gatherTwiml(TranscriptionSettings(TranscriptionEngine.DEEPGRAM, partialResults = false))
        assertFalse("partialResultCallback" in off)
        assertTrue("/api/twilio-speech-callback?engine=deepgram&amp;partial=false\"" in off)
        assertTrue("/api/twiml/gather?engine=deepgram&amp;partial=false</Redirect>" in off)
        // Raw '&' would make the TwiML invalid XML
        assertFalse(Regex("&(?!amp;)").containsMatchIn(off))
    }
}
