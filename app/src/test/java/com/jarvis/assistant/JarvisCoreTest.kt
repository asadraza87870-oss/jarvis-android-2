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

    @Test
    fun intentClassifier_preventsAccidentalYouTubeLaunch() {
        assertEquals(
            com.jarvis.assistant.tools.RequestIntent.QUESTION,
            com.jarvis.assistant.tools.IntentClassifier.classify("tell me about Atomic Habits book")
        )
        assertEquals(
            com.jarvis.assistant.tools.RequestIntent.YOUTUBE_SEARCH,
            com.jarvis.assistant.tools.IntentClassifier.classify("youtube pe Atomic Habits summary dikhao")
        )
        assertEquals(
            com.jarvis.assistant.tools.RequestIntent.SHOPPING_COMPARISON,
            com.jarvis.assistant.tools.IntentClassifier.classify("flipkart pe best phone compare karo")
        )
        assertEquals(
            com.jarvis.assistant.tools.RequestIntent.MEMORY,
            com.jarvis.assistant.tools.IntentClassifier.classify("yaad rakhna mujhe dark theme pasand hai")
        )
    }

    @Test
    fun memorySecretDetector_blocksSecretsAndCards() {
        assertNotNull(com.jarvis.assistant.data.MemoryStore.detectSecret("login", "my password is secret"))
        assertNotNull(com.jarvis.assistant.data.MemoryStore.detectSecret("bank", "OTP 483920"))
        assertNotNull(com.jarvis.assistant.data.MemoryStore.detectSecret("card", "4532 0151 1283 0366"))
        assertNotNull(com.jarvis.assistant.data.MemoryStore.detectSecret("key", "AIzaSyFakeKey123456789012345"))
        assertEquals(null, com.jarvis.assistant.data.MemoryStore.detectSecret("preference", "Likes Hinglish replies"))
    }

    @Test
    fun speakerMatching_enforcesStrictConfidenceThreshold() {
        val asadVec = floatArrayOf(1f, 0f, 0f)
        val otherVec = floatArrayOf(0f, 1f, 0f)
        val profile = com.jarvis.assistant.wake.SpeakerProfile("Asad", asadVec, 0L, consented = true)

        val hit = com.jarvis.assistant.wake.SpeakerProfileManager.matchEmbedding(asadVec, listOf(profile))
        assertTrue(hit.isConfident)
        assertEquals("Asad", hit.speakerName)

        val miss = com.jarvis.assistant.wake.SpeakerProfileManager.matchEmbedding(otherVec, listOf(profile))
        assertFalse(miss.isConfident)
        assertEquals(null, miss.speakerName)
    }

    @Test
    fun deviceDiagnostics_formatsByteSizesClearly() {
        assertEquals("512 B", com.jarvis.assistant.tools.DeviceDiagnostics.formatBytes(512))
        assertEquals("2.0 KB", com.jarvis.assistant.tools.DeviceDiagnostics.formatBytes(2048))
        assertEquals("1.0 MB", com.jarvis.assistant.tools.DeviceDiagnostics.formatBytes(1024L * 1024L))
    }
}
