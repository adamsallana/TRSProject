package com.trsproject.android

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

@OptIn(kotlin.time.ExperimentalTime::class) // UserSession/UserInfo use kotlin.time.Instant
/** Shared setup for tests that run the app against a [MockWebServer] instead of real servers. */
internal object TestBackend {
    const val USER_ID = "11111111-2222-3333-4444-555555555555"

    fun baseUrl(server: MockWebServer): String = server.url("/").toString().removeSuffix("/")

    /** Supabase client pointed at [server], with a session kept in memory only. */
    fun supabaseClient(server: MockWebServer, signedIn: Boolean = false): SupabaseClient {
        val client = createSupabaseClient(supabaseUrl = baseUrl(server), supabaseKey = "test-anon-key") {
            httpEngine = OkHttp.create()
            install(Auth) {
                sessionManager = MemorySessionManager()
                codeVerifierCache = MemoryCodeVerifierCache()
                autoLoadFromStorage = false
                alwaysAutoRefresh = false
                enableLifecycleCallbacks = false
            }
            install(Postgrest)
        }
        if (signedIn) {
            runBlocking {
                client.auth.importSession(
                    UserSession(
                        accessToken = "test-access-token",
                        refreshToken = "test-refresh-token",
                        expiresIn = 3600,
                        tokenType = "bearer",
                        user = UserInfo(aud = "authenticated", id = USER_ID)
                    ),
                    autoRefresh = false
                )
            }
        }
        return client
    }

    fun json(code: Int, body: String): MockResponse = MockResponse()
        .setResponseCode(code)
        .setHeader("Content-Type", "application/json")
        .setBody(body)
}
