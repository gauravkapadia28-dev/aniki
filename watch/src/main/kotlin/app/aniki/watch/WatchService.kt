package app.aniki.watch

import android.content.pm.ServiceInfo
import android.os.Build
import app.aniki.record.RecorderService

/** The watch's service: a health tracker, which Android accepts from any app that may read sensors at a high rate. */
class WatchService : RecorderService() {
    override fun types(): List<Int> = if (Build.VERSION.SDK_INT >= 34) listOf(ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH) else listOf(0)
}
