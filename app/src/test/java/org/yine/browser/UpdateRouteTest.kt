package org.yine.browser

import java.io.IOException
import java.net.URI
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.yine.browser.data.*

class UpdateRouteTest {
    private val release=AppRelease("0.6.2","arm64-v8a","ac".repeat(32))

    @Test fun signedIndexAuthenticatesApkRowsAndIgnoresTheSourceArchive() {
        val keys=KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val rows=AppRelease.architectures.map { release.sha256+"  "+release.copy(abi=it).filename }
        val signature=Signature.getInstance("SHA256withRSA").run {
            initSign(keys.private)
            update(("Yine Android updates v1\n"+rows.sorted().joinToString("\n",postfix="\n")).toByteArray())
            SignedIndex.HEADER+Base64.getEncoder().encodeToString(sign())
        }
        val text=(rows.reversed()+signature+(release.sha256+"  Yine-0.6.2-source.zip")).joinToString("\r\n")
        SignedIndex.verify(text,keys.public)
        assertEquals(release,AppRelease.parse(text,release.abi))
        for (bad in listOf(text.replaceFirst("ac","bc"),text.replace("0.6.2","0.6.3"),text+"\n"+signature,
            text.replace(signature,""), text+"\n"+rows.first(),text.substringAfter("\n"))) {
            assertTrue(runCatching { SignedIndex.verify(bad,keys.public) }.isFailure)
        }
    }

    @Test fun staleOrChangedReleasesCannotReplaceAKnownUpdate() {
        release.checkFreshness("0.6.2",null)
        release.checkFreshness("0.6.1",release)
        release.copy(version="0.6.3").checkFreshness("0.6.1",release)
        assertThrows(IllegalArgumentException::class.java) { release.checkFreshness("0.6.3",null) }
        assertThrows(IllegalArgumentException::class.java) { release.copy(version="0.6.1").checkFreshness("0.6.1",release) }
        assertThrows(IllegalArgumentException::class.java) { release.copy(sha256="df".repeat(32)).checkFreshness("0.6.1",release) }
    }

    @Test fun mirrorsKeepBothTheOuterHostAndTheOriginalResourcePinned() {
        val relay=UpdateSource.MIRROR
        val url=AppRelease.MANIFEST
        val start=relay.address(url)
        val end=start.resolve("/"+release.manifestUrl)
        assertEquals(URI(release.manifestUrl),relay.upstream(end,url))
        val asset="https://release-assets.githubusercontent.com/github-production-release-asset/1514914228/file?x=123"
        assertEquals(URI(asset),UpdateSource.GITHUB.upstream(URI(asset),release.url))
        assertEquals(URI(release.url),relay.upstream(relay.address(release.url),release.url))
        for (bad in listOf(release.url, "https://ghproxy.net.example.com/"+release.url,
            "http://ghproxy.net/"+release.url, "https://ghproxy.net/"+release.url.replace("Yine/","Other/"),
            "https://ghproxy.net/"+release.url.replace("0.6.2","0.6.1"),"https://ghproxy.net/"+release.url+"?x",
            "https://ghproxy.net/"+asset.replace("1514914228","128"))) {
            assertThrows(IllegalArgumentException::class.java) { relay.upstream(URI(bad),release.url) }
        }
    }

    @Test fun fallbackHonorsUserChoiceAndStopsOnCancellationOrFullDisk() {
        runBlocking {
            val calls=mutableListOf<UpdateSource>()
            val selected=UpdateRoute.AUTO.attempt { source ->
                calls+=source
                if (source.isAtomGit) throw IOException()
                source
            }
            assertEquals(UpdateSource.GITHUB,selected)
            assertEquals(listOf(UpdateSource.ATOMGIT,UpdateSource.ATOMGIT_API,UpdateSource.GITHUB),calls)
            assertEquals(UpdateSource.ATOMGIT,UpdateRoute.AUTO.attempt { it })
            assertEquals(UpdateSource.ACCELERATOR,UpdateRoute.ACCELERATED.attempt { it })
            assertEquals(UpdateSource.GITHUB,UpdateRoute.DIRECT.attempt { it })
            for (route in UpdateRoute.entries) {
                if (route==UpdateRoute.DIRECT || route==UpdateRoute.ACCELERATED) assertFalse(route.sources.any { it.isAtomGit })
                for (error in listOf(CancellationException(),UpdateTransfer.NoSpace())) {
                    calls.clear()
                    val failure=runCatching { route.attempt<Unit> { calls+=it; throw error } }.exceptionOrNull()
                    assertSame(error,failure)
                    assertEquals(1,calls.size)
                }
            }
            calls.clear()
            runCatching { UpdateRoute.ATOMGIT.attempt<Unit> { calls+=it; throw IOException() } }
            assertEquals(listOf(UpdateSource.ATOMGIT,UpdateSource.ATOMGIT_API),calls)
        }
    }

    @Test fun automaticChecksUseTheOfficialDomesticProjectWithoutThirdPartyMirrors() {
        val official=AtomRepository
        assertEquals("Ivseznayfews/Yine",official.path)
        assertEquals(listOf("自动","AtomGit","GitHub","镜像优先"),UpdateRoute.entries.map { it.title })
        assertEquals(listOf(UpdateSource.GITHUB),UpdateRoute.DIRECT.sources)
        val url=official.manifest("0.6.1")
        AtomRepository.validateHop(url,URI("https://file-cdn.gitcode.com/11723857/releases/untagger_9c96c92109f94ed6a621abb0d130028c/SHA256SUMS"))
        runBlocking {
            assertEquals(UpdateSource.ATOMGIT,UpdateRoute.AUTO.attempt { it })
            assertEquals(UpdateSource.ATOMGIT,UpdateRoute.ATOMGIT.attempt { it })
            assertEquals(UpdateSource.GITHUB,UpdateRoute.AUTO.attempt {
                if (it.isAtomGit) throw IllegalArgumentException()
                it
            })
        }
    }

    @Test fun publicReleaseLinksCanUpdateWithoutAnyApiOrGitHubCalls() {
        val repo=AtomRepository
        val base="https://atomgit.com/Ivseznayfews/Yine/releases/download/"
        assertEquals(base+"latest/SHA256SUMS",repo.directManifest)
        val cdn="https://file-cdn.gitcode.com/11723857/releases/untagger_12/"
        AtomRepository.validateHop(repo.directManifest,URI(cdn+"SHA256SUMS"))
        for (abi in AppRelease.architectures) {
            val apk=release.copy(abi=abi)
            val url=repo.directApk(apk)
            assertEquals(base+"v0.6.2/"+apk.filename,url)
            assertEquals(URI(url),UpdateSource.ATOMGIT.address(url))
            AtomRepository.validateHop(url,URI(cdn+apk.filename+"?signature=example"))
            for (bad in listOf(url.replace("atomgit.com","atomgit.com.example"),url.replace("https:","http:"),
                url.replace("v0.6.2","v0.6.1"),url.replace("v0.6.2","latest"),url+"?foo",url+"#f",
                url.replace("Yine/","../"),url.replace("atomgit.com","user@atomgit.com"))) {
                assertThrows(IllegalArgumentException::class.java) { UpdateSource.ATOMGIT.address(bad) }
            }
            for (bad in listOf(cdn+"SHA256SUMS",cdn+apk.filename+".html",url.replace("Yine/","Other/"),
                cdn.replace("file-cdn","another")+apk.filename,cdn.replace("https","http")+apk.filename)) {
                assertThrows(IllegalArgumentException::class.java) { AtomRepository.validateHop(url,URI(bad)) }
            }
        }
    }

    @Test fun bothDomesticModesUseThePublicLinkBeforeTheApi() {
        runBlocking {
            for (route in listOf(UpdateRoute.AUTO,UpdateRoute.ATOMGIT)) {
                val calls=mutableListOf<UpdateSource>()
                assertEquals(UpdateSource.ATOMGIT,route.attempt { calls+=it; it })
                assertEquals(listOf(UpdateSource.ATOMGIT),calls)
                calls.clear()
                assertEquals(UpdateSource.ATOMGIT_API,route.attempt {
                    calls+=it
                    if (it==UpdateSource.ATOMGIT) throw IOException("public link unavailable")
                    it
                })
                assertEquals(listOf(UpdateSource.ATOMGIT,UpdateSource.ATOMGIT_API),calls)
            }
        }
    }

    @Test fun atomGitOnlyAcceptsTheBuiltInRepositoryAndItsOwnCdnFiles() {
        val root="https://api.atomgit.com/api/v5/repos/Ivseznayfews/Yine/releases"
        assertEquals(root+"/latest?type=latest",AtomRepository.latest)
        assertEquals(root+"/v0.6.2/attach_files/SHA256SUMS/download",AtomRepository.manifest("0.6.2"))
        val url=AtomRepository.apk(release)
        assertEquals(root+"/v0.6.2/attach_files/"+release.filename+"/download",url)
        val cdn="https://file-cdn.gitcode.com/11723857/releases/untagger_ab123/"+release.filename+"?token=abc"
        AtomRepository.validateHop(url,URI(cdn))
        assertEquals(URI(url),UpdateSource.ATOMGIT_API.address(url))
        for (original in listOf(url,AtomRepository.latest,AtomRepository.manifest(release.version),
            AtomRepository.directManifest,AtomRepository.directApk(release))) {
            assertEquals(URI(original),UpdateSource.ATOMGIT.address(original))
            for (bad in listOf(original.replace("Ivseznayfews","other"),original+"#other",original+"?x",
                original.replace("https://","http://"),original.replace("Yine/","Other/"))) {
                assertThrows(IllegalArgumentException::class.java) { UpdateSource.ATOMGIT.address(bad) }
            }
        }
        for (bad in listOf(cdn.replace("https","http"),cdn.replace("gitcode.com","example.org"),
            cdn.replace("11723857","12345"),cdn.replace("file-cdn","user@file-cdn"),
            cdn.replace(release.filename,"other.apk"),release.url,AtomRepository.latest)) {
            assertThrows(IllegalArgumentException::class.java) { AtomRepository.validateHop(url,URI(bad)) }
        }
        assertThrows(IllegalArgumentException::class.java) { AtomRepository.validateHop(AtomRepository.latest,URI(cdn)) }
    }

    @Test fun aGitHubFallbackDoesNotChangeTheNextDownloadOrResumePriority() {
        runBlocking {
            val calls=mutableListOf<UpdateSource>()
            val fallback=UpdateRoute.AUTO.attempt {
                if (it.isAtomGit) throw IOException("temporarily offline")
                it
            }
            assertEquals(UpdateSource.GITHUB,fallback)
            repeat(2) { UpdateRoute.AUTO.attempt { calls+=it } }
            assertEquals(listOf(UpdateSource.ATOMGIT,UpdateSource.ATOMGIT),calls)
        }
    }

    @Test fun atomGitMetadataOnlySelectsAnExactStableVersion() {
        val version=AtomRepository.version("""{"tag_name":"v0.6.2","assets":[{"browser_download_url":"https://example.org"}]}""")
        assertEquals("0.6.2",version)
        for (bad in listOf("{}", "bad", """{"tag_name":"0.6.2"}""","""{"tag_name":"v01.0.0"}""",
            """{"tag_name":"v0.6.2/../file"}""", """{"tag_name":"v0.6.2","draft":true}""",
            """{"tag_name":"v0.6.2","prerelease":true}""")) {
            assertThrows(IllegalArgumentException::class.java) { AtomRepository.version(bad) }
        }
    }
}
