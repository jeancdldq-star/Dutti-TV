package com.shieldstream.tv.model

/**
 * What the device reports about itself, read once at startup (see AppModule).
 *
 * @param totalRamBytes ActivityManager.MemoryInfo.totalMem; 0 when unknown.
 * @param lowRamDevice ActivityManager.isLowRamDevice (Android Go and similar budget devices).
 */
data class DeviceHardware(
    val model: String,
    val totalRamBytes: Long = 0L,
    val lowRamDevice: Boolean = false,
)

object DeviceProfile {
    private const val NOKIA_8010 = "Nokia_Streaming_Box_8010"
    private const val MIB = 1024L * 1024

    /**
     * Devices sold with 1–1.5 GB (Fire TV Stick Lite, Stick 2nd/3rd gen, Stick 4K) report less than this.
     * 2 GB devices such as the Fire TV Cube 3 (AFTGAZL, measured 1.93 GiB) stay above it.
     */
    const val LOW_RAM_THRESHOLD_BYTES = 1792L * MIB

    /** Little memory according to the system itself: declared low-RAM, or under ~1.75 GB in total. */
    fun hasLowMemory(hardware: DeviceHardware): Boolean =
        hardware.lowRamDevice || hardware.totalRamBytes in 1 until LOW_RAM_THRESHOLD_BYTES

    /** Box whose UI and caches should start trimmed: the measured Nokia 8010, or any low-memory device. */
    fun isLowPowerBox(hardware: DeviceHardware): Boolean =
        hardware.model.replace(' ', '_').equals(NOKIA_8010, ignoreCase = true) || hasLowMemory(hardware)

    fun lightweightUiDefault(hardware: DeviceHardware): Boolean = isLowPowerBox(hardware)

    fun defaultBufferSeconds(hardware: DeviceHardware): Int = if (isLowPowerBox(hardware)) 40 else 80

    fun imageMemoryCacheBytes(hardware: DeviceHardware): Int =
        (if (isLowPowerBox(hardware)) 24 else 64) * 1024 * 1024

    fun imageDiskCacheBytes(hardware: DeviceHardware): Long =
        (if (isLowPowerBox(hardware)) 150L else 512L) * MIB
}
