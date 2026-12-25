package com.joshuaglenlee.screenrecorder2

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.joshuaglenlee.screenrecorder2.data.RecordingsRepository
import com.joshuaglenlee.screenrecorder2.data.SettingsRepository
import com.joshuaglenlee.screenrecorder2.model.ResolutionPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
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
}
