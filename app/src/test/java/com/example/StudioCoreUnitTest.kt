package com.example

import com.example.security.EncryptedKeyVault
import com.example.workspace.DiffType
import com.example.workspace.LocalWorkspaceManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioCoreUnitTest {

    @Test
    fun secretMaskingAndSanitization_neverExposesRawKeys() {
        val raw = "gsk_1234567890abcdefXYZ"
        val masked = EncryptedKeyVault.maskSecret(raw)
        assertFalse(masked.contains("1234567890"))
        assertTrue(masked.startsWith("gsk_"))
        assertTrue(masked.endsWith("XYZ"))
        assertEquals("••••••••", EncryptedKeyVault.maskSecret("short1"))

        val log = "Calling Groq with key $raw failed"
        val sanitized = EncryptedKeyVault.sanitizeForExportOrLogs(log, listOf(raw))
        assertFalse(sanitized.contains(raw))
        assertTrue(sanitized.contains("[REDACTED_SECRET]"))
    }

    @Test
    fun ssrfValidator_blocksPrivateLoopbackCgnatIpv6AndUserInfo() {
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://api.groq.com/openai/v1").isSuccess)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://openrouter.ai/api/v1/").isSuccess)

        // Scheme & credential checks
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("http://api.groq.com/openai/v1").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("file:///etc/passwd").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://user:pass@api.groq.com/v1").isFailure)

        // IPv4 private / loopback / metadata / CGNAT
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://127.0.0.1/v1").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://10.0.0.5/v1").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://172.16.4.1/v1").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://192.168.1.10/v1").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://100.64.0.1/v1").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://169.254.169.254/latest").isFailure)

        // Local hostnames & IPv6 ULA / loopback / link-local
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://localhost:8080").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://metadata.internal/v1").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://[::1]/v1").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://[fd12:3456:789a::1]/v1").isFailure)
        assertTrue(EncryptedKeyVault.validateExternalHttpsUrl("https://[fe80::1]/v1").isFailure)
    }

    @Test
    fun lineDiff_computesAddedRemovedAndContext() {
        val oldText = "line1\nline2\nline3"
        val newText = "line1\nline2_edited\nline3\nline4"
        val diff = LocalWorkspaceManager.computeLineDiff(oldText, newText)
        assertTrue(diff.any { it.type == DiffType.REMOVED && it.text == "line2" })
        assertTrue(diff.any { it.type == DiffType.ADDED && it.text == "line2_edited" })
        assertTrue(diff.any { it.type == DiffType.ADDED && it.text == "line4" })
        assertEquals(2, diff.count { it.type == DiffType.CONTEXT })
    }

    @Test
    fun languageInference_mapsExpectedExtensions() {
        assertEquals("html", LocalWorkspaceManager.inferLanguage("index.html"))
        assertEquals("kotlin", LocalWorkspaceManager.inferLanguage("app/src/MainActivity.kt"))
        assertEquals("json", LocalWorkspaceManager.inferLanguage("capacitor.config.json"))
        assertEquals("css", LocalWorkspaceManager.inferLanguage("styles.css"))
        assertEquals("javascript", LocalWorkspaceManager.inferLanguage("app.js"))
    }
}
