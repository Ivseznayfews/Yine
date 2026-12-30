package org.yine.browser

import java.net.URI
import org.junit.Assert.*
import org.junit.Test
import org.yine.browser.data.AppRelease

class AppReleaseTest {
    private val sha="1234567890abcdef".repeat(4)
    private fun row(v:String,abi:String="arm64-v8a")="$sha  Yine-$v-$abi.apk"

    @Test fun picksExactArchitectureAndUsesNumericVersions() {
        val list=listOf(row("0.10.1","x86_64"),row("0.10.1"),row("0.10.1","armeabi-v7a"),
            "$sha  Yine-0.10.1-source.zip").joinToString("\r\n")
        val release=AppRelease.parse(list,"arm64-v8a")
        assertEquals("Yine-0.10.1-arm64-v8a.apk",release.filename)
        assertEquals(sha,release.sha256)
        assertTrue(release.newerThan("0.9.20"))
        assertFalse(release.newerThan("0.10.1"))
        assertFalse(release.newerThan("1.0.0"))
        assertFalse(release.newerThan("0.10.2"))
        assertFalse(release.newerThan("nightly"))
        assertEquals("x86_64",AppRelease.parse(list,"x86_64").abi)
        assertTrue(AppRelease.allowedDownload(URI(release.url)))
        assertTrue(AppRelease.allowedDownload(URI(release.manifestUrl)))
    }
    @Test fun rejectsCompetingEntriesAndCorruptFiles() {
        val good=row("1.1.0")
        for (list in listOf("",good.drop(1),row("01.00.00"),row("1.0.1-beta"),row("1.0.0","x86_64"),
            "$good\n$good","$good\n"+row("1.1.2","x86_64"),"$good\n"+"x".repeat(AppRelease.MAX_LIST),
            good.replace("Yine-","../Yine-"),good.replace("Yine-","Other-"),good.replace(sha,"0"))) {
            assertTrue(runCatching { AppRelease.parse(list,"arm64-v8a") }.isFailure)
        }
    }
    @Test fun allowsOnlyProjectAndReleaseAssetHops() {
        val url=AppRelease.MANIFEST
        assertTrue(AppRelease.allowedDownload(URI(url)))
        assertTrue(AppRelease.allowedDownload(URI("https://release-assets.githubusercontent.com/github-production-release-asset/14/id?token=1")))
        for (bad in listOf(url.replace("https:","http:"),url.replace("github.com","github.com.example.org"),
            url.replace("github.com","github.com:444"),url.replace("Ivseznayfews","different"),url+"?source=other",
            url.replace("github.com","untrusted@github.com"),"https://release-assets.githubusercontent.com/other/anything",
            "javascript:alert(1)","file:///local.apk","https://127.0.0.1/example.apk")) {
            assertFalse(bad,AppRelease.allowedDownload(URI(bad)))
        }
    }
    @Test fun byteDigestsUseCanonicalSha256Hex() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            AppRelease.sha256("abc".toByteArray()))
    }
}
