package com.trsproject.android

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trsproject.android.network.CallService
import com.trsproject.android.ui.screens.OutgoingCallScreen
import com.trsproject.android.ui.theme.TRSProjectTheme
import kotlinx.coroutines.flow.emptyFlow
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Network errors -> message: when placing a call fails with a 503, a timeout or a malformed
 * response, the call screen shows the failure and returns the user, without crashing.
 */
@RunWith(AndroidJUnit4::class)
class NetworkErrorIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String
    private val leftCallScreen = AtomicBoolean(false)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = TestBackend.baseUrl(server) // off the main thread: it resolves the host name
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun serverUnavailable503_showsMessage() {
        server.enqueue(MockResponse().setResponseCode(503).setBody("<html>Service Unavailable</html>"))
        placeCallAndExpectFailure()
    }

    @Test
    fun timeout_showsMessage() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        placeCallAndExpectFailure()
    }

    @Test
    fun malformedResponse_showsMessage() {
        server.enqueue(TestBackend.json(200, "{not valid json"))
        placeCallAndExpectFailure()
    }

    private fun placeCallAndExpectFailure() {
        composeRule.setContent {
            TRSProjectTheme {
                OutgoingCallScreen(
                    contactName = "Alex",
                    phoneNumber = "+15555550100",
                    callEvents = emptyFlow(),
                    // Short waits so the timeout case doesn't take a minute
                    callService = CallService(baseUrl, readTimeoutMs = 1_000),
                    lostCallRecoveryMs = 500,
                    onFinished = { leftCallScreen.set(true) }
                )
            }
        }

        composeRule.waitUntil(10_000) {
            composeRule.onAllNodes(hasText("Call failed", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        // The app recovers by leaving the call screen on its own
        composeRule.waitUntil(10_000) { leftCallScreen.get() }
    }
}
