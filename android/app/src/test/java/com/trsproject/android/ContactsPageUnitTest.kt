package com.trsproject.android

import com.trsproject.android.data.model.Contact
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ContactsPageUnitTest {

    @Test
    fun testContactDefaults() {
        val contact = Contact(id = "contact_1")
        assertEquals("contact_1", contact.id)
        assertEquals("", contact.userId)
        assertEquals("", contact.name)
        assertEquals("", contact.phoneNumber)
    }

    @Test
    fun testContactModification() {
        val contact = Contact(id = "contact_1", name = "Alice Smith", phoneNumber = "+15551234567")
        val updated = contact.copy(name = "Alice Johnson", phoneNumber = "+15559876543")

        assertEquals("Alice Johnson", updated.name)
        assertEquals("+15559876543", updated.phoneNumber)
        assertEquals("contact_1", updated.id)
    }

    @Test
    fun testContactSerialization() {
        val contact = Contact(
            id = "contact_1",
            userId = "user_123",
            name = "Bob Builder",
            phoneNumber = "+15551112222"
        )
        val jsonString = Json.encodeToString(contact)
        assertNotNull(jsonString)

        val decoded = Json.decodeFromString<Contact>(jsonString)
        assertEquals(contact, decoded)
    }
}
