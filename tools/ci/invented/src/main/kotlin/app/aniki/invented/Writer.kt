package app.aniki.invented

import android.app.Activity
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.InsertRecordsResponse
import android.health.connect.datatypes.HeartRateRecord
import android.health.connect.datatypes.HeartRateRecord.HeartRateSample
import android.health.connect.datatypes.Metadata
import android.health.connect.datatypes.SleepSessionRecord
import android.health.connect.datatypes.SleepSessionRecord.Stage
import android.health.connect.datatypes.SleepSessionRecord.StageType
import android.health.connect.datatypes.StepsRecord
import android.health.connect.datatypes.WeightRecord
import android.health.connect.datatypes.units.Mass
import android.os.Bundle
import android.os.OutcomeReceiver
import android.util.Log
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Stands in for the health apps of a real phone: an invented night with its heartbeats, a walk and a weight.
 * Started with the extra "later", it corrects the weight and adds a second walk.
 */
class Writer : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val later = intent.getBooleanExtra("later", false)
        val waking = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(9, ChronoUnit.HOURS)
        fun at(minutes: Long): Instant = waking.plus(Duration.ofMinutes(minutes))

        val night = SleepSessionRecord.Builder(about("night"), at(-450), waking).setStages(
            listOf(
                Stage(at(-450), at(-400), StageType.STAGE_TYPE_SLEEPING_LIGHT),
                Stage(at(-400), at(-310), StageType.STAGE_TYPE_SLEEPING_DEEP),
                Stage(at(-310), at(-220), StageType.STAGE_TYPE_SLEEPING_REM),
                Stage(at(-220), at(-215), StageType.STAGE_TYPE_AWAKE),
                Stage(at(-215), waking, StageType.STAGE_TYPE_SLEEPING_LIGHT),
            ),
        ).build()
        val hearts = HeartRateRecord.Builder(about("hearts"), at(-450), waking, List(45) { HeartRateSample(52L + it % 7, at(-450 + it * 10L)) }).build()
        val walk = StepsRecord.Builder(about("walk"), at(60), at(80), 2_140).build()
        val weight = WeightRecord.Builder(about("weight", if (later) 2 else 1), at(15), Mass.fromGrams(if (later) 70_400.0 else 70_900.0)).build()
        val more = StepsRecord.Builder(about("another walk"), at(200), at(230), 3_020).build()

        val records = if (later) listOf(weight, more) else listOf(night, hearts, walk, weight)
        getSystemService(HealthConnectManager::class.java).insertRecords(
            records, mainExecutor,
            object : OutcomeReceiver<InsertRecordsResponse, HealthConnectException> {
                override fun onResult(result: InsertRecordsResponse) = say("wrote ${result.records.size} records")
                override fun onError(error: HealthConnectException) = say("could not write: ${error.errorCode} ${error.message}")
            },
        )
    }

    private fun say(text: String) {
        Log.i("Invented", text)
        finish()
    }

    private fun about(id: String, version: Long = 1) = Metadata.Builder().setClientRecordId(id).setClientRecordVersion(version).build()
}
