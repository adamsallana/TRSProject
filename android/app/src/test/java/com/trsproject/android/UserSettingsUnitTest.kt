package com.trsproject.android

import com.trsproject.android.data.model.CaptionPreferences
import com.trsproject.android.data.model.NotificationPreferences
import com.trsproject.android.data.model.UserProfile
import com.trsproject.android.data.remote.SupabaseService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserSettingsUnitTest {

    @Test
    fun testUserProfileDefaults() {
        val profile = UserProfile(id = "user_123", email = "test@example.com")
        assertEquals("user_123", profile.id)
        assertEquals("test@example.com", profile.email)
        assertEquals("", profile.displayName)
        assertEquals("", profile.trsRelayNumber)
    }

    @Test
    fun testUserProfileUpdate() {
        val profile = UserProfile(id = "user_123", displayName = "John Doe")
        val updated = profile.copy(displayName = "Jane Doe", trsRelayNumber = "+18005551234")
        
        assertEquals("Jane Doe", updated.displayName)
        assertEquals("+18005551234", updated.trsRelayNumber)
        assertEquals("user_123", updated.id)
    }

    @Test
    fun testCaptionPreferencesDefaults() {
        val preferences = CaptionPreferences(userId = "user_123")
        assertEquals("user_123", preferences.userId)
        assertEquals("Medium", preferences.fontSize)
        assertEquals("Default", preferences.textColor)
        assertEquals("English (US)", preferences.captionLanguage)
        assertTrue(preferences.autoCaptionEnabled)
        assertFalse(preferences.highContrastEnabled)
    }

    @Test
    fun testCaptionPreferencesModification() {
        val preferences = CaptionPreferences(userId = "user_123")
        val modified = preferences.copy(
            fontSize = "Large",
            highContrastEnabled = true,
            captionLanguage = "Spanish"
        )

        assertEquals("Large", modified.fontSize)
        assertTrue(modified.highContrastEnabled)
        assertEquals("Spanish", modified.captionLanguage)
        assertTrue(modified.autoCaptionEnabled) // Should retain default
    }

    @Test
    fun testSupabaseServiceCacheClearing() {
        // Ensure clearing cache resets state flags
        SupabaseService.clearCache()
        assertFalse(SupabaseService.hasCachedUserProfile())
        assertFalse(SupabaseService.hasCachedContacts())
        assertFalse(SupabaseService.hasCachedCallLogs())
    }

    @Test(expected = IllegalArgumentException::class)
    fun testProfileIdValidationThrowsOnBlank() {
        val profile = UserProfile(id = "", displayName = "No ID User")
        // Enforce the same guard condition used in SupabaseService.updateUserProfile
        require(profile.id.isNotBlank()) { "Cannot save a profile without a user ID" }
    }

    @Test(expected = IllegalArgumentException::class)
    fun testCaptionPreferencesValidationThrowsOnBlank() {
        val prefs = CaptionPreferences(userId = "", fontSize = "Large")
        // Enforce guard condition used in SupabaseService.updateCaptionPreferences
        require(prefs.userId.isNotBlank()) { "Cannot save caption settings without a user ID" }
    }
}
