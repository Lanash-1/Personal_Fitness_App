package com.bodyfitness.app.feature.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.backup.BackupException
import com.bodyfitness.app.data.backup.BackupManager
import com.bodyfitness.app.data.backup.BackupSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface BackupState {
  data object Idle : BackupState

  /** Something is being written or read; [what] says which. */
  data class Working(val what: String) : BackupState

  data object Saved : BackupState

  /** A backup was read and found usable; the user has yet to say whether it should replace their data. */
  data class ReadyToRestore(val summary: BackupSummary) : BackupState

  /** The backup is in place for the next start: the app must restart now. */
  data object Restart : BackupState

  data class Failed(val message: String) : BackupState
}

@HiltViewModel
class BackupViewModel @Inject constructor(@ApplicationContext private val context: Context, private val backups: BackupManager, private val clock: Clock) : ViewModel() {

  private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
  val state: StateFlow<BackupState> = _state.asStateFlow()

  /** The name offered for a new backup file. */
  fun suggestedName(): String = "bodyfitness-backup-${LocalDate.now(clock)}.zip"

  /** Writes a backup to the place the user picked. */
  fun save(target: Uri) {
    if (_state.value is BackupState.Working) return
    _state.value = BackupState.Working("Saving your backup…")
    viewModelScope.launch {
      _state.value =
        try {
          val out = context.contentResolver.openOutputStream(target) ?: throw BackupException("The file could not be written there.")
          backups.export(out)
          BackupState.Saved
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (error: Exception) {
          Log.w(TAG, "Backup failed", error)
          // Half a backup is worse than none: it looks like one.
          runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
          BackupState.Failed((error as? BackupException)?.message ?: "The backup could not be saved. Check that there is space, then try again.")
        }
    }
  }

  /** Reads the file the user picked and, if it is usable, asks before anything is replaced. */
  fun open(source: Uri) {
    if (_state.value is BackupState.Working) return
    _state.value = BackupState.Working("Reading the backup…")
    viewModelScope.launch {
      _state.value =
        try {
          val input = context.contentResolver.openInputStream(source) ?: throw BackupException("The file could not be opened.")
          BackupState.ReadyToRestore(input.use { backups.stage(it) })
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (error: Exception) {
          BackupState.Failed((error as? BackupException)?.message ?: "The file could not be opened.")
        }
    }
  }

  fun confirmRestore() {
    _state.value = if (backups.commit()) BackupState.Restart else BackupState.Failed("The backup could not be put in place. Nothing was changed.")
  }

  fun cancelRestore() {
    backups.discard()
    _state.value = BackupState.Idle
  }

  private companion object {
    const val TAG = "Backup"
  }
}
