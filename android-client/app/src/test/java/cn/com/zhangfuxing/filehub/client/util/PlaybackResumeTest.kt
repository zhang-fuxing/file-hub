package cn.com.zhangfuxing.filehub.client.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackResumeTest {

    @Test
    fun shouldSaveOnlyMeaningfulMidPositions() {
        assertFalse(PlaybackResume.shouldSave(0L, 600_000L))
        assertFalse(PlaybackResume.shouldSave(2_999L, 600_000L))
        assertTrue(PlaybackResume.shouldSave(3_000L, 600_000L))
        assertFalse(PlaybackResume.shouldSave(596_000L, 600_000L))
        assertTrue(PlaybackResume.shouldSave(594_999L, 600_000L))
        assertFalse(PlaybackResume.shouldSave(60_000L, 0L))
    }

    @Test
    fun resumePositionIgnoresShortAndNearEndProgress() {
        assertNull(PlaybackResume.resumePosition(0L, 600_000L))
        assertNull(PlaybackResume.resumePosition(2_999L, 600_000L))
        assertEquals(120_000L, PlaybackResume.resumePosition(120_000L, 600_000L))
        assertNull(PlaybackResume.resumePosition(597_000L, 600_000L))
    }

    @Test
    fun resumePositionHandlesBoundaryAndUnknownDuration() {
        assertEquals(594_999L, PlaybackResume.resumePosition(594_999L, 600_000L))
        assertNull(PlaybackResume.resumePosition(595_000L, 600_000L))
        assertEquals(120_000L, PlaybackResume.resumePosition(120_000L, 0L))
        assertNull(PlaybackResume.resumePosition(1_000L, 0L))
    }
}
