package `in`.bipul.contacts.backup

import android.app.job.JobParameters
import android.app.job.JobService
import `in`.bipul.contacts.contactsApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Saves the automatic backup that was waiting for Wi-Fi (mobile data is off for backups). */
class AutoBackupJob : JobService() {

    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = contactsApp
        work = app.scope.launch {
            app.autoBackup.saveWaiting()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        // Wi-Fi went away first: try again when it's back.
        return true
    }
}
