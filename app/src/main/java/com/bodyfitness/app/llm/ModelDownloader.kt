package com.bodyfitness.app.llm

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

sealed interface DownloadState {
  data object Idle : DownloadState

  /** Accepted but not transferring: waiting for Wi-Fi, a connection, or a retry. */
  data object Waiting : DownloadState

  data class Running(val bytes: Long, val total: Long, val verifying: Boolean) : DownloadState

  data class Failed(val message: String) : DownloadState
}

/** Starts, cancels and observes model downloads. */
@Singleton
class ModelDownloader @Inject constructor(@ApplicationContext private val context: Context) {

  private val workManager: WorkManager
    get() = WorkManager.getInstance(context)

  /**
   * @param replace restart the job even if one is queued or running, so changed network rules
   *   apply. Nothing is lost: the new job resumes from the partial file.
   */
  fun start(model: DownloadableModel, wifiOnly: Boolean, replace: Boolean = false) {
    val request =
      OneTimeWorkRequestBuilder<ModelDownloadWorker>()
        .setInputData(workDataOf(ModelDownloadWorker.KEY_MODEL_ID to model.id))
        .setConstraints(
          Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        )
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
        .build()
    // KEEP by default: a second tap must not restart a download that is already under way.
    val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
    workManager.enqueueUniqueWork(workName(model.id), policy, request)
  }

  fun cancel(modelId: String) {
    workManager.cancelUniqueWork(workName(modelId))
  }

  fun observe(modelId: String): Flow<DownloadState> =
    workManager
      .getWorkInfosForUniqueWorkFlow(workName(modelId))
      .map { infos -> infos.lastOrNull().toDownloadState() }
      .distinctUntilChanged()

  /** The state of each download in [modelIds], by id. */
  fun observeAll(modelIds: List<String>): Flow<Map<String, DownloadState>> =
    if (modelIds.isEmpty()) flowOf(emptyMap())
    else combine(modelIds.map { id -> observe(id).map { id to it } }) { it.toMap() }

  private fun WorkInfo?.toDownloadState(): DownloadState =
    when (this?.state) {
      null, WorkInfo.State.SUCCEEDED, WorkInfo.State.CANCELLED -> DownloadState.Idle
      WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> DownloadState.Waiting
      WorkInfo.State.RUNNING -> {
        val total = progress.getLong(ModelDownloadWorker.KEY_TOTAL, 0L)
        if (total <= 0L) {
          DownloadState.Waiting
        } else {
          DownloadState.Running(
            bytes = progress.getLong(ModelDownloadWorker.KEY_BYTES, 0L),
            total = total,
            verifying = progress.getBoolean(ModelDownloadWorker.KEY_VERIFYING, false),
          )
        }
      }
      WorkInfo.State.FAILED ->
        DownloadState.Failed(outputData.getString(ModelDownloadWorker.KEY_ERROR) ?: "The download failed")
    }

  private fun workName(modelId: String) = "model-download-$modelId"
}
