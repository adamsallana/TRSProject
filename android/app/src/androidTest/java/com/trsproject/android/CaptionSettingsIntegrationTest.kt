package com.trsproject.android

import android.Manifest
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trsproject.android.data.remote.SupabaseService
import com.trsproject.android.network.CallService
import com.trsproject.android.ui.screens.CaptionSettingsScreen
import com.trsproject.android.ui.screens.TranscriptionScreen
import com.trsproject.android.ui.theme.TRSProjectTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Settings -> captions: a caption setting saved on the settings screen changes how captions look
 * on a call, and is still applied after a restart (fresh client, empty cache, loaded from backend).
 */
@RunWith(AndroidJUnit4::class)
class CaptionSettingsIntegrationTest {

    @get:Rule
    // Run effects on the test clock (main thread) like the app does, not on OkHttp/IO threads
    val composeRule = createComposeRule(effectContext = StandardTestDispatcher())

    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String

    /** The caption_settings row as last saved to the mock backend. */
    private val savedRow = AtomicReference<String?>(null)
    private val captionsSocket = AtomicReference<WebSocket?>(null)
    private val screen = mutableStateOf("settings")

    @Before
    fun setUp() {
        // Otherwise the call screen opens the system permission dialog over the app
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName, Manifest.permission.RECORD_AUDIO
        )

        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/rest/v1/caption_settings") && request.method == "POST" -> {
                        val body: JsonElement = Json.parseToJsonElement(request.body.readUtf8())
                        savedRow.set((if (body is JsonArray) body.first() else body).toString())
                        MockResponse().setResponseCode(201)
                    }
                    path.startsWith("/rest/v1/caption_settings") ->
                        TestBackend.json(200, savedRow.get()?.let { "[$it]" } ?: "[]")
                    path.startsWith("/transcribe") -> MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) = captionsSocket.set(webSocket)
                    })
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        baseUrl = TestBackend.baseUrl(server) // off the main thread: it resolves the host name
        SupabaseService.setClientForTesting(TestBackend.supabaseClient(server, signedIn = true))
    }

    @After
    fun tearDown() {
        SupabaseService.setClientForTesting(null)
        server.shutdown()
    }

    @Test
    fun savedCaptionSize_isAppliedToCaptions_afterRestart() {
        val saved = AtomicBoolean(false)
        composeRule.setContent {
            TRSProjectTheme {
                when (screen.value) {
                    "settings" -> CaptionSettingsScreen(onBack = { saved.set(true) })
                    else -> TranscriptionScreen(
                        contactName = "Alex",
                        callService = CallService(baseUrl)
                    )
                }
            }
        }

        // Change the caption size and save
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodes(hasText("Save Caption Settings") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Extra Large").performClick()
        composeRule.onNodeWithText("Save Caption Settings").performScrollTo().performClick()
        composeRule.waitUntil(10_000) { saved.get() }

        // "Restart": a new Supabase client with nothing cached, then a call screen that loads settings
        SupabaseService.setClientForTesting(TestBackend.supabaseClient(server, signedIn = true))
        composeRule.runOnUiThread { screen.value = "call" }

        composeRule.waitUntil(10_000) { captionsSocket.get() != null }
        captionsSocket.get()!!.send("""{"type":"transcript","id":1,"text":"Can you hear me","isFinal":true}""")
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodes(hasText("Can you hear me")).fetchSemanticsNodes().isNotEmpty()
        }

        // "Extra Large" captions are 24sp (default "Medium" is 16sp)
        assertEquals(24.sp, composeRule.onNodeWithText("Can you hear me").fontSize())
    }

    private fun SemanticsNodeInteraction.fontSize() =
        mutableListOf<TextLayoutResult>().also { results ->
            fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        }.first().layoutInput.style.fontSize
}
