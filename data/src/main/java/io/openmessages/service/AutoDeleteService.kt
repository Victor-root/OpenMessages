package io.openmessages.service

import android.annotation.SuppressLint
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dagger.android.AndroidInjection
import io.openmessages.common.util.extensions.jobScheduler
import io.openmessages.interactor.DeleteOldMessages
import io.openmessages.util.note
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.kotlin.plusAssign
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class AutoDeleteService : JobService() {

    companion object {
        private const val JOB_ID = 8120235

        @SuppressLint("MissingPermission") // Added in [presentation]'s AndroidManifest.xml
        fun scheduleJob(context: Context) {
            // Scheduling it again would start its day over, and at each launch put it off for good
            if (context.jobScheduler.allPendingJobs.any { job -> job.id == JOB_ID }) {
                note { "automatic deletion job already planned" }
                return
            }
            note { "planning the daily automatic deletion job" }
            val serviceComponent = ComponentName(context, AutoDeleteService::class.java)
            val periodicJob = JobInfo.Builder(JOB_ID, serviceComponent)
                    .setPeriodic(TimeUnit.DAYS.toMillis(1))
                    .setPersisted(true)
                    .build()

            context.jobScheduler.schedule(periodicJob)
        }

        fun cancelJob(context: Context) {
            note { "automatic deletion off, its job cancelled" }
            context.jobScheduler.cancel(JOB_ID)
        }
    }

    @Inject lateinit var deleteOldMessages: DeleteOldMessages

    private val disposables = CompositeDisposable()

    override fun onStartJob(params: JobParameters?): Boolean {
        note { "automatic deletion job started by the system" }
        AndroidInjection.inject(this)
        disposables += deleteOldMessages
        deleteOldMessages.execute(Unit) {
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        note { "automatic deletion job stopped by the system before its end" }
        disposables.dispose()
        return true
    }
}
