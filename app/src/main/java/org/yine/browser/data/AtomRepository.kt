package org.yine.browser.data

import org.json.JSONObject
import java.net.URI

/** Release locations are built locally. Never follow links supplied by descriptions or JSON. */
internal class AtomRepository private constructor(val path: String) {
    val homepage get() = "https://atomgit.com/$path"
    // The public release links work independently of the anonymous REST API quota.
    val directManifest get() = "$homepage/releases/download/latest/SHA256SUMS"
    fun directApk(release: AppRelease) = "$homepage/releases/download/v${release.version}/${release.filename}"

    private val root get() = "https://api.atomgit.com/api/v5/repos/$path/releases"
    val latest get() = "$root/latest?type=latest"

    fun manifest(version: String): String {
        require(AppRelease.validVersion(version))
        return "$root/v$version/attach_files/SHA256SUMS/download"
    }

    fun apk(release: AppRelease) = "$root/v${release.version}/attach_files/${release.filename}/download"

    companion object {
        val official = AtomRepository("Ivseznayfews/Yine")
        const val MAX_METADATA = 256 * 1024
        private val component = Regex("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,99}")
        private val assetPath = Regex("""/[0-9]+/releases/[A-Za-z0-9_-][A-Za-z0-9_.-]*/([^/]+)""")
        private val directPath = Regex("""/([^/]+/[^/]+)/releases/download/([^/]+)/([^/]+)""")

        fun parse(input: String?): AtomRepository? {
            val text=input?.trim()?.takeIf { it.length in 3..250 } ?: return null
            val parts=text.removePrefix("https://atomgit.com/").removeSuffix("/")
                .removeSuffix("/releases").removeSuffix(".git").split('/')
            if (parts.size!=2 || parts.any { !component.matches(it) || ".." in it || it.endsWith('.') }) return null
            return AtomRepository(parts.joinToString("/"))
        }

        fun version(text: String): String {
            val info=try { JSONObject(text) } catch (e: org.json.JSONException) { throw IllegalArgumentException(e) }
            require(!info.optBoolean("draft") && !info.optBoolean("prerelease"))
            val tag=info.optString("tag_name")
            require(tag.startsWith("v") && AppRelease.validVersion(tag.drop(1)))
            return tag.drop(1)
        }

        fun validateHop(request: String, uri: URI) {
            // request is built locally by the property/functions above. Only attachment requests may redirect.
            val api=request.startsWith("https://api.atomgit.com/api/v5/repos/")
            if (!api) {
                val start=URI(request)
                require(start.scheme=="https" && start.rawAuthority=="atomgit.com" &&
                    start.rawQuery==null && start.fragment==null)
                val (repo,tag,file)=requireNotNull(directPath.matchEntire(start.rawPath)).destructured
                require(parse(repo)?.path==repo)
                if (tag=="latest") require(file=="SHA256SUMS")
                else {
                    val version=tag.removePrefix("v")
                    require(tag.startsWith("v") && AppRelease.validVersion(version) &&
                        AppRelease.architectures.any { file=="Yine-$version-$it.apk" })
                }
            }
            if (uri.toASCIIString()==request) return
            require((!api || request.endsWith("/download")) && uri.scheme=="https" && uri.host=="file-cdn.gitcode.com" &&
                uri.port in listOf(-1,443) && uri.rawUserInfo==null && uri.fragment==null)
            val filename=assetPath.matchEntire(uri.rawPath)?.groupValues?.get(1)
            require(filename==request.removeSuffix("/download").substringAfterLast('/'))
        }
    }
}
