package com.kypopete.portalhub

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlin.concurrent.thread

/** Refreshes the list and games once a day, so new games are ready before the hub is opened. */
class SyncJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            val worked = runCatching { Store(applicationContext).sync() }.isSuccess
            jobFinished(params, !worked)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    companion object {
        private const val ID = 1
        private const val DAY = 24 * 60 * 60 * 1000L

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(ID) != null) return
            scheduler.schedule(
                JobInfo.Builder(ID, ComponentName(context, SyncJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(DAY)
                    .setPersisted(true)
                    .build(),
            )
        }
    }
}
