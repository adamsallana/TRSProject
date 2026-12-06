package com.trsproject.android

import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trsproject.android.data.remote.SupabaseService
import com.trsproject.android.network.CallService
import com.trsproject.android.ui.screens.AUTH_ERROR_TAG
import com.trsproject.android.ui.screens.INVALID_CREDENTIALS_MESSAGE
import com.trsproject.android.ui.theme.TRSProjectTheme
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections

/**
 * Integration tests for Auth -> backend: the real [MainApp] UI talks to a Supabase client whose
 * requests go to a local [MockWebServer] standing in for the Supabase project.
 *
 * Covers: register/login send the correct request; success moves the user to Home; a 401 or bad
 * credentials keeps the user on the Auth screen and shows an error there.
 *
 * Run with: ./gradlew connectedDebugAndroidTest (needs an emulator or device).
 */
@RunWith(AndroidJUnit4::class)
class AuthIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var server: MockWebServer
    private lateinit var supabase: SupabaseClient

    /** Requests the app sent to the Supabase auth API (/auth/v1/...), in order. */
    private val authRequests = Collections.synchronizedList(mutableListOf<CapturedRequest>())

    /** What the mock backend answers to sign-in and sign-up; each test sets the one it needs. */
    @Volatile private var signInResponse: MockResponse = jsonResponse(404, "{}")
    @Volatile private var signUpResponse: MockResponse = jsonResponse(404, "{}")

    private data class CapturedRequest(
        val method: String,
        val path: String,
        val apiKey: String?,
        val body: JsonObject
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.startsWith("/auth/v1/")) {
                    val bodyText = request.body.readUtf8()
                    authRequests += CapturedRequest(
                        method = request.method.orEmpty(),
                        path = path,
                        apiKey = request.getHeader("apikey"),
                        body = if (bodyText.isBlank()) JsonObject(emptyMap())
                        else Json.parseToJsonElement(bodyText).jsonObject
                    )
                }
                return when {
                    path.startsWith("/auth/v1/token?grant_type=password") -> signInResponse
                    path.startsWith("/auth/v1/signup") -> signUpResponse
                    path.startsWith("/auth/v1/user") -> jsonResponse(200, USER_JSON)
                    // Home loads the profile and contacts after sign-in; an empty table is fine
                    path.startsWith("/rest/v1/") -> jsonResponse(200, "[]")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val baseUrl = server.url("/").toString().removeSuffix("/")

        supabase = createSupabaseClient(supabaseUrl = baseUrl, supabaseKey = TEST_ANON_KEY) {
            httpEngine = OkHttp.create()
            install(Auth) {
                // Keep each test's session in memory so tests can't leak sign-ins into each other
                sessionManager = MemorySessionManager()
                codeVerifierCache = MemoryCodeVerifierCache()
                autoLoadFromStorage = false
                alwaysAutoRefresh = false
                enableLifecycleCallbacks = false
            }
            install(Postgrest)
        }
        SupabaseService.setClientForTesting(supabase)

        composeRule.setContent {
            TRSProjectTheme {
                // Point the call server at the mock too, so signing in never reaches the real one
                MainApp(callService = CallService(baseUrl))
            }
        }
    }

    @After
    fun tearDown() {
        SupabaseService.setClientForTesting(null)
        runBlocking { supabase.close() }
        server.shutdown()
    }

    // ---- Login ----

    @Test
    fun login_sendsPasswordGrantRequestWithCredentials() {
        signInResponse = jsonResponse(200, SESSION_JSON)

        signIn(email = "  user@example.com ", password = "hunter22")
        waitForHome()

        val request = singleAuthRequest("/auth/v1/token?grant_type=password")
        assertEquals("POST", request.method)
        assertEquals(TEST_ANON_KEY, request.apiKey)
        // The email is trimmed before it's sent; the password is sent exactly as typed
        assertEquals("user@example.com", request.body.string("email"))
        assertEquals("hunter22", request.body.string("password"))
    }

    @Test
    fun login_success_movesUserToHome() {
        signInResponse = jsonResponse(200, SESSION_JSON)

        signIn(email = "user@example.com", password = "hunter22")
        waitForHome()

        composeRule.onNodeWithText("Welcome Back").assertDoesNotExist()
        composeRule.onNodeWithTag(AUTH_ERROR_TAG).assertDoesNotExist()
        assertEquals(TEST_USER_ID, supabase.auth.currentUserOrNull()?.id)
    }

    @Test
    fun login_401_showsErrorOnAuthScreen() {
        signInResponse = jsonResponse(
            401,
            """{"code":401,"error_code":"invalid_credentials","msg":"Invalid login credentials"}"""
        )

        signIn(email = "user@example.com", password = "wrong-password")
        waitForAuthError()

        composeRule.onNodeWithTag(AUTH_ERROR_TAG).assertTextEquals(INVALID_CREDENTIALS_MESSAGE)
        assertStillOnAuthScreen()
    }

    @Test
    fun login_badCredentials_showsErrorOnAuthScreen() {
        // What Supabase actually returns for a wrong email/password
        signInResponse = jsonResponse(
            400,
            """{"code":400,"error_code":"invalid_credentials","msg":"Invalid login credentials"}"""
        )

        signIn(email = "user@example.com", password = "wrong-password")
        waitForAuthError()

        composeRule.onNodeWithTag(AUTH_ERROR_TAG).assertTextEquals(INVALID_CREDENTIALS_MESSAGE)
        assertStillOnAuthScreen()
    }

    @Test
    fun login_error_doesNotShowRequestDetails() {
        signInResponse = jsonResponse(
            401,
            """{"code":401,"error_code":"invalid_credentials","msg":"Invalid login credentials"}"""
        )

        signIn(email = "user@example.com", password = "wrong-password")
        waitForAuthError()

        // The raw Supabase exception text lists the request headers, including the API key
        composeRule.onNodeWithText(TEST_ANON_KEY, substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("URL:", substring = true).assertDoesNotExist()
    }

    @Test
    fun login_serverUnavailable503_showsErrorOnAuthScreen() {
        signInResponse = MockResponse()
            .setResponseCode(503)
            .setHeader("Content-Type", "text/html")
            .setBody("<html><body>Service Unavailable</body></html>")

        signIn(email = "user@example.com", password = "hunter22")
        waitForAuthError()

        assertStillOnAuthScreen()
        // A readable message, not the raw response or request details
        composeRule.onNodeWithText("<html", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText(TEST_ANON_KEY, substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("URL:", substring = true).assertDoesNotExist()
    }

    // ---- Register ----

    @Test
    fun register_sendsSignupRequestWithCredentialsAndName() {
        signUpResponse = jsonResponse(200, SESSION_JSON)

        register(name = " Test User ", email = " new@example.com ", password = "hunter22")
        waitForHome()

        val request = singleAuthRequest("/auth/v1/signup")
        assertEquals("POST", request.method)
        assertEquals(TEST_ANON_KEY, request.apiKey)
        assertEquals("new@example.com", request.body.string("email"))
        assertEquals("hunter22", request.body.string("password"))
        assertEquals("Test User", request.body["data"]?.jsonObject?.string("full_name"))
    }

    @Test
    fun register_success_movesUserToHome() {
        // Email confirmation off: Supabase returns a session right away, so the user is signed in
        signUpResponse = jsonResponse(200, SESSION_JSON)

        register(name = "Test User", email = "new@example.com", password = "hunter22")
        waitForHome()

        composeRule.onNodeWithText("Create Account").assertDoesNotExist()
        assertEquals(TEST_USER_ID, supabase.auth.currentUserOrNull()?.id)
    }

    @Test
    fun register_rejected_showsErrorOnAuthScreen() {
        signUpResponse = jsonResponse(
            422,
            """{"code":422,"error_code":"user_already_exists","msg":"User already registered"}"""
        )

        register(name = "Test User", email = "taken@example.com", password = "hunter22")
        waitForAuthError()

        composeRule.onNodeWithTag(AUTH_ERROR_TAG).assertTextEquals("User already registered")
        composeRule.onNodeWithText("Create Account").assertIsDisplayed()
        assertNull(supabase.auth.currentUserOrNull())
    }

    // ---- Helpers ----

    private fun signIn(email: String, password: String) {
        composeRule.onNodeWithText("Email Address").performTextInput(email)
        composeRule.onNodeWithText("Password").performTextInput(password)
        composeRule.onNodeWithText("Sign In").performClick()
    }

    private fun register(name: String, email: String, password: String) {
        composeRule.onNodeWithText("Don't have an account? Sign Up").performClick()
        composeRule.onNodeWithText("Full Name").performTextInput(name)
        composeRule.onNodeWithText("Email Address").performTextInput(email)
        composeRule.onNodeWithText("Password").performTextInput(password)
        composeRule.onNodeWithText("Confirm Password").performTextInput(password)
        composeRule.onNodeWithText("Sign Up").performClick()
    }

    /** Home is showing when the bottom bar's Contacts tab exists and is selected. */
    private fun waitForHome() = waitFor("the Home screen") {
        composeRule.hasNode(hasText("Contacts") and isSelected())
    }

    private fun waitForAuthError() = waitFor("an error on the Auth screen") {
        composeRule.hasNode(hasTestTag(AUTH_ERROR_TAG))
    }

    /** Like waitUntil, but a timeout reports what the backend received and what's on screen. */
    private fun waitFor(what: String, condition: () -> Boolean) {
        try {
            composeRule.waitUntil(TIMEOUT_MS, condition)
        } catch (e: ComposeTimeoutException) {
            throw AssertionError(
                "Timed out waiting for $what.\nAuth requests: $authRequests\nScreen:\n" +
                    composeRule.onRoot().printToString(),
                e
            )
        }
    }

    private fun assertStillOnAuthScreen() {
        composeRule.onNodeWithText("Welcome Back").assertIsDisplayed()
        composeRule.onNodeWithText("Sign In").assertIsDisplayed()
        assertNull(supabase.auth.currentUserOrNull())
    }

    private fun singleAuthRequest(path: String): CapturedRequest {
        val matching = synchronized(authRequests) { authRequests.filter { it.path == path } }
        assertEquals("Expected exactly one request to $path, got: $authRequests", 1, matching.size)
        return matching.single()
    }

    private fun SemanticsNodeInteractionsProvider.hasNode(
        matcher: SemanticsMatcher
    ): Boolean = onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.content

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val TEST_ANON_KEY = "test-anon-key"
        const val TEST_USER_ID = "11111111-2222-3333-4444-555555555555"

        val USER_JSON = """
            {"id":"$TEST_USER_ID","aud":"authenticated","role":"authenticated",
             "email":"user@example.com","app_metadata":{},"user_metadata":{}}
        """.trimIndent()

        val SESSION_JSON = """
            {"access_token":"test-access-token","token_type":"bearer","expires_in":3600,
             "refresh_token":"test-refresh-token","user":$USER_JSON}
        """.trimIndent()

        fun jsonResponse(code: Int, body: String): MockResponse = MockResponse()
            .setResponseCode(code)
            .setHeader("Content-Type", "application/json")
            .setBody(body)
    }
}
