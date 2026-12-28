package app.aniki.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** R13, R21, Q6: passwords, codes and card numbers on the screen are never read. All fields, apps and pages are invented. */
class SecretsTest {
    private fun field(password: Boolean = false, input: Int = 1, id: String? = null, hint: String? = null, label: String? = null, longest: Int = -1, editable: Boolean = true) =
        Field(password, input, id, hint, label, longest, editable)

    private fun id(name: String) = field(id = "com.example:id/$name")

    private val secret = listOf(
        field(password = true),
        field(input = 0x81),
        field(input = 0x91),
        field(input = 0xe1),
        field(input = 0x12),
        // The flags above the variation change nothing.
        field(input = 0x80081),
        id("login_password"),
        id("cardCvv"),
        id("pinEntry"),
        id("OTPField"),
        id("userPIN"),
        id("OTPfield"),
        id("sms-otp-2"),
        id("client.secret"),
        field(hint = "Enter your PIN"),
        field(hint = "CVC"),
        field(label = "One-time code"),
        field(label = "Passphrase"),
        field(hint = "Verification code"),
        field(longest = 1),
    )

    private val open = listOf(
        field(),
        field(input = 0),
        field(input = 0x21),
        // The same numbers mean something else in another class.
        field(input = 0x82),
        field(input = 0x92),
        field(input = 0x11),
        field(input = 0x83),
        id("shipping_address"),
        id("opinion"),
        id("spinner"),
        id("pinnedNotes"),
        field(id = "com.example.password:id/search"),
        field(hint = "Search"),
        field(label = "Shipping"),
        field(hint = "Your opinion"),
        field(label = "Postal code"),
        field(longest = 0),
        field(longest = 2),
        field(longest = 1, editable = false),
        id("message_input"),
    )

    @Test
    fun aFieldWhosePlaceIsNotKnown() {
        val memory = Memory()
        fun field(id: String?, password: Boolean = false) = Field(password, 1, id, null, null, -1, true)
        assertFalse(memory.source(1, field("entry"), null))
        assertTrue(memory.secret(1, field("entry", password = true), null, 1))
        assertTrue("any of its id counts", memory.source(1, field("entry"), null))
        assertTrue("also beside a unique id", memory.source(1, field("entry"), "new"))
        assertFalse(memory.source(1, field("other"), null))
        assertFalse(memory.source(2, field("entry"), null))
        assertFalse(memory.source(1, field(null), null))
        assertTrue(memory.secret(1, field(null, password = true), "first", 0))
        assertTrue("without an id, any secret one without an id counts", memory.source(1, field(null), null))
        assertFalse("a unique id tells a field apart from those", memory.source(1, field(null), "second"))
        assertTrue(memory.source(1, field(null), "first"))
        // What came with an announcement holds for a reading too.
        assertTrue(memory.source(3, field("key", password = true), null))
        assertTrue(memory.secret(3, field("key"), "u", 4))
    }

    @Test
    fun fortyFieldsHalfOfThemSecret() {
        assertEquals(20, secret.size)
        assertEquals(20, open.size)
        for ((i, field) in secret.withIndex()) assertTrue("secret field $i", Secrets.secret(field))
        for ((i, field) in open.withIndex()) assertFalse("open field $i", Secrets.secret(field))
    }

    @Test
    fun aPasswordMadeVisibleStaysSecret() {
        val memory = Memory()
        val hidden = field(password = true, input = 0x81, id = "com.example:id/key")
        val shown = field(input = 1, id = "com.example:id/key")
        assertTrue(memory.secret(7, hidden, "a", 0))
        assertTrue(memory.secret(7, shown, "a", 0))
        assertTrue("without its unique id", memory.secret(7, shown, null, 0))
        assertTrue("moved, but known by its unique id", memory.secret(7, shown, "a", 3))
        assertFalse("its neighbour of the same id", memory.secret(7, shown, "b", 1))
        assertFalse("another window", memory.secret(8, shown, "a", 0))
        memory.forget(7)
        assertFalse(memory.secret(7, shown, "a", 0))
    }

    @Test
    fun aFieldThatBecomesSecretLate() {
        val memory = Memory()
        assertFalse(memory.secret(1, field(), null, 0))
        assertTrue(memory.secret(1, field(hint = "PIN"), null, 0))
        assertTrue(memory.secret(1, field(), null, 0))
        assertTrue("its unique id comes later", memory.secret(1, field(), "late", 0))
        assertTrue(memory.secret(1, field(), "late", 5))
        assertFalse("a field with an id is not the one without", memory.secret(1, id("other"), null, 0))
        assertFalse(memory.secret(1, field(), null, 1))
    }

    @Test
    fun aNumberPadWithLettersOnIt() {
        val keys = listOf("1", "2 ABC", "3\nDEF", "4GHI", "5 JKL", "6 MNO", "7 PQRS", "8 TUV", "9 WXYZ", "0 +", "⌫", "OK")
        assertTrue(Secrets.pad(keys))
        assertTrue("nine of ten", Secrets.pad((1..9).map { " $it " }))
        assertTrue("digits of another script", Secrets.pad(listOf("१", "२", "३", "४", "५", "६", "७", "८", "९")))
        assertFalse(Secrets.pad((1..8).map { "$it" }))
        assertFalse("the same digit twice counts once", Secrets.pad((1..8).map { "$it" } + "8"))
        assertFalse(Secrets.pad((1..9).map { "Item $it" }))
        assertFalse(Secrets.pad((10..19).map { "$it" }))
    }

    @Test
    fun noShortLineBesideAPad() {
        assertEquals(listOf("Enter the number", "123456789"), Secrets.besidePad(listOf("••••", "4829", "Enter the number", "12345678", "  1234   ", "123456789")))
    }

    @Test
    fun appsThatAreNeverRead() {
        val providers = Secrets.providers("org.example.vault/.Fill", "org.example.keys/org.example.keys.Service:org.example.browser/.Cred", "null", null, "")
        assertEquals(setOf("org.example.vault", "org.example.keys", "org.example.browser"), providers)
        val browsers = setOf("org.example.browser", "org.example.passwordbrowser")
        fun never(pkg: String, locked: Boolean = false, more: Set<String> = emptySet()) =
            Secrets.app(pkg, locked, "org.example.keyboard/.Keys", providers + more, browsers)
        for (pkg in listOf("com.android.systemui", "org.example.keyboard", "app.aniki", "app.aniki.companion", "app.aniki.reader", "org.example.vault", "org.example.keys")) assertTrue(pkg, never(pkg))
        for (word in listOf("password", "KeePass", "bitwarden", "authenticator", "1password", "lastpass", "dashlane", "enpass")) assertTrue(word, never("org.example.$word.app"))
        for (pkg in listOf("org.example.chat", "org.example.browser", "app.anikin", "org.app.aniki")) assertFalse(pkg, never(pkg))
        assertTrue("a browser with such a word", never("org.example.passwordbrowser", more = setOf("org.example.passwordbrowser")))
        assertTrue("everything while locked", never("org.example.chat", locked = true))
    }

    @Test
    fun theBrowsersPagesOfPasswords() {
        for (address in listOf(
            "chrome://password-manager", "chrome://password-manager/passwords", "chrome://settings/passwords", "Chrome://Settings/Autofill", "chrome://settings/payments",
            "edge://settings/passwords", "edge://wallet/passwords", "brave://password-manager", "brave://settings/autofill", "about:logins", "about:logins?filter=x",
            "password-manager/passwords", "settings/passwords", "settings/payments", "https://passwords.google.com/", "passwords.google.com/options",
        )) assertTrue(address, Secrets.passwordPage(address))
        for (address in listOf("chrome://settings", "chrome://history", "example.com/settings/passwords", "https://example.com/password-manager", "password-managers.example.com"))
            assertFalse(address, Secrets.passwordPage(address))
    }

    @Test
    fun aPageOfTwoHundredLinesWithOneCode() {
        val lines = List(200) { "Item ${it + 1000} costs 1830 points" }.toMutableList()
        lines[100] = "Your one-time code is 482913"
        val clean = Redact.page(lines)
        assertEquals(200, clean.size)
        assertEquals("Your one-time code is [code]", clean[100])
        for (i in 0 until 200) if (i !in 98..102) assertEquals(lines[i], clean[i])
        for (i in listOf(98, 99, 101, 102)) assertEquals("Item [code] costs [code] points", clean[i])
    }

    @Test
    fun withoutAWordOfSecretsOnlyCardsGo() {
        val lines = listOf("482913", "482", "913", "Meet at 1830 in room 2104", "4111 1111 1111 1111")
        assertEquals(listOf("482913", "482", "913", "Meet at 1830 in room 2104", "[card]"), Redact.page(lines))
        assertEquals(emptyList<String>(), Redact.page(emptyList()))
    }

    @Test
    fun messagesAsLinesOfAChat() {
        val messages = checkNotNull(javaClass.getResource("/messages.txt")).readText().lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
        for (chat in listOf(messages, messages.reversed())) {
            val clean = Redact.page(chat.map { it[0] })
            for ((line, message) in clean.zip(chat)) {
                for (secret in message.getOrNull(1)?.split('|').orEmpty()) assertTrue("\"$line\" still has $secret", secret !in line)
            }
        }
        val stays = messages.filter { it.size == 1 }.map { it[0] }
        assertEquals(stays, Redact.page(stays))
    }

    @Test
    fun aCardSplitOverLines() {
        assertEquals(listOf("Card", "[card]", "[card]", "[card]", "[card]"), Redact.page(listOf("Card", "4111", "1111", "1111", "1111")))
        assertEquals(listOf("Number [card]", "[card] stays"), Redact.page(listOf("Number 4111 1111", "1111 1111 stays")))
        assertEquals(List(16) { "[card]" }, Redact.page("4111111111111111".map { "$it" }))
        assertEquals("a word between breaks it", listOf("4111 1111", "and", "1111 1111"), Redact.page(listOf("4111 1111", "and", "1111 1111")))
    }

    @Test
    fun aCodeSplitOverLines() {
        assertEquals(listOf("Your OTP", "[code]", "[code]"), Redact.page(listOf("Your OTP", "482", "913")))
        assertEquals("one digit to a line, further than two lines", listOf("Your OTP") + List(6) { "[code]" }, Redact.page(listOf("Your OTP", "4", "8", "2", "9", "1", "3")))
        assertEquals("the word comes after", List(6) { "[code]" } + "is your one-time code", Redact.page(listOf("4", "8", "2", "9", "1", "3", "is your one-time code")))
        assertEquals(listOf("Enter the code", "[code]"), Redact.page(listOf("Enter the code", "4 8 2 9 1 3")))
        assertEquals(listOf("Your OTP is [code]", "[code]"), Redact.page(listOf("Your OTP is 482", "913")))
        val far = listOf("Your OTP", "one line", "and another", "and more", "482", "913")
        assertEquals(far, Redact.page(far))
    }

    @Test
    fun aPasswordOnTheLineBelow() {
        for (label in listOf("Password", "Password:", "Wi-Fi password", "Your new password is", "Passwort", "Пароль", "密码", "PIN", "Client secret"))
            assertEquals(label, listOf(label, "[password]"), Redact.page(listOf(label, "Sunshine!42")))
        assertEquals("behind a button", listOf("Password", "[password]", "[password]"), Redact.page(listOf("Password", "Show", "Sunshine!42")))
        assertEquals(listOf("CVV", "[code]"), Redact.page(listOf("CVV", "482")))
        assertEquals(listOf("Password", "See you there", "[password]", "horse"), Redact.page(listOf("Password", "See you there", "horse-7", "horse")))
        assertEquals(listOf("Spinner", "Sunshine!42"), Redact.page(listOf("Spinner", "Sunshine!42")))
    }

    @Test
    fun aPasswordBesideItsName() {
        assertEquals(listOf("Password [password]", "Wi-Fi password [password] Copy"), Redact.page(listOf("Password hunter2", "Wi-Fi password Sun4shine! Copy")))
        assertEquals(listOf("Password rules"), Redact.page(listOf("Password rules")))
    }

    @Test
    fun aPinInOneWord() {
        for (name in listOf("pincode", "pinentry", "PinInput", "pinview")) assertTrue(name, Secrets.secret(id(name)))
        for (name in listOf("pinboard", "pincushion")) assertFalse(name, Secrets.secret(id(name)))
    }

    @Test
    fun theThreeDigitsOfACard() {
        assertEquals(listOf("CVV: [code]", "cvc [code] on the back"), Redact.page(listOf("CVV: 482", "cvc 913 on the back")))
    }

    @Test
    fun otherSpacesAndDashesInNumbers() {
        assertEquals(listOf("[card]"), Redact.page(listOf("4111\u00a01111\u202f1111\u00a01111")))
        assertEquals(listOf("[card]"), Redact.page(listOf("4111\u20111111\u20131111\u200b1111")))
        assertEquals(listOf("Your OTP is [code]"), Redact.page(listOf("Your OTP is 482\u00a0913")))
    }

    @Test
    fun anAddressWithAKey() {
        assertEquals("https://example.com/open", Redact.address("https://example.com/open?key=abc123&user=robin"))
        assertEquals("example.com/a", Redact.address("example.com/a#token=abc123"))
        assertEquals("https://example.com/x", Redact.address("https://robin:hunter2@example.com/x"))
        assertEquals("example.com", Redact.address("robin@example.com"))
        assertEquals("https://example.com/reset/…/done", Redact.address("https://example.com/reset/a8f3k2m9q7w1e5r4t6y8u0i2o4/done"))
        assertEquals("https://example.com/s/…", Redact.address("https://example.com/s/a8f3k2m9q7w1e5r4t6y8u0i2o4"))
        assertEquals("https://example.com/a-long-title-without-any-figures", Redact.address("https://example.com/a-long-title-without-any-figures"))
        assertEquals("https://example.com/shop/list", Redact.address("https://example.com/shop;jsessionid=A1B2C3/list;v=2"))
        assertEquals("chrome://settings", Redact.address("chrome://settings"))
    }

    @Test
    fun messagesAreCleanedAsBefore() {
        assertArrayEquals(arrayOf("Password", "Sunshine!42"), Redact.clean(listOf("Password", "Sunshine!42")).toTypedArray())
    }

    @Test
    fun aLongPageInGoodTime() {
        val lines = List(1500) {
            when (it % 10) {
                0 -> "Your password and one-time code $it"
                1 -> "$it"
                2 -> "4111 1111"
                else -> "An ordinary line of a page, number $it, with 1830 points and more words after them"
            }
        }
        val digits = List(1500) { "${it % 10}" }
        val long = listOf("4 ".repeat(1000), "a".repeat(2000), "password ".repeat(220))
        val start = System.nanoTime()
        Redact.page(lines)
        Redact.page(digits)
        Redact.page(long)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("$ms ms", ms < 2000)
        println("Redact.page on three long pages: $ms ms")
    }
}
