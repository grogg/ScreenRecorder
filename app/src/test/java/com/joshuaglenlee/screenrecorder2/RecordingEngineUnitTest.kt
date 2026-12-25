package com.joshuaglenlee.screenrecorder2

import com.joshuaglenlee.screenrecorder2.model.DisplayBoundsHelper
import com.joshuaglenlee.screenrecorder2.model.FormatUtils
import com.joshuaglenlee.screenrecorder2.model.ResolutionPreset
import com.joshuaglenlee.screenrecorder2.recorder.ScreenRecorderEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingEngineUnitTest {

    @Test
    fun `computeTargetDimensions scales 1440p portrait to aligned 1080p`() {
        val result = DisplayBoundsHelper.computeTargetDimensions(
            rawWidth = 1440,
            rawHeight = 3200,
            densityDpi = 560,
            preset = ResolutionPreset.P1080,
        )
        assertEquals(0, result.width % 16)
        assertEquals(0, result.height % 16)
        assertTrue("Expected short side <= 1080", result.width <= 1080)
        assertTrue("Expected tall height preserved", result.height > result.width)
    }

    @Test
    fun `computeTargetDimensions never upscales smaller displays`() {
        val result = DisplayBoundsHelper.computeTargetDimensions(
            rawWidth = 720,
            rawHeight = 1280,
            densityDpi = 320,
            preset = ResolutionPreset.P1080,
        )
        assertEquals(720, result.width)
        assertEquals(1280, result.height)
    }

    @Test
    fun `computeTargetDimensions scales landscape 720p correctly`() {
        val result = DisplayBoundsHelper.computeTargetDimensions(
            rawWidth = 2400,
            rawHeight = 1080,
            densityDpi = 420,
            preset = ResolutionPreset.P720,
        )
        assertEquals(720, result.height)
        assertEquals(0, result.width % 16)
        assertTrue(result.width > result.height)
    }

    @Test
    fun `formatElapsed formats minutes and hours`() {
        assertEquals("00:00", FormatUtils.formatElapsed(0))
        assertEquals("01:05", FormatUtils.formatElapsed(65))
        assertEquals("1:02:03", FormatUtils.formatElapsed(3723))
    }

    @Test
    fun `formatFileSize and estimateBytes compute expected values`() {
        assertEquals(8_000_000L, FormatUtils.estimateBytes(elapsedSeconds = 8L, bitrateMbps = 8))
        assertEquals("500 B", FormatUtils.formatFileSize(500L))
        assertEquals("1.0 MB", FormatUtils.formatFileSize(1_048_576L))
    }

    @Test
    fun `output size validation rejects empty clips`() {
        assertFalse(ScreenRecorderEngine.hasMinimumOutputSize(0L))
        assertFalse(ScreenRecorderEngine.hasMinimumOutputSize(512L))
        assertTrue(ScreenRecorderEngine.hasMinimumOutputSize(ScreenRecorderEngine.MIN_OUTPUT_BYTES))
        assertTrue(ScreenRecorderEngine.MIN_VALID_DURATION_MS > 0L)
    }
}
