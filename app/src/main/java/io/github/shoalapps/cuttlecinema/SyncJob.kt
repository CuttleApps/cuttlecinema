package io.github.shoalapps.cuttlecinema

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Syncs while the app isn't open. Android picks the moment, and only when there's a connection. */
class SyncJob : JobService() {
    private val jobs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        jobs[params.jobId] = AppGraph.scope.launch {
            val done = AppGraph.nuvio.syncByItself()
            // The one that comes round anyway has no need to be tried again sooner.
            jobFinished(params, !done && params.jobId == SOON)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        jobs.remove(params.jobId)?.cancel()
        return params.jobId == SOON
    }

    companion object {
        private const val SOON = 1
        private const val NOW_AND_THEN = 2
        private const val EVERY_MS = 6 * 60 * 60_000L

        private fun about(context: Context, id: Int) =
            JobInfo.Builder(id, ComponentName(context, SyncJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)

        /** Something is left to send, so this goes as soon as there's a connection again. */
        fun soon(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(SOON) == null) runCatching { scheduler.schedule(about(context, SOON).build()) }
        }

        /** Has it come round every few hours, or no longer. */
        fun keepUp(context: Context, on: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            when {
                !on -> { scheduler.cancel(SOON); scheduler.cancel(NOW_AND_THEN) }
                scheduler.getPendingJob(NOW_AND_THEN) == null -> runCatching { scheduler.schedule(about(context, NOW_AND_THEN).setPeriodic(EVERY_MS).build()) }
            }
        }

        fun online(context: Context) = context.getSystemService(ConnectivityManager::class.java).activeNetwork != null
    }
}
