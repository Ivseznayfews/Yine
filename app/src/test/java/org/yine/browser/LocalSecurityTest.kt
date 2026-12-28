package org.yine.browser

import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.yine.browser.security.*
import org.yine.browser.engine.LocalRules

class LocalSecurityTest {
    @Test fun requiresSameOriginHttpsPostForFilling() {
        val page = "https://example.org:443/auth/login"
        assertTrue(allowsSubmission(page, "POST", "/session"))
        assertTrue(allowsSubmission(page, "post", "https://EXAMPLE.org/user"))
        assertTrue(allowsSubmission(page, "post", null))
        assertFalse(allowsSubmission(page, "get", ""))
        assertFalse(allowsSubmission(page, null, ""))
        assertFalse(allowsSubmission("http://example.org", "post", "/"))
        for (action in listOf("http://example.org", "//example.org:444", "https://sub.example.org",
            "//other.test/path", "///other.test", "/\\other.test", "javascript:void(0)", "data:text/plain,x")) {
            assertFalse(action, allowsSubmission(page, "post", action))
        }
    }

    @Test fun neverFillsCreationAndVerificationFields() {
        assertTrue(allowedHint(null))
        assertTrue(allowedHint("current-password"))
        assertFalse(allowedHint("section-1 NEW-password"))
        assertFalse(allowedHint("one-time-code"))
    }

    @Test fun restrictsLoginOrigins() {
        assertEquals("https://example.org", secureOrigin("https://EXAMPLE.ORG:443/login?a=b"))
        assertEquals("https://example.org:8443", secureOrigin("https://example.org:8443"))
        assertNotEquals(secureOrigin("https://example.org/"), secureOrigin("https://sub.example.org/"))
        assertNull(secureOrigin("http://example.org"))
        assertNull(secureOrigin("https://example.org@evil.example"))
        assertNull(secureOrigin("data:text/plain,example.org"))
    }

    @Test fun rejectsInvalidVaultStructure() {
        assertTrue(runCatching { VaultFormat.decode(byteArrayOf(0,0,0,-1)) }.isFailure)
        assertTrue(runCatching { VaultFormat.decode(byteArrayOf(0,0,0,0,0)) }.isFailure)
        assertTrue(runCatching { VaultFormat.encode(listOf(Login("http://example.org", "a", charArrayOf('x')))) }.isFailure)
    }

    @Test fun credentialsRoundTripAndClear() {
        val item = Login("https://example.org", "本地测试", "示例#2026".toCharArray())
        val encoded = VaultFormat.encode(listOf(item))
        val decoded = VaultFormat.decode(encoded).single()
        assertEquals(item.origin, decoded.origin)
        assertEquals(item.username, decoded.username)
        assertArrayEquals(item.password, decoded.password)
        item.clear()
        assertTrue(item.password.all { it.code == 0 })
    }

    @Test fun generatedPasswordsIncludeAllGroups() {
        repeat(12) {
            val password = generatePassword()
            assertEquals(24, password.size)
            assertTrue(password.any { it.isLetter() && it.isUpperCase() })
            assertTrue(password.any { it.isLetter() && it.isLowerCase() })
            assertTrue(password.any { it.isDigit() })
            assertTrue(password.any { !it.isLetterOrDigit() })
        }
    }

    @Test fun localFilterMatchesResourcesAndHonorsLabelBoundaries() {
        val rules = LocalRules(File("src/main/assets/blocker/rules.js").readText())
        assertTrue(rules.count > 100000)
        assertTrue(rules.blocks("https://example.org/ads/promo.js", "example.org"))
        assertTrue(rules.blocks("https://pagead2.googlesyndication.com/pagead/banner", "example.org"))
        assertFalse(rules.blocks("https://example.org/static/content.js", "example.org"))
        assertFalse(rules.blocks("https://googlesyndication.com.example.org/content.js", "example.org"))
        assertTrue(rules.style("example.org").contains(".ad-banner"))
    }
}
