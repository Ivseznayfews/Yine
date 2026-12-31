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
import org.yine.browser.data.AtomRepository
import org.yine.browser.data.SignedIndex
import org.yine.browser.data.UpdateSource
import org.yine.browser.data.UpdateTransfer
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection

/** Only public release assets. This client has no access to the browser's cookie stores. */
internal class UpdateFiles(private val app: Context) {
    private val directory get() = File(app.cacheDir,"verified-updates")
    private val incomplete get() = File(app.cacheDir,"pending-updates")
    private fun partial(release: AppRelease) = File(incomplete,release.sha256+".part")
    fun savedBytes(release: AppRelease) = partial(release).length()
    fun file(release: AppRelease) = File(directory,release.filename)

    fun clean(keep: AppRelease?) {
        File(app.cacheDir,"yine-update.part").delete()
        incomplete.listFiles()?.filter { it.name!=keep?.sha256?.plus(".part") }?.forEach { it.delete() }
        directory.listFiles()?.filter { it.name!=keep?.filename }?.forEach { it.delete() }
    }

    fun installedAbi(): String = ZipFile(app.applicationInfo.sourceDir).use { archive ->
        Build.SUPPORTED_ABIS.first { it in AppRelease.architectures && archive.getEntry("lib/$it/libxul.so")!=null }
    }

    private suspend fun <T> request(url: String, network: Network?, source: UpdateSource, offset: Long=0L,
                                    metadata: Boolean=false, read: suspend (InputStream,Long,String?,String?)->T): T {
        var uri = source.address(url)
        var tagged: String? = null
        repeat(5) {
            currentCoroutineContext().ensureActive()
            val target=source.upstream(uri,url)
            if (target.host=="github.com" && target.toString()!=AppRelease.MANIFEST) {
                tagged=target.toString()
            }
            val connection = (network?.openConnection(uri.toURL()) ?: uri.toURL().openConnection()) as HttpsURLConnection
            try {
                connection.instanceFollowRedirects=false
                connection.useCaches=false
                connection.connectTimeout=7500
                connection.readTimeout=if (metadata) 9000 else 18000
                connection.setRequestProperty("Accept-Encoding","identity")
                connection.setRequestProperty("User-Agent","Yine-Android-Updater")
                if (metadata) connection.setRequestProperty("Cache-Control","no-cache")
                if (offset>0L) connection.setRequestProperty("Range","bytes=$offset-")
                when (val status=connection.responseCode) {
                    301,302,303,307,308 -> {
                        val next=URI(requireNotNull(connection.getHeaderField("Location")))
                        uri=if (next.isAbsolute) next else uri.resolve(next)
                    }
                    200,206 -> {
                        val range=if (status==206) {
                            if (offset==0L) throw UpdateTransfer.RetryFull()
                            connection.getHeaderField("Content-Range") ?: throw UpdateTransfer.RetryFull()
                        } else null
                        if (connection.contentType.orEmpty().startsWith("text/html",true)) throw IOException("Unexpected page")
                        return connection.inputStream.use { read(it,connection.contentLengthLong,tagged,range) }
                    }
                    416 -> throw UpdateTransfer.RetryFull()
                    else -> throw IOException("HTTP $status")
                }
            } finally { connection.disconnect() }
        }
        throw IOException("Too many redirects")
    }

    @Suppress("DEPRECATION")
    private fun installedKey(): java.security.PublicKey {
        val flags=if (Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info=app.packageManager.getPackageInfo(app.packageName,flags)
        val cert=if (Build.VERSION.SDK_INT>=28) info.signingInfo?.apkContentsSigners else info.signatures
        val bytes=requireNotNull(cert?.singleOrNull()).toByteArray()
        return CertificateFactory.getInstance("X.509").generateCertificate(bytes.inputStream()).publicKey
    }

    private suspend fun readText(input: InputStream, length: Long, limit: Int): String {
        require(length<=limit)
        val bytes=ByteArray(limit+1)
        var offset=0
        while (offset<bytes.size) {
            currentCoroutineContext().ensureActive()
            val n=input.read(bytes,offset,bytes.size-offset)
            if (n<0) break
            offset+=n
        }
        require(offset<=limit && (length<0 || length==offset.toLong()))
        return String(bytes,0,offset,Charsets.UTF_8)
    }

    suspend fun latest(source: UpdateSource, repository: AtomRepository?): AppRelease {
        val abi=installedAbi()
        val atom=if (source.isAtomGit) requireNotNull(repository) else null
        val version=if (source==UpdateSource.ATOMGIT_API) {
            request(requireNotNull(atom).latest,null,source,metadata=true) { input,length,_,_ ->
                AtomRepository.version(readText(input,length,AtomRepository.MAX_METADATA))
            }
        } else null
        val manifest=when {
            atom==null -> AppRelease.MANIFEST
            version==null -> atom.directManifest
            else -> atom.manifest(version)
        }
        return request(manifest,null,source,metadata=true) { input,length,tagged,_ ->
            val text=readText(input,length,AppRelease.MAX_LIST)
            SignedIndex.verify(text,installedKey())
            val release=AppRelease.parse(text,abi)
            require(version==null || version==release.version)
            require(tagged==null || tagged==release.manifestUrl)
            release
        }
    }

    suspend fun download(release: AppRelease, wifi: Network?, source: UpdateSource, repository: AtomRepository?,
                         progress: (Long,Long)->Unit) {
        clean(release)
        if (!incomplete.isDirectory && !incomplete.mkdirs()) throw IOException()
        val part=partial(release)
        val offset=part.length().takeIf { it in 1 until AppRelease.MAX_APK } ?: 0L
        suspend fun receive(from: Long) {
            val url=when (source) {
                UpdateSource.ATOMGIT -> requireNotNull(repository).directApk(release)
                UpdateSource.ATOMGIT_API -> requireNotNull(repository).apk(release)
                else -> release.url
            }
            request(url,wifi,source,from) { input,length,_,range ->
                val free=StatFs(app.cacheDir.absolutePath).availableBytes+part.length()-32L*1024*1024
                UpdateTransfer.copy(part,input,if (range==null) 0 else from,length,range,free,progress)
            }
        }
        try {
            receive(offset)
        } catch (retry: UpdateTransfer.RetryFull) {
            part.delete()
            if (offset==0L) throw retry
            receive(0)
        }
        currentCoroutineContext().ensureActive()
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        // The installer never receives a URI pointing at the partial file.
        val saved=file(release)
        if (!part.renameTo(saved)) throw IOException()
        try { verify(saved,release) } catch (e: Exception) { saved.delete(); throw e }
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

}
