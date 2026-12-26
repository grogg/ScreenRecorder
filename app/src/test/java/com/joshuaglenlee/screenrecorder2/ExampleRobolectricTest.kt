package com.joshuaglenlee.screenrecorder2

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.joshuaglenlee.screenrecorder2.data.RecordingsRepository
import com.joshuaglenlee.screenrecorder2.data.SettingsRepository
import com.joshuaglenlee.screenrecorder2.model.ResolutionPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Screen Recorder", context.getString(R.string.app_name))
    }

    @Test
    fun `generated filename avoids illegal colons`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = RecordingsRepository(context)
        val name = repo.generateFileName(Date(1_700_000_000_000L))
        assertTrue(name.startsWith("ScreenRecorder_"))
        assertTrue(name.endsWith(".mp4"))
        assertFalse("Filename must not contain colons", name.contains(":"))
    }

    @Test
    fun `settings repository persists updated capture profile`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        repo.updateResolution(ResolutionPreset.P720)
        repo.updateFrameRate(60)
        repo.updateBitrateMbps(12)
        repo.updateCountdownSeconds(5)
        repo.updateMinimizeOnStart(false)

        val reloaded = SettingsRepository(context).settings.value
        assertEquals(ResolutionPreset.P720, reloaded.resolution)
        assertEquals(60, reloaded.frameRate)
        assertEquals(12, reloaded.bitrateMbps)
        assertEquals(5, reloaded.countdownSeconds)
        assertFalse(reloaded.minimizeOnStart)
    }

    @Test
    fun `main activity inflates classic views and switches destinations`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val recorderScreen = activity.findViewById<View>(R.id.recorderScreen)
        val libraryScreen = activity.findViewById<View>(R.id.libraryScreen)
        val settingsScreen = activity.findViewById<View>(R.id.settingsScreen)
        val bottomNav = activity.findViewById<BottomNavigationView>(R.id.bottomNav)

        assertNotNull(recorderScreen)
        assertNotNull(libraryScreen)
        assertNotNull(settingsScreen)
        assertNotNull(bottomNav)

        assertEquals(View.VISIBLE, recorderScreen.visibility)
        assertEquals(View.GONE, libraryScreen.visibility)
        assertEquals(View.GONE, settingsScreen.visibility)

        bottomNav.selectedItemId = R.id.nav_library
        assertEquals(View.GONE, recorderScreen.visibility)
        assertEquals(View.VISIBLE, libraryScreen.visibility)
        assertEquals(View.GONE, settingsScreen.visibility)

        bottomNav.selectedItemId = R.id.nav_settings
        assertEquals(View.GONE, recorderScreen.visibility)
        assertEquals(View.GONE, libraryScreen.visibility)
        assertEquals(View.VISIBLE, settingsScreen.visibility)

        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(View.VISIBLE, recorderScreen.visibility)
        assertEquals(R.id.nav_record, bottomNav.selectedItemId)

        controller.pause().stop().destroy()
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `light theme resolves light background color`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(0xFFF6F6F9.toInt(), context.getColor(R.color.app_bg))
    }

    @Test
    @Config(qualifiers = "night")
    fun `dark theme resolves obsidian background color`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(0xFF101014.toInt(), context.getColor(R.color.app_bg))
    }
}
