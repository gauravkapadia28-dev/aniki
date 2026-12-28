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

    /** Whether the text speaks of a secret so clearly that any short number beside it may be the one. */
    fun strong(text: String): Boolean = STRONG.containsMatchIn(text)

    /**
     * The lines of a page without their secrets, as many as came in. A page is long, and one word about passwords must
     * not take every number on it: each line is judged with the two before and the two after it. Without such a word
     * only the numbers of cards go. What is split over neighbouring lines goes too.
     */
    fun page(shown: List<String>): List<String> {
        val lines = shown.map(::even)
        val labels = lines.map(::label)
        val said = IntArray(lines.size) { i ->
            when {
                labels[i] != null || STRONG.containsMatchIn(lines[i]) -> 2
                WEAK.containsMatchIn(lines[i]) -> 1
                else -> 0
            }
        }
        // How clearly the line or one of its neighbours speaks of a secret.
        val around = IntArray(lines.size) { i -> (maxOf(0, i - REACH)..minOf(lines.lastIndex, i + REACH)).maxOf { said[it] } }
        val pieces = split(lines, around)
        if (said.all { it == 0 }) return pieces.map(::cards)

        val values = HashMap<Int, String>()
        for ((i, what) in labels.withIndex()) {
            if (what == null) continue
            var seen = 0
            var j = i + 1
            while (j < lines.size && seen < VALUES) {
                val value = lines[j].trim()
                if (value.isNotEmpty()) {
                    seen++
                    if (labels[j] == null && value != CODE && value != CARD && value.none(::space)) {
                        values[j] = if (what == CODE && value.all(Char::isDigit)) CODE else PASSWORD
                    }
                }
                j++
            }
        }
        return pieces.mapIndexed { i, line -> values[i] ?: clean(line, around[i] == 2, around[i] > 0).replace(CHECK_DIGITS) { it.groupValues[1] + CODE }.replace(BESIDE) { it.groupValues[1] + PASSWORD } }
    }

    /**
     * Web pages set numbers apart with other spaces and dashes than the patterns know, or with marks nobody sees. In
     * front of digits and between them these become plain.
     */
    private fun even(line: String): String {
        if (line.all { it.code < 128 }) return line
        val spaced = String(CharArray(line.length) { if (Character.isSpaceChar(line[it])) ' ' else line[it] })
        return ODD_DASH.replace(UNSEEN.replace(spaced, ""), "-")
    }

    /**
     * An address without what may be a key: everything from `?` or `#` on, a name and password before the host, what
     * stands after a `;`, and every long part with digits.
     */
    fun address(text: String): String {
        val cut = text.trim().takeWhile { it != '?' && it != '#' }
        val scheme = cut.indexOf("://")
        val start = if (scheme < 0) 0 else scheme + 3
        val parts = cut.substring(start).split('/')
        val host = parts[0].substringAfterLast('@').substringBefore(';')
        val path = parts.drop(1).map { part ->
            val plain = part.substringBefore(';')
            if (plain.length > LONGEST_PART && plain.any(Char::isDigit)) "…" else plain
        }
        return clean(cut.substring(0, start) + (listOf(host) + path).joinToString("/"))
    }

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
    private fun card(text: String): Boolean = card(text.filter(Char::isDigit).map { it - '0' })

    private fun card(digits: List<Int>): Boolean {
        if (digits.size !in 13..19 || digits[0] !in 2..6) return false
        return digits.reversed().mapIndexed { i, d -> if (i % 2 == 0) d else if (d > 4) 2 * d - 9 else 2 * d }.sum() % 10 == 0
    }

    /** What the line asks for, if it is the name of a secret whose value may stand below it. */
    private fun label(line: String): String? {
        val text = line.trim()
        if (text.length <= SHORT_LABEL && PASSWORD_NAME.containsMatchIn(text)) return PASSWORD
        val end = END.find(text.takeLast(SHORT_LABEL * 2)) ?: return null
        return if (SHORT_CODE.containsMatchIn(end.value)) CODE else PASSWORD
    }

    private class Digits(val line: Int, val from: Int, val to: Int, val digits: List<Int>)

    private fun space(c: Char) = c.isWhitespace() || Character.isSpaceChar(c)

    private fun gap(text: CharSequence) = text.all { space(it) || it in DASHES }

    /** Numbers with nothing but spaces, dashes and ends of lines between them. */
    private fun chains(lines: List<String>): List<List<Digits>> {
        val chains = mutableListOf<MutableList<Digits>>()
        var open = false
        for ((i, line) in lines.withIndex()) {
            var at = 0
            for (match in DIGITS.findAll(line)) {
                if (!gap(line.subSequence(at, match.range.first))) open = false
                if (!open) chains.add(mutableListOf())
                at = match.range.last + 1
                val digits = match.value.codePoints().toArray().map { Character.digit(it, 10) }
                chains.last().add(Digits(i, match.range.first, at, digits))
                open = true
            }
            if (!gap(line.substring(at))) open = false
        }
        return chains
    }

    /** Takes out the card numbers that run over several lines, and beside a word of secrets the codes in pieces. */
    private fun split(lines: List<String>, around: IntArray): List<String> {
        val alone = BooleanArray(lines.size) { i ->
            val text = lines[i].trimEnd { it == '.' || space(it) }
            DIGITS.containsMatchIn(text) && gap(text.replace(DIGITS, ""))
        }
        // By line, then by where a piece begins: where it ends and what stands there instead.
        val out = HashMap<Int, java.util.TreeMap<Int, Pair<Int, String>>>()
        fun take(group: List<Digits>, instead: String) {
            for ((line, here) in group.groupBy { it.line }) {
                val spans = out.getOrPut(line) { java.util.TreeMap() }
                var from = here.first().from
                var to = here.last().to
                var word = instead
                val before = spans.floorEntry(from)
                if (before != null && before.value.first > from) {
                    from = before.key
                    to = maxOf(to, before.value.first)
                    word = before.value.second
                }
                while (true) {
                    val next = spans.ceilingEntry(from) ?: break
                    if (next.key >= to) break
                    to = maxOf(to, next.value.first)
                    spans.remove(next.key)
                }
                spans[from] = to to word
            }
        }
        for (chain in chains(lines)) {
            for (a in chain.indices) {
                val digits = mutableListOf<Int>()
                for (b in a until chain.size) {
                    digits += chain[b].digits
                    if (digits.size > 19) break
                    if (chain[b].line != chain[a].line && card(digits)) take(chain.subList(a, b + 1), CARD)
                }
            }
            if (chain.sumOf { it.digits.size } >= 4 && chain.any { alone[it.line] } && chain.any { around[it.line] > 0 }) take(chain, CODE)
        }
        return lines.mapIndexed { i, line ->
            val spans = out[i] ?: return@mapIndexed line
            val text = StringBuilder(line)
            for ((from, span) in spans.descendingMap()) text.replace(from, span.first, span.second)
            text.toString()
        }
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

    /** How many lines before and after count for a line, and how many below a label may hold its value. */
    private const val REACH = 2
    private const val VALUES = 2
    private const val SHORT_LABEL = 40
    private const val LONGEST_PART = 24
    private const val DASHES = "-‐‑‒–—"
    private val DIGITS = Regex("""\p{Nd}+""")

    private val UNSEEN = Regex("""(?<=\p{Nd})\p{Cf}+(?=[ \-]?\p{Nd})""")
    private val ODD_DASH = Regex("""(?<=\p{Nd})[‐‑‒–](?=\p{Nd})""")

    /** The three or four digits of a card are too few for [NUMBER]. */
    private val CHECK_DIGITS = Regex("""(?i)((?<![A-Za-z])cv[vc]2?(?![A-Za-z])\s*(?:(?:is|:|=|-)\s*)?)\p{Nd}{3,4}(?!\p{Nd})""")

    private const val PASSWORDS = """(?<![A-Za-z])(?:pass ?(?:word|wort|phrase|code)s?|passwd|pwd)(?![A-Za-z])|contrase[ñn]a|senha|mot de passe|wachtwoord|has[lł]o|[şs]ifre|m[ậa]t kh[ẩa]u|kata sandi|парол[ья]|密码|密碼|パスワード|비밀번호|รหัสผ่าน|पासवर्ड|كلمة (?:السر|المرور)|סיסמה"""
    private val PASSWORD_NAME = Regex(PASSWORDS, RegexOption.IGNORE_CASE)

    /** A label and its value in one line, as a screen may put them: "Password hunter2". Without a digit it is more likely a sentence. */
    private val BESIDE = Regex("""((?:$PASSWORDS)[ \t]+)(?!\[)(\S*\p{Nd}\S*)""", RegexOption.IGNORE_CASE)
    private val SHORT_CODE = Regex("""(?i)cvv|cvc|o\.?t\.?p""")

    /** A line that ends with the name of a secret. "Pin" counts only there, as it is also something to do with a note. */
    private val END = Regex("""(?:$PASSWORDS|(?<![A-Za-z])(?:m?pin|secret|cvv2?|cvc2?|o\.?t\.?p)(?![A-Za-z]))(?:\s+(?:is|ist|es|est))?[\s:：=*()>\-–—]*$""", RegexOption.IGNORE_CASE)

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
