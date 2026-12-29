package app.aniki.reader

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.provider.Settings
import app.aniki.core.Secrets
import java.util.Locale

/**
 * What the phone says about its keyboard, its password apps and its browsers, for `Secrets.app`, and about its
 * settings and its home screen, for [Objections]. Asked again at most every ten minutes, and whenever the service
 * connects.
 */
class Around(private val context: Context) {
    @Volatile
    var keyboard: String? = null
        private set
    @Volatile
    var providers: Set<String> = emptySet()
        private set
    @Volatile
    var browsers: Set<String> = emptySet()
        private set
    /** Android's own settings, and the apps that can be the home screen. */
    @Volatile
    var settings: Set<String> = emptySet()
        private set
    @Volatile
    var homes: Set<String> = emptySet()
        private set

    /** What this phone calls its page for accessibility, in small letters, if it says. */
    @Volatile
    var page: String? = null
        private set
    private var asked: Long? = null

    @Synchronized
    fun ask(up: Long, anew: Boolean = false) {
        if (!anew && asked.let { it != null && up - it < AGAIN }) return
        asked = up
        keyboard = runCatching { setting("default_input_method") }.getOrNull()
        // Android hides some settings. Then every app that offers to keep passwords counts as one that does.
        var hidden = false
        val named = PASSWORDS.map {
            try {
                setting(it)
            } catch (e: SecurityException) {
                hidden = true
                null
            }
        }
        providers = Secrets.providers(*named.toTypedArray()) + if (hidden) offering() else emptySet()
        // Without an answer there is a sign less, and no more.
        val accessibility = answering(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), PackageManager.MATCH_SYSTEM_ONLY)
        page = accessibility.firstNotNullOfOrNull { runCatching { name(it) }.getOrNull() }
        settings = packages(accessibility + answering(Intent(Settings.ACTION_SETTINGS), PackageManager.MATCH_SYSTEM_ONLY))
        homes = packages(answering(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_ALL))
        browsers = browsing()
    }

    @Suppress("DEPRECATION")
    private fun answering(intent: Intent, flags: Int): List<ResolveInfo> =
        runCatching { context.packageManager.queryIntentActivities(intent, flags) }.getOrDefault(emptyList())

    private fun packages(found: List<ResolveInfo>) = found.mapNotNullTo(HashSet()) { it.activityInfo?.packageName }

    /** A page without a name of its own would get that of the whole settings, which stands in many places. */
    private fun name(found: ResolveInfo): String? {
        val activity = found.activityInfo ?: return null
        if (found.labelRes == 0 && found.nonLocalizedLabel == null && activity.labelRes == 0 && activity.nonLocalizedLabel == null) return null
        return found.loadLabel(context.packageManager).toString().trim().lowercase(Locale.ROOT).ifEmpty { null }
    }

    private fun setting(name: String): String? = Settings.Secure.getString(context.contentResolver, name)

    @Suppress("DEPRECATION")
    private fun offering(): Set<String> = SERVICES.flatMap {
        context.packageManager.queryIntentServices(Intent(it), PackageManager.MATCH_ALL)
    }.mapNotNullTo(HashSet()) { it.serviceInfo?.packageName }

    /** The apps that open pages of any host. */
    @Suppress("DEPRECATION")
    private fun browsing(): Set<String> = listOf("http", "https").flatMap {
        val page = Intent(Intent.ACTION_VIEW, Uri.Builder().scheme(it).authority("").build()).addCategory(Intent.CATEGORY_BROWSABLE)
        context.packageManager.queryIntentActivities(page, PackageManager.MATCH_ALL)
    }.mapNotNullTo(HashSet()) { it.activityInfo?.packageName }

    private companion object {
        const val AGAIN = 10 * 60_000L
        val PASSWORDS = listOf("autofill_service", "credential_service", "credential_service_primary")
        val SERVICES = listOf("android.service.autofill.AutofillService", "android.service.credentials.CredentialProviderService")
    }
}
