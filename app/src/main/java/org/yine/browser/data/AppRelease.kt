package org.yine.browser.data

import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/** The same small sha256sum file is used for manual and automatic checks. */
internal data class AppRelease(val version: String, val abi: String, val sha256: String) {
    init {
        require(parts(version)!=null && abi in architectures && digest.matches(sha256))
    }

    val filename get() = "Yine-$version-$abi.apk"
    val url get() = "$ROOT/download/v$version/$filename"
    val manifestUrl get() = "$ROOT/download/v$version/SHA256SUMS"

    fun checkFreshness(installed: String, known: AppRelease?) {
        require(version==installed || newerThan(installed))
        require(known?.newerThan(version)!=true)
        require(known?.version!=version || known==this)
    }

    fun newerThan(current: String): Boolean {
        val installed = parts(current) ?: return false
        val update = requireNotNull(parts(version))
        for (i in update.indices) if (update[i]!=installed[i]) return update[i]>installed[i]
        return false
    }

    companion object {
        const val ROOT = "https://github.com/Ivseznayfews/Yine/releases"
        const val MANIFEST = "$ROOT/latest/download/SHA256SUMS"
        const val MAX_APK = 384L * 1024 * 1024
        const val MAX_LIST = 16 * 1024
        val architectures = setOf("arm64-v8a","armeabi-v7a","x86_64")
        private val digest = Regex("[a-f0-9]{64}")
        private val item = Regex("""([a-fA-F0-9]{64}) [ *]Yine-([0-9.]+)-(arm64-v8a|armeabi-v7a|x86_64)\.apk""")
        private val number = Regex("0|[1-9][0-9]{0,6}")
        private fun parts(version: String) = version.split('.').takeIf { it.size==3 && it.all(number::matches) }?.map { it.toInt() }
        fun validVersion(version: String) = parts(version)!=null

        fun parse(text: String, abi: String): AppRelease {
            require(text.length in 1..MAX_LIST && abi in architectures)
            val releases = text.lineSequence().filter { it.isNotBlank() && it.endsWith(".apk",true) }.map {
                val fields = requireNotNull(item.matchEntire(it)).groupValues
                AppRelease(fields[2],fields[3],fields[1].lowercase(Locale.ROOT))
            }.toList()
            val selected = requireNotNull(releases.singleOrNull { it.abi==abi })
            require(releases.all { it.version==selected.version } && releases.distinctBy { it.abi }.size==releases.size)
            return selected
        }

        fun allowedDownload(uri: URI): Boolean {
            if (uri.scheme!="https" || uri.port !in listOf(-1,443) || uri.rawUserInfo!=null || uri.fragment!=null) return false
            return when (uri.host) {
                "github.com" -> uri.rawQuery==null && (uri.toString()==MANIFEST ||
                    uri.rawPath.matches(Regex("""/Ivseznayfews/Yine/releases/download/v[0-9.]+/(SHA256SUMS|Yine-[0-9.]+-(arm64-v8a|armeabi-v7a|x86_64)\.apk)""")))
                "release-assets.githubusercontent.com","objects.githubusercontent.com" ->
                    uri.rawPath.startsWith("/github-production-release-asset/")
                else -> false
            }
        }

        fun sha256(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(Locale.ROOT,it.toInt() and 255) }
    }
}
