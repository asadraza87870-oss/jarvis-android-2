package com.example

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.service.AccessibilityStatus
import com.jarvis.assistant.service.JarvisAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `accessibility matcher handles full and short component names`() {
    val expected = ComponentName(
      "com.jarvis.assistant",
      "com.jarvis.assistant.service.JarvisAccessibilityService"
    )
    assertTrue(
      JarvisAccessibilityService.matchesEnabledList(
        "com.other/com.other.Svc:com.jarvis.assistant/com.jarvis.assistant.service.JarvisAccessibilityService",
        expected
      )
    )
    assertTrue(
      JarvisAccessibilityService.matchesEnabledList(
        "com.jarvis.assistant/.service.JarvisAccessibilityService",
        expected
      )
    )
    assertFalse(JarvisAccessibilityService.matchesEnabledList("com.other/.Svc", expected))
    assertFalse(JarvisAccessibilityService.matchesEnabledList("", expected))
    assertFalse(JarvisAccessibilityService.matchesEnabledList(null, expected))
  }

  @Test
  fun `accessibility status reports ENABLED_NOT_BOUND when enabled in settings without live binding`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
    assertEquals(AccessibilityStatus.OFF, JarvisAccessibilityService.getStatus(context))

    Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
    Settings.Secure.putString(
      context.contentResolver,
      Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
      "${context.packageName}/${JarvisAccessibilityService::class.java.name}"
    )
    assertEquals(AccessibilityStatus.ENABLED_NOT_BOUND, JarvisAccessibilityService.getStatus(context))
  }
}
