package com.atlas.fm
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.*
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.TimeUnit

object Idx {
    var n by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
    private var job: Job? = null
    private var tick: Job? = null
    private fun file(c: Context) = File(c.filesDir, "idx.txt")
    fun start(c: Context, sc: CoroutineScope, root: String, hidden: Boolean) {
        sc.launch(Dispatchers.IO) {
            if (Native.ok && file(c).exists()) n = Native.sf(0) { Native.indexLoad(file(c).path).toInt() }
            if (!file(c).exists() || System.currentTimeMillis() - file(c).lastModified() > 6 * 3_600_000L) rebuild(c, sc, root, hidden)
        }
        runCatching {
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("atlas-index", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<IdxWorker>(6, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).build())
        }
    }
    fun rebuild(c: Context, sc: CoroutineScope, root: String, hidden: Boolean) {
        if (!Native.ok || busy) return
        job = sc.launch(Dispatchers.IO) {
            busy = true
            try { n = Native.sf(0) { Native.indexBuild(root, hidden).toInt() }; Native.sf("") { Native.indexSave(file(c).path) } } finally { busy = false }
        }
    }
    fun dirty(c: Context, sc: CoroutineScope, root: String, hidden: Boolean) {
        tick?.cancel()
        tick = sc.launch { delay(15_000); rebuild(c, sc, root, hidden) }
    }
}

class IdxWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!Native.ok) return@withContext Result.success()
        val st = Store(applicationContext)
        val root = android.os.Environment.getExternalStorageDirectory().absolutePath
        runCatching { Native.indexBuild(root, st.hidden); Native.indexSave(File(applicationContext.filesDir, "idx.txt").path) }
        Result.success()
    }
}
