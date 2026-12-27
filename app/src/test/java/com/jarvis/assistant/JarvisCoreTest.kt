package com.jarvis.assistant

import com.jarvis.assistant.data.ApiKeyStore
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.data.SystemClockProvider
import com.jarvis.assistant.live.PromptBuilder
import com.jarvis.assistant.tools.BlockedApps
import com.jarvis.assistant.tools.ToolAuditLog
import com.jarvis.assistant.ui.orb.FibonacciSphere
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone
import kotlin.math.sqrt

class JarvisCoreTest {

    @Test
    fun fibonacciSphere_generates700UnitPoints() {
        val points = FibonacciSphere.generate()
        assertEquals(700, points.size)
        for (p in points) {
            val len = sqrt(p.x * p.x + p.y * p.y + p.z * p.z)
            assertEquals(1.0f, len, 0.01f)
        }
        val projected = FibonacciSphere.project(points.first(), 0.5f, 0.3f, 1f, 200f, 200f, 100f)
        assertTrue(projected.perspective > 0f)
    }

    @Test
    fun systemClockProvider_usesProvidedTimezoneWithoutHardcodingIndia() {
        val india = SystemClockProvider.formatCurrentDateTime(1_700_000_000_000L, TimeZone.getTimeZone("Asia/Kolkata"))
        val utc = SystemClockProvider.formatCurrentDateTime(1_700_000_000_000L, TimeZone.getTimeZone("UTC"))
        assertTrue(india.contains("Asia/Kolkata"))
        assertFalse(utc.contains("Asia/Kolkata"))
        assertTrue(utc.contains("UTC"))
    }

    @Test
    fun promptBuilder_includesIdentityClockEmpathyAndHonestyRules() {
        val prompt = PromptBuilder.build(1_700_000_000_000L, TimeZone.getTimeZone("Asia/Kolkata"))
        assertTrue(prompt.contains("Asad"))
        assertTrue(prompt.contains("Boss"))
        assertTrue(prompt.contains("Asia/Kolkata"))
        assertTrue(prompt.contains("Hinglish"))
        assertTrue(prompt.contains("emotional cues"))
        assertTrue(prompt.contains("clearly remaining an AI assistant"))
        assertFalse(prompt.contains("{{DATE_TIME}}"))
        assertFalse(prompt.contains("{{USER_NAME}}"))
    }

    @Test
    fun blockedApps_enforcesBankingSensitiveAndConfirmationChecks() {
        assertTrue(BlockedApps.isBlockedApp("com.phonepe.app"))
        assertTrue(BlockedApps.isBlockedApp("com.example.mybank"))
        assertFalse(BlockedApps.isBlockedApp("com.android.settings"))

        assertTrue(BlockedApps.isSensitiveField("Enter OTP", false))
        assertTrue(BlockedApps.isSensitiveField("Account", true))
        assertFalse(BlockedApps.isSensitiveField("Search", false))

        assertTrue(BlockedApps.requiresConfirmation("Send message"))
        assertTrue(BlockedApps.requiresConfirmation("Delete photo"))
        assertFalse(BlockedApps.requiresConfirmation("Open settings"))

        assertTrue(BlockedApps.containsCardNumber("4532 0151 1283 0366")) // valid Luhn test number
        assertFalse(BlockedApps.containsCardNumber("4532 0151 1283 0367")) // invalid Luhn checksum
        assertFalse(BlockedApps.containsCardNumber("Order #123456"))
    }

    @Test
    fun apiKeyMask_andVoiceEnum_behaveAccurately() {
        assertEquals("not set", ApiKeyStore.maskKey(null))
        assertEquals("not set", ApiKeyStore.maskKey("   "))
        assertEquals("........", ApiKeyStore.maskKey("1234"))
        assertEquals("........wxyz", ApiKeyStore.maskKey("AIzaSySecret1234wxyz"))

        assertEquals(8, JarvisVoice.entries.size)
        assertEquals(JarvisVoice.KORE, JarvisVoice.DEFAULT)
        assertNotNull(JarvisVoice.fromName("aoede"))
        assertEquals(null, JarvisVoice.fromName("unknown"))
    }

    @Test
    fun toolAuditLog_capsAt50Entries() {
        ToolAuditLog.clear()
        repeat(65) { idx ->
            ToolAuditLog.record("tool_$idx", idx % 2 == 0, idx.toLong())
        }
        val snap = ToolAuditLog.snapshot()
        assertEquals(50, snap.size)
        assertEquals("tool_15", snap.first().tool)
        assertEquals("tool_64", snap.last().tool)
        ToolAuditLog.clear()
    }

    @Test
    fun wakeWordMatcher_acceptsOnlyExactFinalizedPhrases() {
        assertTrue(com.jarvis.assistant.wake.WakeWordEngine.isExactWakeMatch("hey jarvis"))
        assertTrue(com.jarvis.assistant.wake.WakeWordEngine.isExactWakeMatch("  OK   Jarvis "))
        assertTrue(com.jarvis.assistant.wake.WakeWordEngine.isExactWakeMatch("jarvis"))
        assertFalse(com.jarvis.assistant.wake.WakeWordEngine.isExactWakeMatch("hey"))
        assertFalse(com.jarvis.assistant.wake.WakeWordEngine.isExactWakeMatch("jarvis open youtube"))
        assertFalse(com.jarvis.assistant.wake.WakeWordEngine.isExactWakeMatch(""))
        assertFalse(com.jarvis.assistant.wake.WakeWordEngine.isExactWakeMatch(null))
    }
}
