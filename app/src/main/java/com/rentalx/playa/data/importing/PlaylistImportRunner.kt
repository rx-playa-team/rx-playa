package com.rentalx.playa.data.importing

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.rentalx.playa.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One playlist import, running on its own.
 *
 * Matching a Spotify, Yandex Music or SoundCloud playlist is a network walk of
 * tens of searches and takes minutes. It used to live in the sheet that started
 * it, so closing the sheet — or leaving the app for another one — cancelled a
 * half-finished transfer and lost every match already paid for. The work now
 * belongs to the process rather than to a screen: the sheet watches it, may be
 * dismissed while it runs, and comes back to the same progress.
 *
 * Not a foreground service on purpose. An import is bounded work that finishes
 * on its own, and the notification reports how it ended; a service with a
 * permanent entry in the shade would outlive the interest in it. A process the
 * system reclaims takes the import with it, and the notification says so.
 */
object PlaylistImportRunner {

    enum class Stage { READING, MATCHING, SAVING, DONE, FAILED }

    /** What the sheet and the notification read. Immutable, so a frame cannot see half of it. */
    data class Task(
        val source: String,
        val title: String,
        val stage: Stage,
        val done: Int = 0,
        val total: Int = 0,
        val message: String? = null,
    ) {
        val running: Boolean get() = stage == Stage.READING || stage == Stage.MATCHING || stage == Stage.SAVING
    }

    private val _task = MutableStateFlow<Task?>(null)
    val task: StateFlow<Task?> = _task.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun isRunning(): Boolean = _task.value?.running == true

    /**
     * Starts [work] in the app's own scope and reports what it is doing.
     *
     * [work] receives a reporter and must call it when it moves stage or matches
     * another row; the runner owns everything else — the flow the sheet reads,
     * the notification that outlives the sheet, and the guard against two
     * imports fighting over the same playlist store.
     */
    fun start(
        context: Context,
        source: String,
        title: String,
        work: suspend (report: (Stage, Int, Int, String?) -> Unit) -> Unit,
    ): Boolean {
        if (isRunning()) return false
        val app = context.applicationContext
        _task.value = Task(source, title, Stage.READING)
        job = scope.launch {
            try {
                work { stage, done, total, message ->
                    _task.value = Task(source, title, stage, done, total, message)
                }
                _task.value = _task.value?.copy(stage = Stage.DONE)
                notify(app, source, title, failed = false, message = null)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                _task.value = null
                throw cancelled
            } catch (failure: Exception) {
                _task.value = _task.value?.copy(stage = Stage.FAILED, message = failure.message)
                notify(app, source, title, failed = true, message = failure.message)
            }
        }
        return true
    }

    /** Forgets the finished task, once its result has been dealt with. */
    fun clear() {
        if (isRunning()) return
        _task.value = null
    }

    fun cancel() {
        job?.cancel()
        job = null
        _task.value = null
    }

    private fun notify(context: Context, source: String, title: String, failed: Boolean, message: String?) {
        val manager = NotificationManagerCompat.from(context)
        if (manager.getNotificationChannelCompat(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.playlist_import_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val text = if (failed) {
            context.getString(R.string.playlist_import_failed, source, message.orEmpty())
        } else {
            context.getString(R.string.playlist_import_done, source, title)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(context.getString(R.string.playlist_import_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private const val CHANNEL_ID = "playlist_import"
    private const val NOTIFICATION_ID = 4211
}
