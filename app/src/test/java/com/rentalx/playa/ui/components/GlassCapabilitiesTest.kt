package com.rentalx.playa.ui.components

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassCapabilitiesTest {

    private fun profile(
        sdkInt: Int = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        mpc: Int = 0,
        ramGb: Int = 8,
        lowRam: Boolean = false,
        mfg: String = "",
        brand: String = "",
        model: String = "",
        device: String = "",
        hardware: String = "",
        board: String = "",
        socMfg: String = "",
        socModel: String = "",
        gpu: String? = null,
    ) = DeviceProfile(
        sdkInt = sdkInt,
        mediaPerformanceClass = mpc,
        totalRamBytes = ramGb.toLong() * 1_000_000_000L,
        isLowRamDevice = lowRam,
        manufacturer = mfg,
        brand = brand,
        model = model,
        device = device,
        hardware = hardware,
        board = board,
        socManufacturer = socMfg,
        socModel = socModel,
        gpuRenderer = gpu,
        cpuCores = 8,
    )

    @Test
    fun `clinit initializes cleanly and classifies sdk baseline`() {
        assertEquals(GlassTier.FALLBACK, GlassCapabilities.classifySync(context = null, sdkInt = Build.VERSION_CODES.R))
        assertEquals(GlassTier.LITE, GlassCapabilities.classifySync(context = null, sdkInt = Build.VERSION_CODES.S))
        assertEquals(GlassTier.LITE, GlassCapabilities.classifySync(context = null, sdkInt = Build.VERSION_CODES.TIRAMISU))
    }

    @Test
    fun `samsung s-series 2022 and newer get FULL while 2020-2021 get LITE`() {
        val s24Ultra = GlassCapabilities.evaluate(
            profile(
                mfg = "samsung",
                model = "SM-S928B",
                socModel = "SM8650",
                gpu = "Adreno (TM) 750",
                ramGb = 12,
                mpc = 34,
            ),
        )
        assertEquals(GlassTier.FULL, s24Ultra.tier)
        assertTrue(s24Ultra.score >= 95)

        val s22Exynos = GlassCapabilities.evaluate(
            profile(
                mfg = "samsung",
                model = "SM-S901B",
                socModel = "s5e9925",
                gpu = "Samsung Xclipse 920",
                ramGb = 8,
            ),
        )
        assertEquals(GlassTier.FULL, s22Exynos.tier)
        assertTrue(s22Exynos.score >= 80)

        val s21 = GlassCapabilities.evaluate(
            profile(
                mfg = "samsung",
                model = "SM-G991B",
                socModel = "s5e9840",
                gpu = "Mali-G78 MP14",
                ramGb = 8,
            ),
        )
        assertEquals(GlassTier.LITE, s21.tier)

        val s20 = GlassCapabilities.evaluate(
            profile(
                mfg = "samsung",
                model = "SM-G981B",
                socModel = "SM8250",
                gpu = "Adreno (TM) 650",
                ramGb = 12,
            ),
        )
        assertEquals(GlassTier.LITE, s20.tier)
    }

    @Test
    fun `samsung a-series differentiates strong modern midrange from older and budget`() {
        val a55 = GlassCapabilities.evaluate(
            profile(
                mfg = "samsung",
                model = "SM-A556B",
                socModel = "s5e8845",
                gpu = "Samsung Xclipse 530",
                ramGb = 8,
            ),
        )
        assertEquals(GlassTier.FULL, a55.tier)

        val a54 = GlassCapabilities.evaluate(
            profile(
                mfg = "samsung",
                model = "SM-A546B",
                socModel = "s5e8835",
                gpu = "Mali-G68 MP5",
                ramGb = 8,
            ),
        )
        assertEquals(GlassTier.LITE, a54.tier)

        val a15 = GlassCapabilities.evaluate(
            profile(
                mfg = "samsung",
                model = "SM-A155F",
                socModel = "MT6789V/CD",
                gpu = "Mali-G57 MC2",
                ramGb = 4,
            ),
        )
        assertEquals(GlassTier.FALLBACK, a15.tier)
    }

    @Test
    fun `pixel lineup classifies accurately including pixel 10 pro xl`() {
        val pixel10ProXl = GlassCapabilities.evaluate(
            profile(
                sdkInt = 37,
                mfg = "Google",
                model = "Pixel 10 Pro XL",
                socModel = "Tensor G5",
                gpu = "PowerVR D-Series DXT-48-1536",
                ramGb = 16,
                mpc = 35,
            ),
        )
        assertEquals(GlassTier.FULL, pixel10ProXl.tier)
        assertTrue(pixel10ProXl.score >= 95)

        val pixel7 = GlassCapabilities.evaluate(
            profile(
                mfg = "Google",
                model = "Pixel 7",
                socModel = "Tensor G2",
                gpu = "Mali-G710 MP7",
                ramGb = 8,
            ),
        )
        assertEquals(GlassTier.FULL, pixel7.tier)

        val pixel6 = GlassCapabilities.evaluate(
            profile(
                mfg = "Google",
                model = "Pixel 6",
                socModel = "GS101",
                gpu = "Mali-G78 MP20",
                ramGb = 8,
            ),
        )
        assertEquals(GlassTier.LITE, pixel6.tier)
    }

    @Test
    fun `android 12 caps flagship to lite and budget hardware drops to fallback`() {
        val android12Flagship = GlassCapabilities.evaluate(
            profile(
                sdkInt = Build.VERSION_CODES.S,
                mfg = "samsung",
                model = "SM-S908B",
                socModel = "SM8450",
                gpu = "Adreno (TM) 730",
                ramGb = 12,
            ),
        )
        assertEquals(GlassTier.LITE, android12Flagship.tier)

        val softwareGpu = GlassCapabilities.evaluate(
            profile(gpu = "Android Emulator SwiftShader", ramGb = 8),
        )
        assertEquals(GlassTier.FALLBACK, softwareGpu.tier)

        val lowRam = GlassCapabilities.evaluate(
            profile(gpu = "Adreno (TM) 750", ramGb = 4),
        )
        assertEquals(GlassTier.FALLBACK, lowRam.tier)

        assertEquals(GlassTier.FALLBACK, GlassCapabilities.classifyWithRenderer(GlassTier.FULL, "PowerVR Rogue GE8320"))
        assertEquals(GlassTier.FALLBACK, GlassCapabilities.classifyWithRenderer(GlassTier.FULL, "Adreno (TM) 619"))
        assertEquals(GlassTier.FULL, GlassCapabilities.classifyWithRenderer(GlassTier.FULL, "PowerVR DXT-48-1536"))
    }

    @Test
    fun `runtime guard downgrades and recovers cleanly only in auto mode`() {
        val guard = RuntimeGuardController(
            warmupMs = 10_000L,
            windowSize = 4,
            jankThresholdFraction = 0.25f,
            consecutiveBadWindowsToDowngrade = 2,
            recoveryThresholdFraction = 0.25f,
            consecutiveGoodWindowsToRecover = 2,
        )
        val budget = 8_333_333L
        val ltpo60HzFrame = 16_600_000L
        val badFrame = 20_000_000L
        val goodFrame = 5_000_000L

        // Transient LTPO 60Hz frames on a 120Hz display must never trigger JANK downgrade
        repeat(12) {
            assertFalse(guard.recordFrame(ltpo60HzFrame, budget, elapsedSinceStartMs = 25_000L))
        }
        assertEquals(RuntimeGuardReason.NONE, guard.reason)

        // Warmup frames are ignored
        repeat(10) {
            assertFalse(guard.recordFrame(badFrame, budget, elapsedSinceStartMs = 2_000L))
        }
        assertEquals(RuntimeGuardReason.NONE, guard.reason)

        // Two consecutive >25% jank windows trigger JANK downgrade
        repeat(4) { guard.recordFrame(badFrame, budget, elapsedSinceStartMs = 15_000L) }
        assertEquals(RuntimeGuardReason.NONE, guard.reason)
        repeat(4) { guard.recordFrame(badFrame, budget, elapsedSinceStartMs = 16_000L) }
        assertEquals(RuntimeGuardReason.JANK, guard.reason)

        // Two clean windows recover back to NONE
        repeat(4) { guard.recordFrame(goodFrame, budget, elapsedSinceStartMs = 20_000L) }
        assertEquals(RuntimeGuardReason.JANK, guard.reason)
        repeat(4) { guard.recordFrame(goodFrame, budget, elapsedSinceStartMs = 21_000L) }
        assertEquals(RuntimeGuardReason.NONE, guard.reason)

        // PowerSave overrides and clears
        assertTrue(guard.setPowerSave(true))
        assertEquals(RuntimeGuardReason.POWER_SAVE, guard.reason)
        assertEquals(
            GlassTier.LITE,
            GlassCapabilities.resolveTier(
                mode = GlassQualityMode.AUTO,
                glassEnabled = true,
                reduceDynamicBlur = false,
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                hardwareTier = GlassTier.FULL,
                guardReason = guard.reason,
            ),
        )
        // Explicit FULL ignores runtime guard
        assertEquals(
            GlassTier.FULL,
            GlassCapabilities.resolveTier(
                mode = GlassQualityMode.FULL,
                glassEnabled = true,
                reduceDynamicBlur = false,
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                hardwareTier = GlassTier.FULL,
                guardReason = guard.reason,
            ),
        )
        assertTrue(guard.setPowerSave(false))
        assertEquals(RuntimeGuardReason.NONE, guard.reason)
    }
}
