package pt.checkinoffline.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import pt.checkinoffline.CheckInApplication
import retrofit2.HttpException
import java.util.concurrent.TimeUnit

class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CheckInApplication
        return try {
            app.repository.seedDemo()
            val api = app.apiFactory.create(app.preferences.settings.value.serverUrl)
            if (app.repository.synchronize(api)) Result.retry() else Result.success()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: HttpException) {
            if (error.code() >= 500 || error.code() in setOf(408, 429)) Result.retry()
            else Result.failure(workDataOf("message" to "Servidor · HTTP ${error.code()}"))
        } catch (_: Exception) {
            // WorkManager mantém os dados locais e volta a tentar com atraso exponencial.
            if (runAttemptCount < 5) Result.retry()
            else Result.failure(workDataOf("message" to "Não foi possível contactar o servidor."))
        }
    }
}

class SyncScheduler(context: Context) {
    private val manager = WorkManager.getInstance(context)
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    val state = manager.getWorkInfosForUniqueWorkFlow(IMMEDIATE)

    fun request(manual: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        manager.enqueueUniqueWork(
            IMMEDIATE,
            if (manual) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        manager.enqueueUniquePeriodicWork("checkin-periodic", ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private companion object {
        const val IMMEDIATE = "checkin-sync"
    }
}
