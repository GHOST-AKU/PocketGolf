package golf

import kotlin.math.*

data class V(val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0) {
    operator fun plus(v: V) = V(x + v.x, y + v.y, z + v.z)
    operator fun minus(v: V) = V(x - v.x, y - v.y, z - v.z)
    operator fun times(a: Double) = V(x * a, y * a, z * a)
    infix fun dot(v: V) = x * v.x + y * v.y + z * v.z
    fun length() = sqrt(this dot this)
    fun unit() = this * (1.0 / length().coerceAtLeast(1e-8))
}

data class Q(val w: Double = 1.0, val v: V = V()) {
    // Log of inverse(reference) * current, shortest signed rotation in radians.
    fun relative(current: Q): V {
        val b = current.v
        val xyz = b * w - v * current.w - V(v.y*b.z - v.z*b.y, v.z*b.x - v.x*b.z, v.x*b.y - v.y*b.x)
        val scalar = w * current.w + (v dot b)
        return xyz.unit() * (2 * atan2(xyz.length(), abs(scalar)) * if (scalar < 0) -1.0 else 1.0)
    }
}

data class Sample(val ns: Long, val orientation: Q, val gyro: V, val accel: Double, val clipped: Boolean = false)
data class Calibration(val axis: V, val speed: Double, val span: Double, val left: Boolean, val version: Int = 1)

enum class Phase { STILL, AIM, ARMED, BACK, DOWN, IMPACT, FOLLOW, VALID, REJECTED }
data class SwingResult(
    val valid: Boolean, val confidence: Double = 0.0, val power: Double = 0.0,
    val aimOffset: Double = 0.0, val tempo: Double = 0.0, val errorReason: String = ""
)
data class Meter(
    val phase: Phase = Phase.STILL, val x: Double = 0.0, val y: Double = 0.0,
    val progress: Double = 0.0, val hz: Double = 0.0, val ns: Long = 0, val rate: Double = 0.0,
    val result: SwingResult? = null, val demo: Calibration? = null
)

fun profile(demos: List<Calibration>): Calibration {
    require(demos.size == 3)
    return Calibration(demos.map { it.axis }.reduce(V::plus).unit(),
        demos.map { it.speed }.sorted()[1], demos.map { it.span }.sorted()[1], demos.first().left)
}

// One explicit confirmation creates one detector. All durations use sensor time.
class SwingDetector(private val reference: Calibration?, private val putt: Boolean, private val left: Boolean) {
    private var m = Meter()
    private var start = -1L
    private var stable = -1L
    private var armed = 0L
    private var back = 0L
    private var turn = 0L
    private var impact = 0L
    private var origin = Q()
    private var bias = V()
    private var filtered = V()
    private var axis = reference?.axis
    private var peak = 0.0
    private var span = 0.0
    private var lateral = 0.0
    private var jerk = 0.0
    private var count = 0
    private val hand = if (left) -1.0 else 1.0
    private fun reject(reason: String): Meter {
        m = m.copy(phase = Phase.REJECTED, result = SwingResult(false, errorReason = reason))
        return m
    }
    fun feed(s: Sample): Meter {
        if (m.result != null) return m
        val t = s.ns
        if (start < 0) { start = t; origin = s.orientation }
        val dt = if (count == 0) 0.01 else (t - m.ns) / 1e9
        if (dt !in 0.00001..0.080) return reject("采样中断，请重新准备")
        if (s.clipped || s.gyro.length() > 5.5 || s.accel > 18.0) return reject("请握稳手机，减小动作")
        if (t - start > 20_000_000_000L) return reject("已超时，点球重试")
        filtered += (s.gyro - bias - filtered) * (1 - exp(-2 * PI * 12 * dt))
        val rot = origin.relative(s.orientation)
        val speed = filtered.length()
        val still = speed < 0.18 && s.accel < 1.2
        val hz = if (t == start) 0.0 else count * 1e9 / (t - start)
        count++
        m = m.copy(ns = t, hz = hz, rate = speed)
        when (m.phase) {
            Phase.STILL -> {
                if (!still) { stable = -1; m = m.copy(progress = 0.0); return m }
                if (stable < 0) stable = t
                bias += (s.gyro - bias) * 0.06
                val f = (t - stable) / (if (reference == null) 1.25e9 else 0.45e9)
                m = m.copy(progress = f.coerceAtMost(1.0))
                if (f >= 1) {
                    if (hz < 30) return reject("采样频率不足，请使用触控")
                    origin = s.orientation
                    stable = -1
                    m = m.copy(phase = Phase.AIM, x = -0.5 * hand, progress = 0.0)
                }
            }
            Phase.AIM -> {
                // A small relative tilt (about four degrees), independent of compass north.
                val x = (rot.y + rot.z * 0.45 - hand * 0.07) / 0.14
                val y = rot.x / 0.14
                if (hypot(x,y) > 0.22 || !still) stable = -1 else if (stable < 0) stable = t
                val f = if (stable < 0) 0.0 else (t - stable) / 6e8
                m = m.copy(x = x, y = y, progress = f)
                if (f >= 1) {
                    origin = s.orientation
                    armed = t
                    m = m.copy(phase = Phase.ARMED, x = 0.0, y = 0.0, progress = 0.0)
                }
            }
            else -> {
                if (t - armed > 8_000_000_000L || (back > 0 && t - back > 3_000_000_000L))
                    return reject("动作超时，请重试")
                val angle = rot * hand
                val omega = filtered * hand
                val minRate = if (putt) 0.10 else 0.18
                val minSpan = if (putt) 0.026 else 0.075
                if (m.phase == Phase.ARMED) {
                    if (speed < minRate || angle.length() < minSpan * 0.45) return m
                    if (axis == null) axis = angle.unit()
                    if ((angle.unit() dot axis!!) < 0.50) return reject("方向不一致，请沿示范方向轻转")
                    back = t
                    m = m.copy(phase = Phase.BACK)
                }
                val a = axis!!
                val d = angle dot a
                val rate = omega dot a
                jerk = max(jerk, s.accel)
                m = m.copy(progress = (d / (reference?.span ?: 0.3)).coerceIn(-1.0, 1.0))
                when (m.phase) {
                    Phase.BACK -> {
                        span = max(span, d)
                        if (rate < -minRate) {
                            if (span < minSpan || t - back < 60_000_000) return reject("动作太短，请平缓往返")
                            turn = t
                            m = m.copy(phase = Phase.DOWN)
                        }
                    }
                    Phase.DOWN -> {
                        peak = max(peak, -rate)
                        if (rate > minRate) return reject("请减少晃动")
                        if (d <= minSpan * 0.38 && rate < -minRate * 0.5) {
                            impact = t
                            lateral = (angle - a * d).length()
                            m = m.copy(phase = Phase.IMPACT)
                        }
                    }
                    Phase.IMPACT -> m = m.copy(phase = Phase.FOLLOW)
                    Phase.FOLLOW -> {
                        if (rate > 0.45) return reject("请减少晃动")
                        if (t - impact >= 110_000_000L) {
                            val tempo = (turn - back).toDouble() / (impact - turn)
                            val quality = (1 - lateral / span - max(0.0, jerk - 6) * 0.05).coerceIn(0.0, 1.0)
                            if (quality < 0.48 || tempo !in 0.18..5.5 || hz < 30)
                                return reject("请沿同一方向，平缓往返")
                            val power = if (putt) span / ((reference?.span ?: 0.3) * 0.6).coerceAtLeast(0.09)
                                else peak / (reference?.speed ?: peak).coerceAtLeast(0.2)
                            val offset = ((angle - a * d).x * hand).coerceIn(-0.05, 0.05)
                            m = m.copy(phase = Phase.VALID,
                                result = SwingResult(true, quality, power.coerceIn(0.0,1.0), offset, tempo),
                                demo = Calibration(a, peak, span, left))
                        }
                    }
                    else -> Unit
                }
            }
        }
        return m
    }
}
