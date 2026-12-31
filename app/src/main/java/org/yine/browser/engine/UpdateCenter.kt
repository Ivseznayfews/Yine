package org.yine.browser.engine

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import androidx.core.content.edit
import kotlinx.coroutines.*
import org.yine.browser.BuildConfig
import org.yine.browser.data.AppRelease
import org.yine.browser.data.AtomRepository
import org.yine.browser.data.UpdateRoute
import org.yine.browser.data.UpdateSource
import org.yine.browser.data.UpdateTransfer
import java.io.IOException

/** One transfer per process. A background job can prepare an APK but cannot launch the installer. */
class UpdateCenter private constructor(private val app: Application) {
    companion object {
        private var instance: UpdateCenter? = null
        fun get(application: Application): UpdateCenter = instance ?: UpdateCenter(application).also { instance=it }
        private const val JOB_ID=41820
        private const val INTERVAL=12*60*60*1000L
        const val MIME="application/vnd.android.package-archive"
    }

    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val store=app.getSharedPreferences("updates",Context.MODE_PRIVATE)
    internal var route by mutableStateOf(UpdateRoute.entries.firstOrNull {
        it.name==store.getString("route",null)
    } ?: UpdateRoute.AUTO)
        private set
    internal var repository by mutableStateOf(route.repository(AtomRepository.parse(store.getString("atom_repo",null))))
        private set
    internal var lastSource by mutableStateOf(UpdateSource.entries.firstOrNull { it.name==store.getString("source",null) })
        private set

    internal fun chooseRoute(next: UpdateRoute, atom: AtomRepository?=null) {
        if (busy || !supported) return
        val selected=next.repository(atom)
        if (route==next && repository?.path==selected?.path) return
        route=next
        repository=selected
        lastSource=null
        lastCheck=0L
        store.edit {
            putString("route",next.name)
            putString("atom_repo",selected?.path?.takeIf { next==UpdateRoute.ATOMGIT && it!=AtomRepository.official.path })
            remove("source")
            remove("last")
        }
        check()
    }
    private val files=UpdateFiles(app)
    private var task: Job?=null
    private var automatic=false
    private var suppressed=store.getString("paused",null)
    private val sameBuild=store.getString("checked_build",null)==BuildConfig.VERSION_NAME
    private var attempt=if (sameBuild) store.getLong("attempt",0) else 0L
    val supported=BuildConfig.APPLICATION_ID=="org.yine.browser" && !BuildConfig.DEBUG
    var enabled by mutableStateOf(supported && store.getBoolean("check",true))
        private set
    var wifiDownload by mutableStateOf(store.getBoolean("wifi",true))
        private set
    var lastCheck by mutableLongStateOf(if (sameBuild) store.getLong("last",0) else 0L)
        private set
    internal var available by mutableStateOf(runCatching {
        AppRelease(store.getString("version","").orEmpty(),store.getString("abi","").orEmpty(),
            store.getString("hash","").orEmpty()).takeIf { supported && it.newerThan(BuildConfig.VERSION_NAME) }
    }.getOrNull())
        private set
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set
    var error by mutableStateOf("")
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var savedBytes by mutableLongStateOf(0L)
        private set
    var downloading by mutableStateOf(false)
        private set
    val notice: String? get() = available?.let { if (ready) "安装 ${it.version}" else "发现 ${it.version}" }

    private fun wifi(): Network? {
        val service=app.getSystemService(ConnectivityManager::class.java) ?: return null
        val active=service.activeNetwork ?: return null
        val caps=service.getNetworkCapabilities(active) ?: return null
        return active.takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) }
    }

    fun onForeground() {
        schedule()
        if (enabled) startAuto()
        else if (supported && !initialized) launchWork { prepare(false) }
    }

    private fun schedule() {
        if (!supported) return
        val scheduler=app.getSystemService(JobScheduler::class.java) ?: return
        runCatching {
            if (!enabled) scheduler.cancel(JOB_ID)
            else if (scheduler.getPendingJob(JOB_ID)==null) {
                scheduler.schedule(JobInfo.Builder(JOB_ID,ComponentName(app,ReleaseCheckService::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setPeriodic(INTERVAL).setRequiresStorageNotLow(true).build())
            }
        }
    }

    fun setChecking(value: Boolean) {
        enabled=supported && value
        store.edit { putBoolean("check",enabled) }
        if (!enabled && automatic) task?.cancel()
        onForeground()
    }

    fun setWifi(value: Boolean) {
        wifiDownload=value
        store.edit { putBoolean("wifi",value) }
        if (!value && automatic) task?.cancel()
        if (value) { suppress(null); startAuto() }
    }

    private fun suppress(version: String?) {
        suppressed=version
        store.edit { putString("paused",version) }
    }

    private fun launchWork(auto: Boolean=false, block: suspend ()->Unit): Job? {
        if (!supported || busy) return null
        busy=true
        automatic=auto
        error=""
        progress=0f
        val job=scope.launch(start=CoroutineStart.LAZY) {
            try { block() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: UpdateTransfer.NoSpace) { error="存储空间不足，请清理后重试" }
            catch (_: IOException) {
                error=if (route==UpdateRoute.ATOMGIT) "无法获取 AtomGit 更新，请检查网络、仓库地址和发行版附件"
                else "暂时无法获取更新，请检查网络或切换更新线路"
            }
            catch (_: Exception) { error="版本或安装包验证失败，已停止更新" }
            finally { busy=false; automatic=false; downloading=false; status=""; progress=0f }
        }
        task=job
        job.start()
        return job
    }

    internal fun startAuto(): Job? {
        if (!enabled || busy) return null
        val now=System.currentTimeMillis()
        val due=now-lastCheck !in 0 until INTERVAL && now-attempt !in 0 until 30*60*1000L
        val cached=available
        if (!due && cached==null) {
            if (!initialized) return launchWork(true) { withContext(Dispatchers.IO) { files.clean(null) }; initialized=true }
            return null
        }
        if (!due && initialized && (ready || !wifiDownload || cached?.version==suppressed || wifi()==null)) return null
        return launchWork(true) {
            if (!initialized) prepare(false)
            if (due) fetch()
            prepare(true)
        }
    }
    private var initialized=false

    fun check() { launchWork { if (!initialized) prepare(false); fetch(); prepare(enabled) } }

    private suspend fun fetch() {
        status="正在检查正式版"
        attempt=System.currentTimeMillis()
        store.edit {
            putString("checked_build",BuildConfig.VERSION_NAME)
            putLong("last",lastCheck)
            putLong("attempt",attempt)
        }
        val latest=route.attempt { source ->
            status="正在检查更新 · "+source.label
            val result=withContext(Dispatchers.IO) { files.latest(source,repository) }
            result.checkFreshness(BuildConfig.VERSION_NAME,available)
            lastSource=source
            result
        }
        val newer=latest.takeIf { it.newerThan(BuildConfig.VERSION_NAME) }
        if (available!=newer) { ready=false; initialized=false; suppress(null) }
        available=newer
        lastCheck=System.currentTimeMillis()
        store.edit {
            putLong("last",lastCheck)
            putString("source",lastSource?.name)
            putString("version",newer?.version)
            putString("abi",newer?.abi)
            putString("hash",newer?.sha256)
        }
    }

    private suspend fun prepare(allowAuto: Boolean) {
        val release=available
        if (!initialized) {
            status="正在核对本机文件"
            ready=withContext(Dispatchers.IO) {
                files.clean(release)
                if (release==null || !files.file(release).exists()) false
                else try { files.verify(files.file(release),release); true }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { files.clean(null); false }
            }
            savedBytes=if (release==null || ready) 0L else withContext(Dispatchers.IO) { files.savedBytes(release) }
            initialized=true
        }
        if (release==null || ready || !allowAuto || !enabled || !wifiDownload || suppressed==release.version) return
        val network=wifi() ?: return
        automatic=true
        transfer(release,network)
    }

    fun downloadNow() {
        val release=available ?: return
        launchWork { suppress(null); transfer(release,null) }
    }

    private suspend fun transfer(release: AppRelease,network: Network?) {
        ready=false
        downloading=true
        try {
            route.attempt(lastSource) { source ->
                progress=0f
                status="正在下载 ${release.version} · "+source.label
                withContext(Dispatchers.IO) {
                    files.download(release,network,source,repository) { received,total ->
                        savedBytes=received
                        progress=if (total>0) received.toFloat()/total else 0f
                        if (received==total) status="正在核对安装包和签名"
                    }
                }
                lastSource=source
                store.edit { putString("source",source.name) }
            }
            ready=true
        } finally {
            savedBytes=withContext(NonCancellable+Dispatchers.IO) { files.savedBytes(release) }
        }
    }

    fun cancel() { if (downloading) suppress(available?.version); task?.cancel() }

    fun discard() {
        launchWork {
            suppress(available?.version)
            ready=false
            withContext(Dispatchers.IO) { files.clean(null) }
            savedBytes=0L
        }
    }

    /** Recheck at the moment of an explicit installation request, even after a successful download. */
    internal fun install(open: (Intent)->Boolean) {
        val release=available ?: return
        if (!ready) return
        launchWork {
            status="正在复核安装包"
            val apk=files.file(release)
            try { withContext(Dispatchers.IO) { files.verify(apk,release) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) {
                ready=false
                withContext(Dispatchers.IO) { files.clean(null) }
                throw e
            }
            val uri=FileProvider.getUriForFile(app,app.packageName+".images",apk)
            val view=Intent(Intent.ACTION_VIEW).setDataAndType(uri,MIME).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val target=app.packageManager.queryIntentActivities(view,
                PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY).firstOrNull()?.activityInfo
            if (target==null || !open(view.setClassName(target.packageName,target.name)))
                error="无法打开系统安装器，请稍后重试或从版本页手动安装"
        }
    }
}

class ReleaseCheckService: JobService() {
    private var running: Job?=null
    override fun onStartJob(params: JobParameters): Boolean {
        val job=UpdateCenter.get(application).startAuto() ?: return false
        if (job.isCompleted) return false
        running=job
        job.invokeOnCompletion {
            if (running===job) { running=null; jobFinished(params,false) }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        val job=running
        running=null
        job?.cancel()
        return false
    }
}
