package com.luxpower.widget.data.repository

import android.content.Context

object AppContainer {

    lateinit var telemetryRepository: TelemetryRepository
        private set

    lateinit var scheduleRepository: ScheduleRepository
        private set

    @Synchronized
    fun init(context: Context) {
        if (::telemetryRepository.isInitialized) return
        val appContext = context.applicationContext
        scheduleRepository = ScheduleRepository(appContext)
        telemetryRepository = TelemetryRepository(appContext, scheduleRepository)
    }

    fun ensure(context: Context) = init(context)
}
