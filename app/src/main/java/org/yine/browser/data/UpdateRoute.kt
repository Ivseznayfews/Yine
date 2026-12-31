package org.yine.browser.data

import java.net.URI
import java.security.PublicKey
import java.security.Signature
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class UpdateSource(val label: String, private val prefix: String) {
    GITHUB("GitHub",""),
    ACCELERATOR("gh-proxy.com","https://gh-proxy.com/"),
    MIRROR("ghproxy.net","https://ghproxy.net/"),
    ATOMGIT("AtomGit",""),
    ATOMGIT_API("AtomGit 备用","");

    val isAtomGit get() = this==ATOMGIT || this==ATOMGIT_API

    fun address(url: String): URI {
        if (isAtomGit) return URI(url).also { AtomRepository.validateHop(url,it) }
        require(url==AppRelease.MANIFEST || url.startsWith(AppRelease.ROOT+"/download/"))
        return URI(prefix+url)
    }

    /** Never let a relay change hosts, repositories, file names or the selected version. */
    fun upstream(uri: URI, requested: String): URI {
        if (isAtomGit) {
            AtomRepository.validateHop(requested,uri)
            return uri
        }
        val full=uri.toASCIIString()
        require(full.startsWith(prefix))
        val target=URI(full.removePrefix(prefix))
        require(AppRelease.allowedDownload(target))
        if (target.host=="github.com") {
            require(target.toString()==requested ||
                requested==AppRelease.MANIFEST && target.rawPath.endsWith("/SHA256SUMS"))
        } else {
            require(target.rawPath.startsWith("/github-production-release-asset/1514914228/"))
        }
        return target
    }
}

internal enum class UpdateRoute(val title: String, val sources: List<UpdateSource>) {
    AUTO("自动",listOf(UpdateSource.ATOMGIT,UpdateSource.ATOMGIT_API,UpdateSource.GITHUB)),
    ACCELERATED("镜像优先",listOf(UpdateSource.ACCELERATOR,UpdateSource.MIRROR,UpdateSource.GITHUB)),
    DIRECT("仅 GitHub",listOf(UpdateSource.GITHUB)),
    ATOMGIT("仅 AtomGit",listOf(UpdateSource.ATOMGIT,UpdateSource.ATOMGIT_API));

    fun repository(custom: AtomRepository?): AtomRepository? = when (this) {
        AUTO -> AtomRepository.official
        ATOMGIT -> custom ?: AtomRepository.official
        else -> null
    }

    suspend fun <T> attempt(preferred: UpdateSource?=null, action: suspend (UpdateSource)->T): T {
        val order=if (preferred!=null && preferred in sources && (this==AUTO || preferred!=UpdateSource.GITHUB))
            listOf(preferred)+sources.filterNot { it==preferred } else sources
        var failure: Exception?=null
        for (source in order) {
            currentCoroutineContext().ensureActive()
            try { return action(source) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (e !is java.io.IOException && e !is IllegalArgumentException &&
                    e !is java.net.URISyntaxException && e !is java.security.GeneralSecurityException) throw e
                failure=e
            }
        }
        throw requireNotNull(failure)
    }
}

/** Sign only the canonical APK rows. Optional source archives are not installed by the app. */
internal object SignedIndex {
    const val HEADER="# Yine-RSA-v1 "
    fun verify(text: String, key: PublicKey) {
        val lines=text.lineSequence().toList()
        val encoded=lines.singleOrNull { it.startsWith(HEADER) }?.removePrefix(HEADER)
        require(!encoded.isNullOrEmpty() && encoded.length<=2048)
        val rows=lines.filter { it.endsWith(".apk",true) }.sorted()
        require(rows.size==AppRelease.architectures.size)
        val message="Yine Android updates v1\n"+rows.joinToString("\n",postfix="\n")
        val verifier=Signature.getInstance("SHA256withRSA")
        verifier.initVerify(key)
        verifier.update(message.toByteArray(Charsets.UTF_8))
        require(verifier.verify(Base64.getDecoder().decode(encoded)))
    }
}
