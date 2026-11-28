package com.shieldstream.tv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProfileTest {
    private val gib = 1024L * 1024 * 1024

    @Test
    fun nokiaDefaultsToLightweightUiAndSmallerBuffer() {
        val nokia = DeviceHardware("Nokia_Streaming_Box_8010", totalRamBytes = 2 * gib)
        assertTrue(DeviceProfile.lightweightUiDefault(nokia))
        assertTrue(DeviceProfile.lightweightUiDefault(DeviceHardware("Nokia Streaming Box 8010")))
        assertEquals(40, DeviceProfile.defaultBufferSeconds(nokia))
        assertEquals(24 * 1024 * 1024, DeviceProfile.imageMemoryCacheBytes(DeviceHardware("Nokia Streaming Box 8010")))
        assertEquals(150L * 1024 * 1024, DeviceProfile.imageDiskCacheBytes(nokia))
    }

    @Test
    fun nokiaIsTrimmedByModelButNotReportedAsLowMemory() {
        // Keeps the automatic playback buffer on the Nokia exactly as it was measured (heap-based only).
        assertFalse(DeviceProfile.hasLowMemory(DeviceHardware("Nokia_Streaming_Box_8010", totalRamBytes = 2 * gib)))
    }

    @Test
    fun otherDevicesKeepFullUiAndStandardBuffer() {
        val shield = DeviceHardware("SHIELD Android TV", totalRamBytes = 3 * gib)
        assertFalse(DeviceProfile.lightweightUiDefault(shield))
        assertEquals(80, DeviceProfile.defaultBufferSeconds(shield))
        assertEquals(64 * 1024 * 1024, DeviceProfile.imageMemoryCacheBytes(shield))
        assertEquals(512L * 1024 * 1024, DeviceProfile.imageDiskCacheBytes(shield))
    }

    @Test
    fun fireTvCube3WithTwoGigabytesKeepsTheNormalExperience() {
        // Measured on AFTGAZL: MemTotal 2,023,052 kB, isLowRamDevice=false.
        val cube = DeviceHardware("AFTGAZL", totalRamBytes = 2_023_052L * 1024)
        assertFalse(DeviceProfile.hasLowMemory(cube))
        assertFalse(DeviceProfile.lightweightUiDefault(cube))
        assertEquals(80, DeviceProfile.defaultBufferSeconds(cube))
    }

    @Test
    fun oneAndAHalfGigabyteFireTvSticksAreTrimmed() {
        listOf(
            DeviceHardware("AFTSSS", totalRamBytes = 900L * 1024 * 1024), // 1 GB stick reports less
            DeviceHardware("AFTMM", totalRamBytes = 1_450L * 1024 * 1024), // 1.5 GB stick
        ).forEach { stick ->
            assertTrue(stick.model, DeviceProfile.hasLowMemory(stick))
            assertTrue(stick.model, DeviceProfile.lightweightUiDefault(stick))
            assertEquals(stick.model, 40, DeviceProfile.defaultBufferSeconds(stick))
            assertEquals(stick.model, 24 * 1024 * 1024, DeviceProfile.imageMemoryCacheBytes(stick))
        }
    }

    @Test
    fun systemLowRamFlagWinsEvenWithoutAKnownSize() {
        assertTrue(DeviceProfile.isLowPowerBox(DeviceHardware("Budget TV", lowRamDevice = true)))
    }

    @Test
    fun unknownMemoryDoesNotTrimTheDevice() {
        assertFalse(DeviceProfile.isLowPowerBox(DeviceHardware("Mystery box", totalRamBytes = 0L)))
    }

    @Test
    fun automaticPlaybackIsConstrainedOnLowMemoryDevicesEvenWithALargeHeap() {
        val largeHeap = 384L * 1024 * 1024
        assertEquals(MemoryProfile.FULL, PlaybackPolicy.automatic(largeHeap).memoryProfile)
        assertEquals(MemoryProfile.CONSTRAINED, PlaybackPolicy.automatic(largeHeap, lowMemoryDevice = true).memoryProfile)
        assertEquals(MemoryProfile.CONSTRAINED, PlaybackPolicy.automatic(192L * 1024 * 1024).memoryProfile)
    }
}
