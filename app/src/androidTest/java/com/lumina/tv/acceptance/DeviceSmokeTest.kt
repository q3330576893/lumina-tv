package com.lumina.tv.acceptance

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lumina.tv.AppRuntime
import com.lumina.tv.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * V6-T16 device smoke skeleton. NOT RUN: no connected device or emulator.
 *
 * Use a disposable test account/device. These checks do not prove Home data,
 * player/decoder release, heap leak freedom, audible output, or performance.
 * See scripts/DEVICE_VALIDATION.md for the independent runner, case matrix and
 * AndroidX Test offline dependency blocker. Reports: app/build/reports/device.
 * Do not treat compilation or offline samples as device PASS.
 */
@RunWith(AndroidJUnit4::class)
class DeviceSmokeTest {
    private val instrumentation: Instrumentation
        get() = InstrumentationRegistry.getInstrumentation()

    private val launchedActivities = mutableListOf<Activity>()

    @After
    fun finishLaunchedActivities() {
        instrumentation.runOnMainSync {
            launchedActivities.asReversed().forEach { activity ->
                if (!activity.isDestroyed) activity.finish()
            }
        }
        instrumentation.waitForIdleSync()
        launchedActivities.clear()
    }

    @Test
    fun tvLauncherResolvesToExportedLandscapeMainActivity() {
        val context = instrumentation.targetContext
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            .setPackage(context.packageName)
        val info = context.packageManager.resolveActivity(intent, 0)?.activityInfo
        assertNotNull("TV launcher entry must resolve", info)
        val activityInfo = requireNotNull(info)
        assertEquals(MainActivity::class.java.name, activityInfo.name)
        assertEquals(context.packageName, activityInfo.packageName)
        assertTrue("TV launcher entry must be exported", activityInfo.exported)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, activityInfo.screenOrientation)
    }

    @Test
    fun launchReachesVisibleResumedActivityAndRegistersRemoteCallbacks() {
        val activity = launchMainActivity()
        awaitOnMain("Activity must resume with visible Compose content") {
            activity.lifecycle.currentState == Lifecycle.State.RESUMED &&
                activity.findViewById<ViewGroup>(android.R.id.content)?.let {
                    it.childCount > 0 && it.isShown
                } == true
        }
        instrumentation.runOnMainSync {
            assertFalse(activity.isFinishing)
            assertNotNull(AppRuntime.onRemoteKey)
            assertNotNull(AppRuntime.onSearch)
        }
        // This deliberately does not assert that authenticated Home finished loading.
    }

    @Test
    fun recreationDestroysOldActivityAndResumesReplacement() {
        val original = launchMainActivity()
        val monitor = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        try {
            instrumentation.runOnMainSync { original.recreate() }
            val replacement = instrumentation.waitForMonitorWithTimeout(monitor, TIMEOUT_MS)
            assertNotNull("Recreation must create a replacement Activity", replacement)
            val current = requireNotNull(replacement) as MainActivity
            launchedActivities += current
            assertNotSame(original, current)
            awaitOnMain("Original must be destroyed and replacement resumed") {
                original.isDestroyed && current.lifecycle.currentState == Lifecycle.State.RESUMED
            }
            instrumentation.runOnMainSync {
                assertNotNull(AppRuntime.onRemoteKey)
                assertNotNull(AppRuntime.onSearch)
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun finishDestroysActivityAndClearsRuntimeCallbacks() {
        val activity = launchMainActivity()
        instrumentation.runOnMainSync { activity.finish() }
        awaitOnMain("Finished Activity must reach destroyed state") { activity.isDestroyed }
        instrumentation.runOnMainSync {
            assertNull("Remote callback must not retain the finished Activity", AppRuntime.onRemoteKey)
            assertNull("Search callback must not retain the finished Activity", AppRuntime.onSearch)
        }
        // Callback cleanup is a narrow assertion, not a GC/decoder leak measurement.
    }

    private fun launchMainActivity(): MainActivity {
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val activity = instrumentation.startActivitySync(intent) as MainActivity
        launchedActivities += activity
        awaitOnMain("MainActivity must reach resumed state") {
            activity.lifecycle.currentState == Lifecycle.State.RESUMED
        }
        return activity
    }

    private fun awaitOnMain(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            var satisfied = false
            instrumentation.runOnMainSync { satisfied = condition() }
            if (satisfied) return
            SystemClock.sleep(50)
        }
        assertTrue(message, false)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
