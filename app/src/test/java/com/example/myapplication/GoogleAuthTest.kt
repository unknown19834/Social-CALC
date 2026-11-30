package com.example.myapplication

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for Google Auth configuration, nonce generation, and user profile formatting. */
class GoogleAuthTest {

    @Test
    fun userInitials_usesFirstAndLastWord() {
        val user = GoogleUser(email = "ada@gmail.com", displayName = "Ada Lovelace")
        assertEquals("AL", user.initials)
    }

    @Test
    fun userInitials_fallsBackToEmailWhenNameBlank() {
        val user = GoogleUser(email = "mateusz@gmail.com", displayName = "")
        assertEquals("MA", user.initials)
    }

    @Test
    fun displayNameFromEmail_formatsHumanReadableName() {
        assertEquals("Mateusz Kowalski", GoogleAuthClient.displayNameFromEmail("mateusz.kowalski@gmail.com"))
        assertEquals("Alex Dev", GoogleAuthClient.displayNameFromEmail("alex_dev@gmail.com"))
        assertEquals("Google User", GoogleAuthClient.displayNameFromEmail("@gmail.com"))
    }

    @Test
    fun isConfigured_rejectsBlankAndPlaceholder() {
        assertFalse(GoogleAuthClient.isConfigured(""))
        assertFalse(GoogleAuthClient.isConfigured("   "))
        assertFalse(GoogleAuthClient.isConfigured("YOUR_WEB_CLIENT_ID.apps.googleusercontent.com"))
        assertTrue(GoogleAuthClient.isConfigured("1234567890-abc.apps.googleusercontent.com"))
    }

    @Test
    fun generateSecureNonce_producesUniqueHexStrings() {
        val first = GoogleAuthClient.generateSecureNonce(32)
        val second = GoogleAuthClient.generateSecureNonce(32)
        assertEquals(64, first.length)
        assertTrue(first.matches(Regex("[0-9a-f]{64}")))
        assertNotEquals(first, second)
    }
}
