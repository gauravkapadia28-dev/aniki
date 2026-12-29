package app.aniki.core

/** A piece of the screen that can be typed into. [input] is Android's input type, [longest] is -1 when that is unknown. */
class Field(val password: Boolean, val input: Int, val id: String?, val hint: String?, val label: String?, val longest: Int, val editable: Boolean)

/** What the reader never reads. In doubt it leaves more out. */
object Secrets {
    // Android's InputType. A variation means something only together with its class.
    private const val CLASS = 0x0000000f
    private const val VARIATION = 0x00000ff0
    private const val TEXT = 0x1
    private const val NUMBER = 0x2
    private const val TEXT_PASSWORD = 0x80
    private const val TEXT_VISIBLE_PASSWORD = 0x90
    private const val TEXT_WEB_PASSWORD = 0xe0
    private const val NUMBER_PASSWORD = 0x10

    fun secret(field: Field): Boolean {
        val variation = field.input and VARIATION
        val typed = when (field.input and CLASS) {
            TEXT -> variation == TEXT_PASSWORD || variation == TEXT_VISIBLE_PASSWORD || variation == TEXT_WEB_PASSWORD
            NUMBER -> variation == NUMBER_PASSWORD
            else -> false
        }
        return field.password || typed || field.editable && field.longest == 1 ||
            named(field.id?.substringAfterLast('/')) || named(field.hint) || named(field.label)
    }

    private val OWN = Regex("""(?<![A-Za-z])(?:pin(?: ?(?:code|entry|input|field|view|box|number))?|cvv|cvc|otp|passcode|passwd|secret)(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val MARKS = Regex("""[_\-.\p{Nd}]+""")
    private val HUMP = Regex("""(?<=\p{Ll})(?=\p{Lu})|(?<=\p{Lu})(?=\p{Lu}\p{Ll})""")

    /** For names such as OTPfield, where the second word begins small. */
    private val SHOUT = Regex("""(?<=\p{Lu}{2})(?=\p{Ll})""")

    private fun named(name: String?): Boolean {
        if (name.isNullOrEmpty()) return false
        val plain = name.replace(MARKS, " ")
        return sequenceOf(name, plain.replace(HUMP, " "), plain.replace(SHOUT, " ")).any { Redact.strong(it) || OWN.containsMatchIn(it) }
    }

    /** A digit alone, or with the letters of its key: "2", "2 ABC", "2\nABC", "2ABC", "0 +". */
    private val KEY = Regex("""(\p{Nd})(?:[\s,]+[\p{L}\p{M}+*#_ ]{1,12}|\p{Lu}{3,4}|\+)?""")

    /** Whether a number pad is there. [texts] are those of the pieces that can be clicked. */
    fun pad(texts: List<String>): Boolean {
        val digits = texts.mapNotNullTo(HashSet()) { text ->
            KEY.matchEntire(text.trim())?.let { Character.digit(it.groupValues[1].codePointAt(0), 10) }
        }
        return digits.size >= 9
    }

    private const val SHORTEST_BESIDE_PAD = 9

    /** The lines that may be kept while a number pad is there: what was tapped into it shows in a short one. */
    fun besidePad(lines: List<String>): List<String> =
        lines.filter { line -> line.trim().let { it.codePointCount(0, it.length) } >= SHORTEST_BESIDE_PAD }

    private const val OWN_APPS = "app.aniki"
    private const val SYSTEM = "com.android.systemui"
    private val KEEPERS = listOf("password", "keepass", "bitwarden", "authenticator", "1password", "lastpass", "dashlane", "enpass")

    /**
     * The packages Android's secure settings name as `autofill_service`, `credential_service` and
     * `credential_service_primary`. Each setting holds component names, several of them with a colon between.
     */
    fun providers(vararg settings: String?): Set<String> = settings.filterNotNull()
        .flatMap { it.split(':') }
        .map { it.substringBefore('/').trim() }
        .filterTo(HashSet()) { it.isNotEmpty() && it != "null" }

    /**
     * Whether nothing of this app is read, whatever is switched on. [locked] is what the lock screen says, [keyboard]
     * the keyboard's package or component, [providers] as above, [browsers] the packages that are browsers.
     */
    fun app(pkg: String, locked: Boolean, keyboard: String?, providers: Set<String>, browsers: Set<String>): Boolean =
        locked || pkg.isBlank() || pkg == SYSTEM || pkg == OWN_APPS || pkg.startsWith("$OWN_APPS.") ||
            pkg == keyboard?.substringBefore('/') ||
            KEEPERS.any { pkg.contains(it, ignoreCase = true) } ||
            pkg in providers && pkg !in browsers

    /** The browsers' own pages of passwords and cards, also where the address bar leaves the scheme away. */
    private val KEPT_PAGES = Regex(
        """(?:(?:chrome|edge|brave|vivaldi|opera|kiwi|internet):(?://)?)?(?:password-manager|settings/(?:passwords|passkeys|autofill|payments|addresses))(?![a-z\-]).*""" +
            """|about:(?://)?logins.*|edge://wallet.*|(?:https?://)?passwords\.google\.com(?![a-z0-9.\-]).*""",
        RegexOption.IGNORE_CASE,
    )

    /** Whether the page at this address is one that isn't read. */
    fun passwordPage(address: String): Boolean = KEPT_PAGES.matches(address.trim())
}

/**
 * Which fields were secret, window by window, so that a password stays unread when it is made visible. Once secret, a
 * field stays secret until its window is forgotten. The reader uses it from two threads.
 */
class Memory {
    private val windows = HashMap<Int, MutableSet<String>>()

    /**
     * Whether the field is secret now or was before. [unique] is its unique id, [place] its place among the fields of
     * the same `id` in the window, those without one counted together.
     */
    @Synchronized
    fun secret(window: Int, field: Field, unique: String?, place: Int): Boolean {
        // Both names are kept, because Android doesn't always tell the unique one.
        val keys = listOfNotNull(unique?.let { "unique\n$it" }, "place\n${field.id.orEmpty()}\n$place")
        val known = windows[window]
        val yes = Secrets.secret(field) || known != null && (keys.any { it in known } || field.editable && "any\n${field.id.orEmpty()}" in known)
        if (yes) windows.getOrPut(window) { HashSet() }.addAll(keys)
        return yes
    }

    /**
     * The same for a field whose place isn't known, as one that comes with an announcement. Then any secret field of the
     * same `id` in the window counts, and without an `id` any secret field without one. A field with a unique id and no
     * `id` is told by the unique one.
     */
    @Synchronized
    fun source(window: Int, field: Field, unique: String?): Boolean {
        val known = windows[window]
        val id = field.id.orEmpty()
        val yes = Secrets.secret(field) || known != null && (
            unique != null && "unique\n$unique" in known ||
                (unique == null || field.id != null) && ("any\n$id" in known || known.any { it.startsWith("place\n$id\n") })
            )
        if (yes) mark(window, field.id, unique)
        return yes
    }

    /** A field whose place isn't known is secret. Every field of its `id` in the window counts as secret from now on. */
    @Synchronized
    fun mark(window: Int, id: String?, unique: String?) {
        val keys = windows.getOrPut(window) { HashSet() }
        keys.add("any\n${id.orEmpty()}")
        unique?.let { keys.add("unique\n$it") }
    }

    @Synchronized
    fun forget(window: Int) {
        windows.remove(window)
    }
}
