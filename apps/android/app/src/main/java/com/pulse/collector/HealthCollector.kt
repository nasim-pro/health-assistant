package com.pulse.collector

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.roundToLong

object HealthCollector {
    val readPermissions = setOf(
        androidx.health.connect.client.permission.HealthPermission.getReadPermission(HeartRateRecord::class),
        androidx.health.connect.client.permission.HealthPermission.getReadPermission(SleepSessionRecord::class),
        androidx.health.connect.client.permission.HealthPermission.getReadPermission(StepsRecord::class),
    )
    val backgroundPermission = androidx.health.connect.client.permission.HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
    val permissions = readPermissions + backgroundPermission

    suspend fun collect(context: Context): Int {
        val client = HealthConnectClient.getOrCreate(context)
        val end = Instant.now()
        val start = end.minus(30, ChronoUnit.DAYS)
        val range = TimeRangeFilter.between(start, end)
        val sourceRows = mutableListOf<ObservationEntity>()
        val hr = client.readRecords(ReadRecordsRequest(HeartRateRecord::class, range))
        for (record in hr.records) for (sample in record.samples) {
            sourceRows += ObservationEntity("hr-${record.metadata.id}-${sample.time.toEpochMilli()}", "heart_rate", sample.time.toString(), null, sample.beatsPerMinute.toDouble(), "bpm", record.metadata.dataOrigin.packageName)
        }
        val sleep = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, range))
        for (record in sleep.records) {
            val sleepStages = setOf(SleepSessionRecord.STAGE_TYPE_SLEEPING, SleepSessionRecord.STAGE_TYPE_LIGHT, SleepSessionRecord.STAGE_TYPE_DEEP, SleepSessionRecord.STAGE_TYPE_REM)
            val asleepSeconds = record.stages.filter { it.stage in sleepStages }.sumOf { ChronoUnit.SECONDS.between(it.startTime, it.endTime).coerceAtLeast(0) }
            val minutes = (if (asleepSeconds > 0) asleepSeconds else ChronoUnit.SECONDS.between(record.startTime, record.endTime).coerceAtLeast(0)) / 60.0
            sourceRows += ObservationEntity("sleep-${record.metadata.id}", "sleep", record.startTime.toString(), record.endTime.toString(), minutes, "minutes", record.metadata.dataOrigin.packageName)
        }
        val steps = client.readRecords(ReadRecordsRequest(StepsRecord::class, range))
        for (record in steps.records) {
            sourceRows += ObservationEntity("steps-${record.metadata.id}", "steps", record.startTime.toString(), record.endTime.toString(), record.count.toDouble(), "steps", record.metadata.dataOrigin.packageName)
        }
        if (sourceRows.isNotEmpty()) PulseDatabase.get(context).observations().insertAll(sourceRows)
        return sourceRows.size
    }
}
