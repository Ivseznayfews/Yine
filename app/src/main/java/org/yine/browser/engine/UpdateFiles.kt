package org.yine.browser.engine

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Network
import android.os.Build
import android.os.StatFs
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.yine.browser.data.AppRelease
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection

/** Only public release assets. This client has no access to the browser's cookie stores. */
internal class UpdateFiles(private val app: Context) {
    private val directory get() = File(app.cacheDir,"verified-updates")
    private val partial get() = File(app.cacheDir,"yine-update.part")
    fun file(release: AppRelease) = File(directory,release.filename)

    fun clean(keep: AppRelease?) {
        partial.delete()
        directory.listFiles()?.filter { it.name!=keep?.filename }?.forEach { it.delete() }
    }

    fun installedAbi(): String = ZipFile(app.applicationInfo.sourceDir).use { archive ->
        Build.SUPPORTED_ABIS.first { it in AppRelease.architectures && archive.getEntry("lib/$it/libxul.so")!=null }
    }

    private suspend fun <T> request(url: String, network: Network?,
                                    read: suspend (InputStream,Long,String?)->T): T {
        var uri = URI(url)
        var tagged: String? = null
        repeat(5) {
            currentCoroutineContext().ensureActive()
            require(AppRelease.allowedDownload(uri))
            if (uri.host=="github.com" && uri.toString()!=AppRelease.MANIFEST) {
                if (url!=AppRelease.MANIFEST) require(uri.toString()==url)
                tagged=uri.toString()
            }
            val connection = (network?.openConnection(uri.toURL()) ?: uri.toURL().openConnection()) as HttpsURLConnection
            try {
                connection.instanceFollowRedirects=false
                connection.useCaches=false
                connection.connectTimeout=12000
                connection.readTimeout=18000
                connection.setRequestProperty("Accept-Encoding","identity")
                connection.setRequestProperty("User-Agent","Yine-Android-Updater")
                when (val status=connection.responseCode) {
                    301,302,303,307,308 -> uri=uri.resolve(requireNotNull(connection.getHeaderField("Location")))
                    200 -> return connection.inputStream.use { read(it,connection.contentLengthLong,tagged) }
                    else -> throw IOException("HTTP $status")
                }
            } finally { connection.disconnect() }
        }
        throw IOException("Too many redirects")
    }

    suspend fun latest(): AppRelease {
        val abi=installedAbi()
        return request(AppRelease.MANIFEST,null) { input,length,tagged ->
            require(length<=AppRelease.MAX_LIST)
            val bytes=ByteArray(AppRelease.MAX_LIST+1)
            var offset=0
            while (offset<bytes.size) {
                currentCoroutineContext().ensureActive()
                val n=input.read(bytes,offset,bytes.size-offset)
                if (n<0) break
                offset+=n
            }
            require(offset<=AppRelease.MAX_LIST && (length<0 || length==offset.toLong()))
            val release=AppRelease.parse(String(bytes,0,offset,Charsets.UTF_8),abi)
            require(tagged==null || tagged==release.manifestUrl)
            release
        }
    }

    suspend fun download(release: AppRelease, wifi: Network?, progress: (Long,Long)->Unit) {
        clean(null)
        try {
            request(release.url,wifi) { input,size,_ ->
                require(size in 1..AppRelease.MAX_APK)
                // Leave room for the installer's working copy without evicting other apps' caches.
                if (StatFs(app.cacheDir.absolutePath).availableBytes < size*2 + 32L*1024*1024) throw NoSpace()
                partial.outputStream().buffered().use { output ->
                    val buffer=ByteArray(64*1024)
                    var written=0L
                    var last=-1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n=input.read(buffer)
                        if (n<0) break
                        written+=n
                        require(written<=size)
                        output.write(buffer,0,n)
                        val percent=(100*written/size).toInt()
                        if (percent!=last) { progress(written,size); last=percent }
                    }
                    if (written!=size) throw IOException("Short response")
                }
            }
            currentCoroutineContext().ensureActive()
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
            // PackageManager expects a .apk suffix. A file is never offered to the installer before verification.
            val saved=file(release)
            if (!partial.renameTo(saved)) throw IOException()
            try { verify(saved,release) } catch (e: Exception) { saved.delete(); throw e }
        } finally { partial.delete() }
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val records = if (Build.VERSION.SDK_INT>=28) info.signingInfo?.apkContentsSigners else info.signatures
        return records.orEmpty().map { AppRelease.sha256(it.toByteArray()) }.toSet()
    }

    @Suppress("DEPRECATION")
    suspend fun verify(apk: File, release: AppRelease) {
        require(apk.isFile && apk.length() in 1..AppRelease.MAX_APK)
        val hash=MessageDigest.getInstance("SHA-256")
        apk.inputStream().use { input ->
            val bytes=ByteArray(128*1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n=input.read(bytes)
                if (n<0) break
                hash.update(bytes,0,n)
            }
        }
        require(AppRelease.hex(hash.digest())==release.sha256)
        val flags=if (Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val pm=app.packageManager
        val current=pm.getPackageInfo(app.packageName,flags)
        val next=requireNotNull(pm.getPackageArchiveInfo(apk.absolutePath,flags))
        require(next.packageName==current.packageName && next.versionName==release.version &&
            release.newerThan(current.versionName.orEmpty()) &&
            PackageInfoCompat.getLongVersionCode(next)>PackageInfoCompat.getLongVersionCode(current))
        require(requireNotNull(next.applicationInfo).minSdkVersion<=Build.VERSION.SDK_INT)
        val expected=signers(current)
        require(expected.isNotEmpty() && signers(next)==expected)
        require(release.abi==installedAbi())
        ZipFile(apk).use { require(it.getEntry("lib/"+release.abi+"/libxul.so")!=null) }
    }

    class NoSpace : IOException()
}
