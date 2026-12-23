package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** R13: codes, passwords and card numbers go, and the rest of the message stays. All messages are invented. */
class RedactTest {
    private val gone = mapOf(
        "482913 is your OTP for logging in to Example. Do not share it with anyone." to listOf("482913"),
        "Your one-time password is 482913. It expires in 10 minutes." to listOf("482913"),
        "OTP: 4829 for your payment of INR 1,250.00 at CORNER SHOP on card XX1234" to listOf("4829 "),
        "Dear customer, 48291376 is the one time password for a transaction of Rs.4500.00 on card ending 1234. Never share it." to listOf("48291376"),
        "G-482913 is your Example verification code." to listOf("482913"),
        "Your Example code: 482-913. Don't share this code with others" to listOf("482-913", "482", "913"),
        "Your Example code is 482 913" to listOf("482 913"),
        "Login code: 48291. Do not give this code to anyone, even if they say they are from Example!" to listOf("48291"),
        "Use 482913 to log in to Example" to listOf("482913"),
        "X7K9P2 is your Example access code" to listOf("X7K9P2"),
        "Your access code is X7K9P2" to listOf("X7K9P2"),
        "Your Example code is 4829" to listOf("4829"),
        "4829 is your Example code. Reply STOP to unsubscribe" to listOf("4829"),
        "482913" to listOf("482913"),
        "Your delivery code is 4829. Tell it to the driver." to listOf("4829"),
        "Share PIN 4829 with the driver to begin your ride" to listOf("4829"),
        "Your new password is Sunshine!42 - change it after the first login" to listOf("Sunshine", "42"),
        "wifi password: correct-horse-7" to listOf("correct-horse-7"),
        "PIN: 4829" to listOf("4829"),
        "Ihr Bestätigungscode lautet 482913" to listOf("482913"),
        "Tu código de verificación es 482913" to listOf("482913"),
        "Votre code de sécurité est 482913" to listOf("482913"),
        "Ваш код: 4829" to listOf("4829"),
        "【Example】验证码：482913，5分钟内有效。" to listOf("482913"),
        "[Example] 인증번호 [482913]를 입력하세요" to listOf("482913"),
        "आपका ओटीपी 482913 है" to listOf("482913"),
        "आपका ओटीपी ४८२९१३ है" to listOf("४८२९१३"),
        "您的验证码是482913，请勿告诉他人" to listOf("482913"),
        "認証コードは482913です" to listOf("482913"),
        "您的OTP是482913" to listOf("482913"),
        "رمز التحقق: 482913" to listOf("482913"),
        "My card is 4111 1111 1111 1111, valid until 12/29" to listOf("4111"),
        "4111-1111-1111-1111" to listOf("4111"),
        "Amex 378282246310005 was declined" to listOf("378282246310005"),
        "New sign-in attempt. If it was you, enter 48 29 13? No: enter 482913" to listOf("482913"),
    )

    private val stays = listOf(
        "Paid INR 1,250.00 to Corner Shop on 22-12-2026 at 18:30. Ref 423512345678",
        "Your account XX1234 is debited by Rs.4500.00. Balance Rs 12,345.67",
        "Meet at 1830 in room 2104",
        "Your parcel 84736251 arrives today between 10:00 and 13:00",
        "Flight EX 2047 to Exampleville boards at gate 34B",
        "Order #40281-7719 has been delivered",
        "Call me on +61 491 570 156",
        "Rent of $1450 is due on 1/1/2027",
        "The meeting moved to 2027",
        "You walked 10482 steps today",
        "Tracking number 1234567890123",
    )

    @Test
    fun codesPasswordsAndCardNumbersGo() {
        for ((text, secrets) in gone) {
            val clean = Redact.clean(text)
            for (secret in secrets) assertTrue("\"$clean\" still has $secret", secret !in clean)
            assertTrue("$clean says that something was there", Regex("""\[(code|card|password)]""").containsMatchIn(clean))
        }
    }

    @Test
    fun theRestOfAMessageStays() {
        for (text in stays) assertEquals(text, Redact.clean(text))
        assertEquals("OTP: [code] for your payment of INR 1,250.00 at CORNER SHOP on card XX1234", Redact.clean("OTP: 4829 for your payment of INR 1,250.00 at CORNER SHOP on card XX1234"))
        assertEquals("Use code [code] for 20% off orders over 1500", Redact.clean("Use code SAVE20 for 20% off orders over 1500"))
        assertEquals("a code without a number is a word", "The dress code is casual, see you at 1930", Redact.clean("The dress code is casual, see you at 1930"))
    }

    @Test
    fun oneTextOfAMessageTellsAboutTheOthers() {
        assertEquals(listOf("Example", null, "[code]", "Your one-time password"), Redact.clean(listOf("Example", null, "482913", "Your one-time password")))
        assertEquals(listOf("Example", "See you at 1830"), Redact.clean(listOf("Example", "See you at 1830")))
    }
}
