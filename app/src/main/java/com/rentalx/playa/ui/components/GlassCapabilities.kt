package com.rentalx.playa.ui.components

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.opengl.EGL14
import android.opengl.GLES20
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** User-selectable quality override for Liquid Glass. */
enum class GlassQualityMode(val key: String) {
    AUTO("auto"),
    FULL("full"),
    LITE("lite"),
    OFF("off");

    companion object {
        fun of(raw: String?): GlassQualityMode =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

/**
 * Runtime rendering tier for Liquid Glass surfaces:
 * - [FULL]: 0.35x light blur + refraction lens (no chromatic aberration) + beveled Highlight & Shadow
 * - [LITE]: 0.25x refraction lens + frosted translucent tint + direct specular rim (zero blur)
 * - [FALLBACK]: frosted/translucent surface + hairline border with zero offscreen backdrop passes
 */
enum class GlassTier {
    FULL,
    LITE,
    FALLBACK,
}

internal enum class RuntimeGuardReason {
    NONE,
    POWER_SAVE,
    THERMAL,
    JANK,
}

internal data class DeviceProfile(
    val sdkInt: Int,
    val mediaPerformanceClass: Int,
    val totalRamBytes: Long,
    val isLowRamDevice: Boolean,
    val manufacturer: String,
    val brand: String,
    val model: String,
    val device: String,
    val hardware: String,
    val board: String,
    val socManufacturer: String,
    val socModel: String,
    val gpuRenderer: String?,
    val cpuCores: Int,
)

internal data class HardwareAssessment(
    val tier: GlassTier,
    val score: Int,
    val gpuLabel: String?,
    val matchedRule: String,
)

/**
 * Stateful, pure-JVM-testable adaptive watchdog that steps `FULL -> LITE`
 * under Power Save, severe thermal throttling, or sustained frame jank,
 * and recovers cleanly when conditions normalize.
 */
internal class RuntimeGuardController(
    private val warmupMs: Long = 20_000L,
    private val windowSize: Int = 180,
    private val jankThresholdFraction: Float = 0.45f,
    private val consecutiveBadWindowsToDowngrade: Int = 3,
    private val recoveryThresholdFraction: Float = 0.15f,
    private val consecutiveGoodWindowsToRecover: Int = 2,
) {
    private var powerSaveActive = false
    private var thermalSevere = false
    private var jankDowngraded = false

    private var windowTotal = 0
    private var windowJank = 0
    private var badWindows = 0
    private var goodWindows = 0

    var reason: RuntimeGuardReason = RuntimeGuardReason.NONE
        private set

    fun setPowerSave(active: Boolean): Boolean {
        if (powerSaveActive == active) return false
        powerSaveActive = active
        return recompute()
    }

    fun setThermalSevere(severe: Boolean): Boolean {
        if (thermalSevere == severe) return false
        thermalSevere = severe
        return recompute()
    }

    fun recordFrame(totalDurationNs: Long, frameBudgetNs: Long, elapsedSinceStartMs: Long): Boolean {
        if (elapsedSinceStartMs < warmupMs || frameBudgetNs <= 0L) return false
        windowTotal++
        // Ignore transient 120Hz LTPO -> 60Hz swings (~16.6ms); count only real dropped frames (>18.5ms and >1.85x budget).
        val jankCutoffNs = maxOf((frameBudgetNs * 1.85).toLong(), 18_500_000L)
        if (totalDurationNs > jankCutoffNs) {
            windowJank++
        }
        if (windowTotal < windowSize) return false

        val fraction = windowJank.toFloat() / windowTotal.toFloat()
        windowTotal = 0
        windowJank = 0

        if (!jankDowngraded) {
            if (fraction > jankThresholdFraction) {
                badWindows++
                if (badWindows >= consecutiveBadWindowsToDowngrade) {
                    jankDowngraded = true
                    badWindows = 0
                    goodWindows = 0
                    return recompute()
                }
            } else {
                badWindows = 0
            }
        } else {
            if (fraction <= recoveryThresholdFraction) {
                goodWindows++
                if (goodWindows >= consecutiveGoodWindowsToRecover) {
                    jankDowngraded = false
                    goodWindows = 0
                    badWindows = 0
                    return recompute()
                }
            } else {
                goodWindows = 0
            }
        }
        return false
    }

    fun resetFrames() {
        windowTotal = 0
        windowJank = 0
        badWindows = 0
        goodWindows = 0
        jankDowngraded = false
        recompute()
    }

    private fun recompute(): Boolean {
        val next = when {
            powerSaveActive -> RuntimeGuardReason.POWER_SAVE
            thermalSevere -> RuntimeGuardReason.THERMAL
            jankDowngraded -> RuntimeGuardReason.JANK
            else -> RuntimeGuardReason.NONE
        }
        if (next == reason) return false
        reason = next
        return true
    }
}

val LocalGlassTier = staticCompositionLocalOf { GlassTier.FALLBACK }

internal object GlassCapabilities {

    private const val FOUR_GB_CAP_BYTES = 4_400_000_000L
    private const val FIVE_GB_BYTES = 5_000_000_000L
    private const val SEVEN_HALF_GB_BYTES = 7_500_000_000L
    private const val TWELVE_GB_BYTES = 11_800_000_000L

    private val ADRENO_REGEX = Regex("""adreno[^0-9]*(\d{3})""")
    private val PIXEL_REGEX = Regex("""pixel\s*(\d+)""")
    private val SAMSUNG_MODEL_REGEX = Regex("""\bsm-([sfaxgnt])(\d{2})""")
    private val ONEPLUS_MODEL_REGEX = Regex("""\boneplus\s*(\d{1,2})\b""")

    private val SOFTWARE_GPU_MARKERS = listOf(
        "swiftshader", "llvmpipe", "android emulator", "goldfish", "ranchu", "virgl",
    )

    private val SOC_SCORE_RULES: List<Pair<List<String>, Int>> = listOf(
        // Qualcomm flagships & upper-midrange
        listOf("sm8750", "sun", "elite") to 98,
        listOf("sm8650", "pineapple") to 95,
        listOf("sm8550", "kalama") to 92,
        listOf("sm8635", "cliffs") to 88,
        listOf("sm8475", "cape") to 86,
        listOf("sm7675") to 84,
        listOf("sm8450", "taro") to 82,
        listOf("sm7475") to 80,
        listOf("sm7550") to 74,
        listOf("sm7635") to 70,
        listOf("sm8350", "lahaina") to 64,
        listOf("sm8250", "kona") to 60,
        listOf("sm7450", "sm7435") to 58,
        listOf("sm8150", "msmnile", "sm7325", "sm7350", "sm6450") to 52,
        listOf("sm6375", "sm6225", "sm6115", "sm4350", "sm4450", "trinket", "bengal", "khaje", "holi", "blair", "sdm4", "sdm66") to 26,
        // Google Tensor
        listOf("tensor g5", "laguna", "gs501") to 95,
        listOf("tensor g4", "zumapro", "zuma pro", "gs401") to 90,
        listOf("tensor g3", "zuma", "gs301") to 86,
        listOf("tensor g2", "gs201", "cloudripper") to 80,
        listOf("tensor", "gs101", "whitechapel", "slider") to 62,
        // Samsung Exynos
        listOf("exynos 2500", "exynos2500", "s5e9955") to 96,
        listOf("exynos 2400", "exynos2400", "s5e9945") to 92,
        listOf("exynos 2200", "exynos2200", "s5e9925") to 82,
        listOf("exynos 1580", "exynos1580", "s5e8855") to 76,
        listOf("exynos 1480", "exynos1480", "s5e8845") to 72,
        listOf("exynos 2100", "exynos2100", "s5e9840") to 62,
        listOf("exynos 990", "exynos990") to 54,
        listOf("exynos 1380", "exynos1380", "s5e8835") to 52,
        listOf("exynos 1280", "exynos1280", "s5e8825", "exynos 1330", "exynos1330", "s5e8535", "exynos 850", "exynos850") to 28,
        // MediaTek Dimensity & Helio
        listOf("mt6991", "dimensity 9400") to 98,
        listOf("mt6989", "dimensity 9300") to 95,
        listOf("mt6985", "dimensity 9200") to 90,
        listOf("mt6983", "dimensity 9000") to 85,
        listOf("mt6899", "dimensity 8400", "mt6897", "dimensity 8300") to 84,
        listOf("mt6896", "dimensity 8200", "mt6895", "dimensity 8100") to 80,
        listOf("mt6886", "dimensity 7200", "mt6878", "dimensity 7300") to 72,
        listOf("mt6893", "mt6891", "mt6889", "mt6877", "dimensity 1200", "dimensity 7050", "dimensity 1080") to 56,
        listOf("helio", "mt6768", "mt6769", "mt6781", "mt6785", "mt6789", "mt6833", "mt6835", "mt6765", "mt6761") to 24,
        // Unisoc / Spreadtrum
        listOf("sc9863", "ums9230", "t606", "t612", "t616", "t618", "t603", "unisoc", "sprd") to 20,
    )

    private val _assessment = MutableStateFlow(evaluate(snapshotSystemProfile(context = null, gpuRenderer = null)))
    val assessment: StateFlow<HardwareAssessment> = _assessment

    private val _detectedTier = MutableStateFlow(_assessment.value.tier)
    val detectedTier: StateFlow<GlassTier> = _detectedTier

    private val _gpuRenderer = MutableStateFlow<String?>(null)
    val gpuRenderer: StateFlow<String?> = _gpuRenderer

    private val _runtimeGuardReason = MutableStateFlow(RuntimeGuardReason.NONE)
    val runtimeGuardReason: StateFlow<RuntimeGuardReason> = _runtimeGuardReason

    private val guardController = RuntimeGuardController()
    private var attachedActivityRef: WeakReference<ComponentActivity>? = null
    private var powerSaveReceiver: BroadcastReceiver? = null
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private var frameListener: Window.OnFrameMetricsAvailableListener? = null
    private var frameThread: HandlerThread? = null
    private var attachElapsedMs: Long = 0L

    fun resolveTier(
        mode: GlassQualityMode,
        glassEnabled: Boolean,
        reduceDynamicBlur: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT,
        hardwareTier: GlassTier = _detectedTier.value,
        guardReason: RuntimeGuardReason = _runtimeGuardReason.value,
    ): GlassTier {
        if (!glassEnabled || reduceDynamicBlur || sdkInt < Build.VERSION_CODES.S) {
            return GlassTier.FALLBACK
        }
        return when (mode) {
            GlassQualityMode.OFF -> GlassTier.FALLBACK
            GlassQualityMode.LITE -> GlassTier.LITE
            GlassQualityMode.FULL -> if (sdkInt >= Build.VERSION_CODES.TIRAMISU) GlassTier.FULL else GlassTier.LITE
            GlassQualityMode.AUTO -> {
                if (hardwareTier == GlassTier.FULL && guardReason != RuntimeGuardReason.NONE) {
                    GlassTier.LITE
                } else {
                    hardwareTier
                }
            }
        }
    }

    /** Computes an initial tier synchronously without blocking startup, then refines via GL_RENDERER. */
    suspend fun probeHardware(context: Context) {
        val initial = evaluate(snapshotSystemProfile(context, gpuRenderer = _gpuRenderer.value))
        publishAssessment(initial)
        if (initial.tier == GlassTier.FALLBACK || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return

        val renderer = withContext(Dispatchers.Default) { queryGlRendererName() }
        if (!renderer.isNullOrBlank()) {
            _gpuRenderer.value = renderer
            val refined = evaluate(snapshotSystemProfile(context, gpuRenderer = renderer))
            publishAssessment(refined)
        }
    }

    fun attachActivity(activity: ComponentActivity) {
        if (attachedActivityRef?.get() === activity) return
        detachCurrentActivity()
        attachedActivityRef = WeakReference(activity)
        attachElapsedMs = SystemClock.elapsedRealtime()
        guardController.resetFrames()

        val pm = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null) {
            guardController.setPowerSave(pm.isPowerSaveMode)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                guardController.setThermalSevere(pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE)
                val tListener = PowerManager.OnThermalStatusChangedListener { status ->
                    val changed = when {
                        status >= PowerManager.THERMAL_STATUS_SEVERE -> guardController.setThermalSevere(true)
                        status <= PowerManager.THERMAL_STATUS_MODERATE -> guardController.setThermalSevere(false)
                        else -> false
                    }
                    if (changed) _runtimeGuardReason.value = guardController.reason
                }
                runCatching {
                    pm.addThermalStatusListener(activity.mainExecutor, tListener)
                    thermalListener = tListener
                }
            }
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val active = pm?.isPowerSaveMode == true
                if (guardController.setPowerSave(active)) {
                    _runtimeGuardReason.value = guardController.reason
                }
            }
        }
        runCatching {
            activity.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
            powerSaveReceiver = receiver
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val thread = HandlerThread("GlassFrameGuard").apply { start() }
            frameThread = thread
            val handler = Handler(thread.looper)
            val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                val totalNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
                val refreshHz = activity.display?.refreshRate?.takeIf { it >= 30f } ?: 60f
                val budgetNs = (1_000_000_000.0 / refreshHz).toLong()
                val elapsed = SystemClock.elapsedRealtime() - attachElapsedMs
                if (guardController.recordFrame(totalNs, budgetNs, elapsed)) {
                    _runtimeGuardReason.value = guardController.reason
                }
            }
            runCatching {
                activity.window?.addOnFrameMetricsAvailableListener(listener, handler)
                frameListener = listener
            }
        }
        _runtimeGuardReason.value = guardController.reason
    }

    fun detachActivity(activity: ComponentActivity) {
        if (attachedActivityRef?.get() === activity) {
            detachCurrentActivity()
        }
    }

    private fun detachCurrentActivity() {
        val activity = attachedActivityRef?.get()
        attachedActivityRef = null
        if (activity != null) {
            powerSaveReceiver?.let { receiver ->
                runCatching { activity.unregisterReceiver(receiver) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                thermalListener?.let { listener ->
                    val pm = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    runCatching { pm?.removeThermalStatusListener(listener) }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                frameListener?.let { listener ->
                    runCatching { activity.window?.removeOnFrameMetricsAvailableListener(listener) }
                }
            }
        }
        powerSaveReceiver = null
        thermalListener = null
        frameListener = null
        frameThread?.quitSafely()
        frameThread = null
    }

    private fun publishAssessment(value: HardwareAssessment) {
        _assessment.value = value
        _detectedTier.value = value.tier
    }

    internal fun classifySync(
        context: Context?,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): GlassTier = evaluate(snapshotSystemProfile(context, sdkInt = sdkInt, gpuRenderer = null)).tier

    internal fun classifyWithRenderer(syncTier: GlassTier, renderer: String): GlassTier {
        if (syncTier == GlassTier.FALLBACK) return GlassTier.FALLBACK
        val lower = renderer.lowercase()
        if (SOFTWARE_GPU_MARKERS.any { lower.contains(it) }) return GlassTier.FALLBACK
        val gpuScore = scoreGpu(renderer)
        return when {
            gpuScore == null -> syncTier
            gpuScore < 40 -> GlassTier.FALLBACK
            gpuScore >= 70 -> syncTier
            else -> GlassTier.LITE
        }
    }

    internal fun evaluate(profile: DeviceProfile): HardwareAssessment {
        if (profile.sdkInt < Build.VERSION_CODES.S) {
            return HardwareAssessment(GlassTier.FALLBACK, 0, profile.gpuRenderer, "api<31")
        }
        if (profile.isLowRamDevice) {
            return HardwareAssessment(GlassTier.FALLBACK, 10, profile.gpuRenderer, "low_ram")
        }
        val gpuLower = profile.gpuRenderer?.lowercase().orEmpty()
        if (gpuLower.isNotEmpty() && SOFTWARE_GPU_MARKERS.any { gpuLower.contains(it) }) {
            return HardwareAssessment(GlassTier.FALLBACK, 5, profile.gpuRenderer, "software_gpu")
        }
        if (profile.totalRamBytes in 1L..FOUR_GB_CAP_BYTES) {
            return HardwareAssessment(GlassTier.FALLBACK, 22, profile.gpuRenderer, "ram<=4gb")
        }

        val gpuScore = scoreGpu(profile.gpuRenderer)
        val socText = buildString {
            append(profile.socModel).append(' ')
            append(profile.socManufacturer).append(' ')
            append(profile.hardware).append(' ')
            append(profile.board)
        }
        val socScore = scoreSoc(socText)
        val oemScore = scoreOemModel(profile.manufacturer, profile.brand, profile.model, profile.device)

        val rawChipScore: Int? = when {
            gpuScore != null && socScore != null -> (gpuScore * 0.55f + socScore * 0.45f).roundToInt()
            gpuScore != null -> gpuScore
            socScore != null -> socScore
            else -> null
        }

        var score = when {
            rawChipScore != null && oemScore != null && rawChipScore >= 35 ->
                (rawChipScore * 0.80f + oemScore * 0.20f).roundToInt()
            rawChipScore != null -> rawChipScore
            oemScore != null -> oemScore
            else -> 55
        }

        val rule = when {
            gpuScore != null -> "gpu:$gpuScore"
            socScore != null -> "soc:$socScore"
            oemScore != null -> "oem:$oemScore"
            else -> "default"
        }

        if (profile.totalRamBytes > 0L) {
            score += when {
                profile.totalRamBytes >= TWELVE_GB_BYTES -> 4
                profile.totalRamBytes >= SEVEN_HALF_GB_BYTES -> 2
                profile.totalRamBytes in FIVE_GB_BYTES until SEVEN_HALF_GB_BYTES -> -2
                profile.totalRamBytes in (FOUR_GB_CAP_BYTES + 1L) until FIVE_GB_BYTES -> -8
                else -> 0
            }
        }

        val minChip = minOf(gpuScore ?: 100, socScore ?: 100)
        when {
            profile.mediaPerformanceClass >= 34 -> {
                score += 6
                if (minChip >= 35) score = maxOf(score, 78)
            }
            profile.mediaPerformanceClass == 33 -> score += 4
            profile.mediaPerformanceClass in 31..32 -> score += 2
        }

        score = score.coerceIn(0, 100)
        val tier = when {
            score < 40 -> GlassTier.FALLBACK
            profile.sdkInt < Build.VERSION_CODES.TIRAMISU -> GlassTier.LITE
            score >= 70 -> GlassTier.FULL
            else -> GlassTier.LITE
        }
        return HardwareAssessment(tier, score, profile.gpuRenderer, rule)
    }

    internal fun scoreGpu(renderer: String?): Int? {
        val lower = renderer?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        ADRENO_REGEX.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { num ->
            return when {
                num >= 800 -> 98
                num >= 740 -> 94
                num >= 730 -> 86
                num >= 725 -> 82
                num >= 720 -> 74
                num >= 710 -> 58
                num >= 700 -> 32
                num >= 660 -> 64
                num >= 650 -> 60
                num >= 640 -> 54
                num >= 620 -> 44
                else -> 28
            }
        }
        if ("immortalis" in lower) {
            return when {
                "g9" in lower -> 98
                "g720" in lower -> 94
                else -> 88
            }
        }
        if ("mali" in lower) {
            return when {
                "g925" in lower || "g725" in lower || "g720" in lower -> 90
                "g715" in lower -> 85
                "g710" in lower -> 80
                "g615" in lower -> 74
                "g610" in lower -> 66
                "g78" in lower -> 62
                "g77" in lower -> 56
                "g68" in lower -> 48
                "g76" in lower || "g72" in lower -> 42
                "g57" in lower || "g52" in lower || "g31" in lower || "mali-t" in lower -> 24
                else -> 44
            }
        }
        if ("xclipse" in lower) {
            return when {
                "950" in lower || "940" in lower -> 94
                "920" in lower -> 82
                "9" in lower -> 86
                "540" in lower -> 76
                "530" in lower -> 72
                else -> 72
            }
        }
        if ("powervr" in lower) {
            return when {
                "dxt" in lower || "d-series" in lower || "cxt" in lower || "bxt" in lower -> 94
                "bxm" in lower || "bxs" in lower -> 52
                "ge8" in lower || "gm9" in lower || "sgx" in lower || "img8" in lower || "rogue" in lower -> 22
                else -> 50
            }
        }
        if ("maleoon" in lower) return 78
        if ("tegra" in lower) return 70
        return null
    }

    internal fun scoreSoc(socText: String): Int? {
        val lower = socText.trim().lowercase()
        if (lower.isEmpty()) return null
        return SOC_SCORE_RULES.firstOrNull { (markers, _) ->
            markers.any { lower.contains(it) }
        }?.second
    }

    internal fun scoreOemModel(
        manufacturer: String,
        brand: String,
        model: String,
        device: String,
    ): Int? {
        val mfg = "$manufacturer $brand".lowercase()
        val mdl = model.lowercase()
        val dev = device.lowercase()
        val full = "$mfg $mdl $dev"

        if ("samsung" in mfg || mdl.startsWith("sm-")) {
            SAMSUNG_MODEL_REGEX.find(mdl)?.let { match ->
                val series = match.groupValues[1]
                val gen = match.groupValues[2].toIntOrNull() ?: return@let
                return when (series) {
                    "s" -> when {
                        gen >= 93 -> 98
                        gen == 92 -> 94
                        gen == 91 -> 90
                        gen == 90 -> 82
                        gen == 72 -> 86
                        gen == 71 -> 80
                        else -> 74
                    }
                    "f" -> when {
                        gen >= 95 || gen in 74..79 -> 95
                        gen == 94 || gen == 73 -> 90
                        gen == 93 || gen == 72 -> 84
                        else -> 62
                    }
                    "x" -> when {
                        gen >= 92 || gen in 82..89 -> 94
                        gen in 91..91 || gen == 81 || gen == 71 -> 90
                        else -> 82
                    }
                    "g" -> when {
                        gen >= 99 -> 62
                        gen == 98 || gen == 78 -> 58
                        else -> 50
                    }
                    "n" -> if (gen >= 98) 58 else 50
                    "t" -> if (gen >= 87) 58 else 46
                    "a" -> when {
                        gen >= 56 -> 76
                        gen == 55 -> 72
                        gen in 52..54 || gen in 34..39 || gen == 73 -> 52
                        gen < 30 -> 28
                        else -> 44
                    }
                    else -> null
                }
            }
        }

        if ("google" in mfg || "pixel" in mdl) {
            PIXEL_REGEX.find(mdl)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { gen ->
                return when {
                    gen >= 10 -> 96
                    gen == 9 -> 92
                    gen == 8 -> 86
                    gen == 7 -> 80
                    gen == 6 -> 62
                    else -> 48
                }
            }
        }

        if ("oneplus" in full) {
            ONEPLUS_MODEL_REGEX.find(mdl)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { gen ->
                return when {
                    gen >= 13 -> 96
                    gen == 12 -> 94
                    gen == 11 -> 90
                    gen == 10 -> 82
                    gen == 9 -> 62
                    else -> 58
                }
            }
        }

        if ("nothing" in full) {
            return when {
                "phone (3)" in mdl || "phone 3" in mdl -> 88
                "2a" in mdl -> 70
                "phone (2)" in mdl || "phone 2" in mdl -> 86
                "phone (1)" in mdl || "phone 1" in mdl -> 54
                else -> null
            }
        }
        return null
    }

    private fun snapshotSystemProfile(
        context: Context?,
        sdkInt: Int = Build.VERSION.SDK_INT,
        gpuRenderer: String? = null,
    ): DeviceProfile {
        val am = context?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        var totalRam = 0L
        if (am != null) {
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            totalRam = memInfo.totalMem
        }
        val mpc = if (sdkInt >= Build.VERSION_CODES.S) Build.VERSION.MEDIA_PERFORMANCE_CLASS else 0
        val socMfg = if (sdkInt >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER.orEmpty() else ""
        val socMdl = if (sdkInt >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else ""
        return DeviceProfile(
            sdkInt = sdkInt,
            mediaPerformanceClass = mpc,
            totalRamBytes = totalRam,
            isLowRamDevice = am?.isLowRamDevice == true,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            model = Build.MODEL.orEmpty(),
            device = Build.DEVICE.orEmpty(),
            hardware = Build.HARDWARE.orEmpty(),
            board = Build.BOARD.orEmpty(),
            socManufacturer = socMfg,
            socModel = socMdl,
            gpuRenderer = gpuRenderer,
            cpuCores = Runtime.getRuntime().availableProcessors(),
        )
    }

    private fun queryGlRendererName(): String? = runCatching {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return null
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null
        val configAttribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
            EGL14.eglTerminate(display)
            return null
        }
        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        val eglContext = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        val surfAttribs = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
        val surface = EGL14.eglCreatePbufferSurface(display, configs[0], surfAttribs, 0)
        var name: String? = null
        try {
            if (EGL14.eglMakeCurrent(display, surface, surface, eglContext)) {
                name = GLES20.glGetString(GLES20.GL_RENDERER)
            }
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, eglContext)
            EGL14.eglTerminate(display)
        }
        name
    }.getOrNull()
}
