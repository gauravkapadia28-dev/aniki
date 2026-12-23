package app.aniki.record

import android.content.pm.ServiceInfo
import android.os.Build

/** The phone's service. Location is one of Android's accepted reasons, but only once it is allowed; the general one always works. */
class PhoneService : RecorderService() {
    override fun types(): List<Int> {
        val general = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else NONE
        val place = if (PhoneNeed.LOCATION.met(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else NONE
        return listOf(general or place, general)
    }

    private companion object {
        /** Before Android 14 a service needs no reason. */
        const val NONE = 0
    }
}
