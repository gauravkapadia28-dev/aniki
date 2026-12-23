package app.aniki.core

/**
 * Takes out of a message what is never stored: one-time codes, passwords and card numbers. In doubt it takes out too
 * much. What a message says about money, times and account endings stays.
 *
 * Android's patterns count the letters of every script as part of a word, and Java's don't. So nothing here rests on
 * `\w`, `\d` or `\b` where another script may stand beside it.
 */
object Redact {
    const val CODE = "[code]"
    const val CARD = "[card]"
    const val PASSWORD = "[password]"

    /** The same texts without their secrets. They belong to one message, so what one of them says about codes counts for all. */
    fun clean(texts: List<String?>): List<String?> {
        val all = texts.filterNotNull().joinToString("\n")
        val whole = STRONG.containsMatchIn(all)
        val near = whole || WEAK.containsMatchIn(all)
        return texts.map { text -> text?.let { clean(it, whole, near) } }
    }

    fun clean(text: String): String = clean(listOf(text)).single()!!

    /** Only without the numbers of cards, for what isn't a message. */
    fun cards(text: String): String = LONG.replace(text) { if (card(it.value)) CARD else it.value }

    private fun clean(text: String, whole: Boolean, near: Boolean): String {
        var t = cards(text)
        t = SAID.replace(t) { it.groupValues[1] + PASSWORD }
        if (whole || ONLY.matches(text.trim())) t = NUMBER.replace(t, CODE)
        if (near) {
            t = AFTER.replace(t) { if (it.groupValues[2].any(Char::isDigit)) it.groupValues[1] + CODE else it.value }
            t = BEFORE.replace(t) { if (it.groupValues[1].any(Char::isDigit)) CODE + it.groupValues[2] else it.value }
        }
        return t
    }

    /** Card numbers begin with 2 to 6 and end in a sign that is worked out from the others. */
    private fun card(text: String): Boolean {
        val digits = text.filter(Char::isDigit).map { it - '0' }
        if (digits.size !in 13..19 || digits[0] !in 2..6) return false
        return digits.reversed().mapIndexed { i, d -> if (i % 2 == 0) d else if (d > 4) 2 * d - 9 else 2 * d }.sum() % 10 == 0
    }

    private fun words(vararg parts: String) = Regex(parts.joinToString("|"), RegexOption.IGNORE_CASE)

    /** A word that ends where its Latin letters end, whatever script stands beside it. */
    private fun word(pattern: String) = "(?<![A-Za-z])(?:$pattern)(?![A-Za-z])"

    /** A message with one of these is about a secret, and every short number in it may be the one. */
    private val STRONG = words(
        word("""O\.?T\.?P"""), """one[- ]?time""", """pass ?code""", word("m?pin"), word("cv[vc]2?"), word("2fa"), """two[- ]?(factor|step)""",
        """(verification|verify|security|authentication|authori[sz]ation|confirmation|access|activation|reset|log[- ]?in|sign[- ]?in|delivery) ?(code|number|pin)""",
        """(do not|don['’]?t|never) (share|tell|give|disclose|forward)""", """(expires?|valid) (in|for|till|until) """, word("(log|sign)(ging|ning)?[- ]?in"),
        """pass(word|wort|phrase)""", word("pwd"), """to verify""", """verify (your|that)""",
        """c[oó]digo""", """codice""", """code de (v|s|c)""", """(best[äa]tigungs|sicherheits|zugangs|einmal|anmelde)-?code""", """(?<!\p{L})(kode|k[oó]d|kodu|код)(?!\p{L})""", """парол""",
        """contrase[ñn]a""", """senha""", """mot de passe""", """wachtwoord""", """has[lł]o""", """[şs]ifre""", """m[ậa]t kh[ẩa]u""", """kata sandi""",
        """验证码""", """驗證碼""", """校验码""", """认证""", """認証""", """確認コード""", """暗証""", """パスワード""", """인증""", """비밀번호""", """รหัส""",
        """कोड""", """ओटीपी""", """पासवर्ड""", """কোড""", """குறியீடு""", """కోడ్""", """رمز""", """كود""", """کد""", """קוד""",
    )

    /** "Code" alone may also be a discount. Then only what stands beside it is taken out. */
    private val WEAK = words(word("codes?"))

    /** Nothing but a number. */
    private val ONLY = Regex("""(?:[A-Za-z]{1,3}-)?\p{Nd}{3,4}[ -]?\p{Nd}{1,4}\.?""")

    private const val MONEY = """(?:Rs\.?|INR|USD|EUR|GBP|AED|SGD|AUD|CAD|CHF|JPY|CNY|kr\.?|[$€£¥₹₩₽฿₫₺₦])"""

    /** Four to eight digits, in one or two pieces, that aren't money, a date, a time or the end of an account. */
    private val NUMBER = Regex("""(?<![A-Za-z\p{Nd}_.,/:*•\-])(?<!$MONEY\s{0,2})(?:[A-Z]{1,3}-)?(?:\p{Nd}{4,8}|\p{Nd}{3,4}[ \-]\p{Nd}{3,4})(?![A-Za-z\p{Nd}_/:%])(?![.,]\p{Nd})(?!\s{0,2}$MONEY)""")

    /** Thirteen to nineteen digits, as they are printed on a card. */
    private val LONG = Regex("""(?<![\d.,])\d(?:[ -]?\d){12,18}(?!\d)""")

    /** "Password: ...", whatever it is. */
    private val SAID = Regex("""(?i)((?<![A-Za-z])(?:pass(?:word|wort|phrase|code)|pwd|contrase[ñn]a|senha|mot de passe|m?pin)(?![A-Za-z])\s*(?:is|ist|es|est|:|=|-)+\s*)(?!\[)(\S+)""")

    private val AFTER = Regex("""(?i)((?<![A-Za-z])code(?![A-Za-z])[\s"'“”:=#-]*(?:is|ist|es|est)?[\s"'“”:=#-]*)(\d{3,4}[ -]\d{3,4}|[A-Z0-9][A-Z0-9-]{3,11})(?![A-Z0-9])""")
    private val BEFORE = Regex("""(?i)(?<![A-Z0-9_.,/:*•\[-])([A-Z0-9][A-Z0-9-]{3,11})(\s+(?:is|ist|es|est)\s+(?:your|the|ihr|dein|tu|su|votre)\s[^.\n]{0,40}(?<![A-Za-z])code(?![A-Za-z]))""")
}
