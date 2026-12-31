package org.yine.browser.data

import org.json.JSONObject
import java.net.URI

/** Only the built-in project supplies releases. Never use download links from metadata. */
internal object AtomRepository {
    const val path = "Ivseznayfews/Yine"
    const val homepage = "https://atomgit.com/$path"
    private const val direct = "$homepage/releases/download"
    private const val root = "https://api.atomgit.com/api/v5/repos/$path/releases"
    const val directManifest = "$direct/latest/SHA256SUMS"
    const val latest = "$root/latest?type=latest"
    const val MAX_METADATA = 256 * 1024
    private val assetPath = Regex("""/11723857/releases/[A-Za-z0-9_-][A-Za-z0-9_.-]*/([^/]+)""")

    fun directApk(release: AppRelease) = "$direct/v${release.version}/${release.filename}"

    fun manifest(version: String): String {
        require(AppRelease.validVersion(version))
        return "$root/v$version/attach_files/SHA256SUMS/download"
    }

    fun apk(release: AppRelease) = "$root/v${release.version}/attach_files/${release.filename}/download"

    fun version(text: String): String {
        val info=try { JSONObject(text) } catch (e: org.json.JSONException) { throw IllegalArgumentException(e) }
        require(!info.optBoolean("draft") && !info.optBoolean("prerelease"))
        val tag=info.optString("tag_name")
        require(tag.startsWith("v") && AppRelease.validVersion(tag.drop(1)))
        return tag.drop(1)
    }

    private fun attachment(request: String): String {
        if (request==directManifest) return "SHA256SUMS"
        val api=request.startsWith("$root/v")
        val prefix=if (api) "$root/v" else "$direct/v"
        require(request.startsWith(prefix))
        val version=request.removePrefix(prefix).substringBefore('/')
        require(AppRelease.validVersion(version))
        if (api && request==manifest(version)) return "SHA256SUMS"
        val file=AppRelease.architectures.map { "Yine-$version-$it.apk" }.firstOrNull {
            request==if (api) "$root/v$version/attach_files/$it/download" else "$direct/v$version/$it"
        }
        return requireNotNull(file)
    }

    fun validateHop(request: String, uri: URI) {
        if (request==latest) {
            require(uri.toASCIIString()==latest)
            return
        }
        val file=attachment(request)
        if (uri.toASCIIString()==request) return
        require(uri.scheme=="https" && uri.host=="file-cdn.gitcode.com" &&
            uri.port in listOf(-1,443) && uri.rawUserInfo==null && uri.fragment==null)
        require(assetPath.matchEntire(uri.rawPath)?.groupValues?.get(1)==file)
    }
}
