package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** R13: codes, passwords and card numbers go, and the rest of the message stays. All messages are invented. */
class RedactTest {
    /** The messages with something to hide, each with what that is, and those without. The simulated phone gets the same ones. */
    private val messages = checkNotNull(javaClass.getResource("/messages.txt")).readText().lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
    private val gone = messages.filter { it.size == 2 }.associate { (text, secrets) -> text to secrets.split('|') }
    private val stays = messages.filter { it.size == 1 }.map { it[0] }

    @Test
    fun codesPasswordsAndCardNumbersGo() {
        assertTrue("${gone.size} messages", gone.size > 30 && stays.size > 10)
        for ((text, secrets) in gone) {
            val clean = Redact.clean(text)
            for (secret in secrets) assertTrue("\"$clean\" still has $secret", secret !in clean)
            assertTrue("$clean says that something was there", Regex("""\[(code|card|password)]""").containsMatchIn(clean))
            // In a notification it stands below a sender, who says nothing of a code.
            assertEquals(listOf("Robin", clean), Redact.clean(listOf("Robin", text)))
        }
    }

    @Test
    fun theRestOfAMessageStays() {
        for (text in stays) assertEquals(text, Redact.clean(text))
        assertEquals("OTP: [code] for your payment of EUR 1,250.00 at CORNER SHOP on card XX1234", Redact.clean("OTP: 4829 for your payment of EUR 1,250.00 at CORNER SHOP on card XX1234"))
        assertEquals("Use code [code] for 20% off orders over 1500", Redact.clean("Use code SAVE20 for 20% off orders over 1500"))
        assertEquals("a code without a number is a word", "The dress code is casual, see you at 1930", Redact.clean("The dress code is casual, see you at 1930"))
    }

    @Test
    fun oneTextOfAMessageTellsAboutTheOthers() {
        assertEquals(listOf("Example", null, "[code]", "Your one-time password"), Redact.clean(listOf("Example", null, "482913", "Your one-time password")))
        assertEquals(listOf("Example", "See you at 1830"), Redact.clean(listOf("Example", "See you at 1830")))
        assertEquals("a number alone can be a code, and tells nothing about the rest", listOf("Room 2104", "[code]"), Redact.clean(listOf("Room 2104", "482913")))
    }
}
