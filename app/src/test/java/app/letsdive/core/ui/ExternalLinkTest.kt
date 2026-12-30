package app.letsdive.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 13.2: every provider URL tappable, opens Chrome. Only safe
 * https URLs become links; everything else stays plain text.
 */
class ExternalLinkTest {

    @Test
    fun `catalogue console docs pricing urls are openable`() {
        listOf(
            "https://aistudio.google.com/api-keys",
            "https://console.groq.com/keys",
            "https://openrouter.ai/keys",
            "https://ai.google.dev/gemini-api/docs/pricing",
            "https://dash.cloudflare.com/",
            "https://api.example.com/v1",
        ).forEach {
            assertEquals(it, ExternalLinkRules.safeHttpsUrl(it))
            assertTrue(ExternalLinkRules.isOpenable(it))
        }
    }

    @Test
    fun `trims whitespace and lowercases scheme only`() {
        assertEquals(
            "https://Console.Groq.com/Keys",
            ExternalLinkRules.safeHttpsUrl("  HTTPS://Console.Groq.com/Keys "),
        )
    }

    @Test
    fun `rejects non-https and dangerous schemes`() {
        listOf(
            "http://console.groq.com/keys",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "intent://scan/#Intent;scheme=zxing;end",
            "ftp://example.com/x",
            "console.groq.com/keys",
            "",
            "   ",
        ).forEach { assertNull(it, ExternalLinkRules.safeHttpsUrl(it)) }
        assertNull(ExternalLinkRules.safeHttpsUrl(null))
    }

    @Test
    fun `rejects credentials placeholders and malformed hosts`() {
        listOf(
            "https://user:pass@console.groq.com/keys",
            "https://api.cloudflare.com/client/v4/accounts/{account_id}/ai",
            "https://{WorkspaceId}.<region>.maas.aliyuncs.com/v1",
            "https://localhost:8080/v1",
            "https://exa mple.com/",
            "https://.example.com/",
            "https://example..com/",
            "https://-bad.example.com/",
            "https://example.c/",
            "https://under_score.example.com/",
        ).forEach { assertNull(it, ExternalLinkRules.safeHttpsUrl(it)) }
    }

    @Test
    fun `intent spec prefers chrome then default browser`() {
        val chrome = ExternalLinkRules.intentSpec(
            "https://console.groq.com/keys", chromeAvailable = true,
        )!!
        assertEquals("android.intent.action.VIEW", chrome.action)
        assertEquals("https://console.groq.com/keys", chrome.url)
        assertEquals("com.android.chrome", chrome.targetPackage)
        assertTrue(chrome.newTask)
        assertTrue(
            chrome.categories.contains(
                "android.intent.category.BROWSABLE",
            ),
        )

        val fallback = ExternalLinkRules.intentSpec(
            "https://console.groq.com/keys", chromeAvailable = false,
        )!!
        assertNull(fallback.targetPackage)
        assertEquals(chrome.url, fallback.url)
    }

    @Test
    fun `intent spec null for unopenable urls`() {
        assertNull(
            ExternalLinkRules.intentSpec(
                "http://example.com", chromeAvailable = true,
            ),
        )
        assertFalse(ExternalLinkRules.isOpenable("not a url"))
    }
}
