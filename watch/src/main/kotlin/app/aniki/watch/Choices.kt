package app.aniki.watch

import android.content.Context
import java.util.Calendar

/** When to record every single heartbeat. It costs far more battery than the rest. */
enum class Beating(val title: String) {
    NIGHTS("nights"),
    ALWAYS("always"),
    OFF("off"),
    ;

    /** Whether this is the time for it. A night runs from ten in the evening to nine in the morning. */
    fun now(t: Long): Boolean = when (this) {
        ALWAYS -> true
        OFF -> false
        NIGHTS -> Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.HOUR_OF_DAY).let { it >= 22 || it < 9 }
    }

    fun next(): Beating = entries[(ordinal + 1) % entries.size]
}

/** The owner's few choices on the watch. */
class Choices(context: Context) {
    private val store = context.getSharedPreferences("choices", Context.MODE_PRIVATE)

    var recording: Boolean
        get() = store.getBoolean("recording", true)
        set(value) = store.edit().putBoolean("recording", value).apply()

    var beats: Beating
        get() = runCatching { Beating.valueOf(store.getString("beats", null)!!) }.getOrDefault(Beating.NIGHTS)
        set(value) = store.edit().putString("beats", value.name).apply()
}
