package com.luxpower.widget.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.luxpower.widget.BatteryWidgetProvider
import com.luxpower.widget.data.repository.AppContainer

class TelemetryUpdateWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        AppContainer.ensure(applicationContext)
        val telemetryResult = AppContainer.telemetryRepository.refreshTelemetry()
        AppContainer.scheduleRepository.refreshScheduleIfStale()
        BatteryWidgetProvider.updateAllWidgets(applicationContext)
        return if (telemetryResult.isSuccess) {
            Result.success()
        } else if (runAttemptCount < 2) {
            Result.retry()
        } else {
            Result.success()
        }
    }
}
