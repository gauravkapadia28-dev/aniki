package app.aniki

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Keeps the screens shut until the phone knows its owner again (P1). It is the phone's own lock that asks, and Aniki
 * learns nothing but whether it opened. On a phone without a lock there is nothing to ask for.
 */
class Gate(private val context: Context, private val wanted: () -> Boolean, private val now: () -> Long = SystemClock::elapsedRealtime) {
    private val state = MutableStateFlow(false)

    /** Whether the screens may be shown. */
    val open: StateFlow<Boolean> = state

    /** When the screens were left, or null while they are looked at. */
    private var left: Long? = null
    private var asked = false
    private var asking = false

    val possible: Boolean get() = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    /** Whether Aniki is kept behind the phone's lock. One that is wanted on a phone without a lock keeps nothing shut. */
    val locks: Boolean get() = wanted() && possible

    /** Somebody comes. After more than a minute, or in a new start, they are asked once. */
    fun comes(ask: () -> Unit) {
        val away = left?.let { now() - it }
        left = null
        if (!locks) {
            state.value = true
        } else if (state.value && away != null && away > AWAY) {
            state.value = false
            asked = false
        }
        if (!state.value && !asked) {
            asked = true
            ask()
        }
    }

    fun goes() {
        if (state.value) left = now()
    }

    fun ask(activity: Activity) {
        if (asking) return
        asking = true
        BiometricPrompt.Builder(activity).setTitle("Open Aniki").setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build().authenticate(
            CancellationSignal(), activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = answered(true)
                override fun onAuthenticationError(code: Int, words: CharSequence) = answered(false)
            },
        )
    }

    internal fun answered(yes: Boolean) {
        asking = false
        if (yes) {
            state.value = true
            asked = false
            left = null
        }
    }

    private companion object {
        const val AWAY = 60_000L
    }
}
