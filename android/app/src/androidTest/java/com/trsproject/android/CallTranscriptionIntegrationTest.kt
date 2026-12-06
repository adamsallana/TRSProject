package com.trsproject.android

import android.Manifest
import android.content.Context
import android.media.AudioManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trsproject.android.data.model.CaptionPreferences
import com.trsproject.android.network.CallService
import com.trsproject.android.ui.screens.TranscriptionScreen
import com.trsproject.android.ui.theme.TRSProjectTheme
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.ByteString
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Call state -> transcription, and transcription -> UI, on the live-call screen.
 *
 * Transcription runs on the server: during a call the app opens the captions socket (/transcribe)
 * and streams the microphone to the server (/call-audio). A [MockWebServer] plays the server.
 * "Hold" is the Mute button: it's the control that pauses the user's audio being transcribed.
 */
@RunWith(AndroidJUnit4::class)
class CallTranscriptionIntegrationTest {

    @get:Rule
    // Run effects on the test clock (main thread) like the app does, not on OkHttp/IO threads
    val composeRule = createComposeRule(effectContext = StandardTestDispatcher())

    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String

    private val captionsSocket = AtomicReference<WebSocket?>(null)
    private val micSocket = AtomicReference<WebSocket?>(null)
    private val micBytesReceived = AtomicLong(0)
    private val endCallRequests = AtomicInteger(0)

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName, Manifest.permission.RECORD_AUDIO
        )

        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/transcribe") -> MockResponse().withWebSocketUpgrade(trackOpen(captionsSocket))
                    path.startsWith("/call-audio") -> MockResponse().withWebSocketUpgrade(trackOpen(micSocket) {
                        micBytesReceived.addAndGet(it.size.toLong())
                    })
                    path.startsWith("/api/end-call") -> {
                        endCallRequests.incrementAndGet()
                        TestBackend.json(200, """{"status":"success"}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        baseUrl = TestBackend.baseUrl(server) // off the main thread: it resolves the host name

        composeRule.setContent {
            TRSProjectTheme {
                TranscriptionScreen(
                    contactName = "Alex",
                    callSid = "CA_TEST",
                    initialCaptionPreferences = CaptionPreferences(),
                    callService = CallService(baseUrl)
                )
            }
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---- Call state -> transcription ----

    @Test
    fun activeCall_startsTranscription() {
        waitFor("captions and mic streaming") {
            captionsSocket.get() != null && micBytesReceived.get() > 0 && micInUse()
        }
        composeRule.onNodeWithText("Mic: Live").assertIsDisplayed()
    }

    @Test
    fun hold_pausesTranscription() {
        waitFor("mic streaming") { micBytesReceived.get() > 0 }

        composeRule.onNodeWithContentDescription("Mute").performClick()

        waitFor("mic stream to stop") { micSocket.get() == null && !micInUse() }
        composeRule.onNodeWithText("Mic: Muted").assertIsDisplayed()
    }

    @Test
    fun endCall_stopsTranscriptionAndReleasesMic() {
        waitFor("captions and mic streaming") { captionsSocket.get() != null && micBytesReceived.get() > 0 }

        composeRule.onNodeWithContentDescription("End Call").performClick()

        waitFor("both sockets closed and the mic released") {
            captionsSocket.get() == null && micSocket.get() == null && !micInUse()
        }
        waitFor("the hang-up request") { endCallRequests.get() == 1 }
        assertEquals(1, endCallRequests.get())
    }

    // ---- Transcription -> UI ----

    @Test
    fun partialResults_updateLiveCaption() {
        waitFor("captions socket") { captionsSocket.get() != null }

        sendCaption(id = 1, text = "Hel", isFinal = false)
        waitForText("Hel")
        sendCaption(id = 1, text = "Hello there", isFinal = false)
        waitForText("Hello there")

        // Same bubble updated in place, not a second one
        composeRule.onNodeWithText("Hel").assertDoesNotExist()
    }

    @Test
    fun finalResults_areAddedToTranscript() {
        waitFor("captions socket") { captionsSocket.get() != null }

        sendCaption(id = 1, text = "Hello there", isFinal = true)
        sendCaption(id = 2, text = "How are you", isFinal = true)

        waitForText("Hello there")
        waitForText("How are you")
    }

    // ---- Helpers ----

    /** Server-side listener that keeps [ref] set to the socket while it's open. */
    private fun trackOpen(
        ref: AtomicReference<WebSocket?>,
        onBytes: (ByteString) -> Unit = {}
    ) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) = ref.set(webSocket)
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = onBytes(bytes)
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            ref.compareAndSet(webSocket, null)
            webSocket.close(1000, null)
        }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            ref.compareAndSet(webSocket, null)
        }
    }

    private fun sendCaption(id: Int, text: String, isFinal: Boolean) {
        captionsSocket.get()!!.send(
            """{"type":"transcript","id":$id,"senderName":"Alex","text":"$text","isMe":false,"isFinal":$isFinal}"""
        )
    }

    /** True while this app is recording from the microphone. */
    private fun micInUse(): Boolean {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return audio.activeRecordingConfigurations.isNotEmpty()
    }

    private fun waitForText(text: String) = waitFor("\"$text\" on screen") {
        composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        try {
            composeRule.waitUntil(10_000, condition)
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("Timed out waiting for $what", e)
        }
    }
}
