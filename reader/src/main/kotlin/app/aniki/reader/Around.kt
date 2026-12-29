package app.aniki.reader

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import app.aniki.core.Secrets

/**
 * What the phone says about its keyboard, its password apps and its browsers, for `Secrets.app`. Asked again at most
 * every ten minutes, and whenever the service connects.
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
        browsers = browsing()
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
