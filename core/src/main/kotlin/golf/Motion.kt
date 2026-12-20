package golf

import kotlin.math.*

data class V(val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0) {
    operator fun plus(v: V) = V(x + v.x, y + v.y, z + v.z)
    operator fun minus(v: V) = V(x - v.x, y - v.y, z - v.z)
    operator fun times(a: Double) = V(x * a, y * a, z * a)
    infix fun dot(v: V) = x * v.x + y * v.y + z * v.z
    infix fun cross(v: V) = V(y*v.z - z*v.y, z*v.x - x*v.z, x*v.y - y*v.x)
    fun length() = sqrt(this dot this)
    fun unit() = this * (1.0 / length().coerceAtLeast(1e-8))
}

data class Q(val w: Double = 1.0, val v: V = V()) {
    operator fun times(q: Q) = Q(w * q.w - (v dot q.v), q.v * w + v * q.w + (v cross q.v))
    fun relative(current: Q): Q {
        val d = Q(w, v * -1.0) * current
        val k = (if (d.w < 0) -1 else 1) / sqrt(d.w*d.w + (d.v dot d.v)).coerceAtLeast(1e-8)
        return Q(d.w*k, d.v*k)
    }
    fun rotate(value: V): V {
        val t = (v cross value) * 2.0
        return value + t*w + (v cross t)
    }
    companion object {
        fun rotation(vector: V): Q {
            val a = vector.length()/2
            return Q(cos(a),vector.unit()*sin(a))
        }
    }
}

data class Sample(val ns: Long, val orientation: Q, val gyro: V, val accel: Double, val clipped: Boolean = false)
enum class Phase { STILL, AIM, ARMED, BACK, DOWN, IMPACT, FOLLOW, VALID, REJECTED }

// All angles in radians. A unit-length virtual club extends through the phone's lower
// edge. These are properties of that model, not measured clubhead or face data.
data class Contact(
    val rate: Double, val arc: Double, val plane: Double, val attack: Double,
    val path: Double, val twist: Double, val miss: Double
)
data class SwingResult(
    val valid: Boolean, val confidence: Double = 0.0, val power: Double = 0.0,
    val tempo: Double = 0.0, val errorReason: String = "",
    val contact: Contact? = null
)
data class Meter(
    val phase: Phase = Phase.STILL, val x: Double = 0.0, val y: Double = 0.0,
    val progress: Double = 0.0, val hz: Double = 0.0, val ns: Long = 0, val rate: Double = 0.0,
    val result: SwingResult? = null
)

// Each new arm establishes its own address and backswing plane. No previous swing
// or compulsory demonstration is needed. The first terminal event is latched.
class SwingDetector(private val putt: Boolean, private val left: Boolean) {
    private val shaft = V(y = -1.0)
    private val hand = if (left) -1.0 else 1.0
    private val minArc = if (putt) 0.024 else 0.080
    private val minSpeed = if (putt) 0.065 else 0.14
    private var m = Meter()
    private var start = -1L
    private var stable = -1L
    private var armed = 0L
    private var back = 0L
    private var top = 0L
    private var impact = 0L
    private var origin = Q()
    private var bias = V()
    private var filtered = V()
    private var out = V()
    private var span = 0.0
    private var through = 0.0
    private var count = 0
    private var contact: Contact? = null
    private var reverseSince = 0L
    private var meanAxis = V()
    private data class NearBall(val ns:Long, val velocity:V, val seconds:Double)
    private val recent = ArrayDeque<NearBall>()
    private var contactVelocity = V()
    private var weight = 0.0

    // A time-weighted window around the first crossing suppresses single-frame
    // spikes. Keep direction as a vector until averaging (no angle wrap).
    private fun observe(velocity: V, dt: Double, proximity: Double) {
        val w = dt * proximity.coerceIn(0.0,1.0)
        contactVelocity += velocity*w
        weight += w
    }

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
        if (s.clipped || s.gyro.length() > 5.5 || s.accel > 18.0)
            return reject("动作过急，请减小幅度")
        if (t - start > 22_000_000_000L) return reject("已超时，请重新准备")
        val hz = if (t == start) 0.0 else count * 1e9 / (t - start)
        count++
        filtered += (s.gyro - bias - filtered) * (1 - exp(-2 * PI * 12 * dt))
        val rate = filtered.length()
        val still = rate < 0.21 && s.accel < 1.6
        val q = origin.relative(s.orientation)
        val head = q.rotate(shaft)
        m = m.copy(ns=t, hz=hz, rate=rate)

        if (m.phase == Phase.STILL || m.phase == Phase.AIM) {
            if (!still || head.y > -0.992) {
                stable = -1
                origin = s.orientation
                m = m.copy(phase=Phase.STILL, x=0.0, y=0.0, progress=0.0)
                return m
            }
            if (stable < 0) { stable = t; origin = s.orientation }
            bias += (s.gyro - bias) * 0.04
            val f = ((t-stable)/8e8).coerceIn(0.0,1.0)
            m = m.copy(phase=if (f < 0.32) Phase.STILL else Phase.AIM,
                x=head.x*5 - hand*0.68*(1-f), y=head.z*5, progress=f)
            if (f >= 1.0) {
                if (hz < 25) return reject("采样频率不足，请使用触控")
                origin = s.orientation
                armed = t
                m = m.copy(phase=Phase.ARMED, x=0.0, y=0.0, progress=0.0)
            }
            return m
        }

        if (back == 0L && t-armed > 12_000_000_000L) return reject("未检测到上杆，请沿弧线抬起")
        if (back != 0L && t-back > 4_000_000_000L) return reject(
            if (m.phase == Phase.BACK) "上杆后请顺势下挥" else "请挥过起始位置")
        val radial = V(head.x,0.0,head.z)
        val arc = atan2(radial.length(),-head.y)
        // Tangential velocity of the virtual head in the address frame. Twisting the
        // grip alone gives zero velocity, even if the gyroscope reports a high rate.
        val velocity = q.rotate(filtered cross shaft)
        if (m.phase == Phase.ARMED) {
            if (arc < minArc * 0.55 || velocity.length() < minSpeed) return m
            back = t
            meanAxis = radial.unit()
            reverseSince = 0L
            recent.clear()
            weight = 0.0
            contactVelocity = V()
            m = m.copy(phase=Phase.BACK)
        }
        if (m.phase == Phase.BACK && arc >= span) {
            span = arc
            top = t
            meanAxis += (radial.unit()-meanAxis)*(1-exp(-dt/.04))
            out = meanAxis.unit()
        }
        val along = head dot out
        val forward = -(velocity dot out)
        val angle = atan2(along,-head.y)
        val visual = (angle / (if (putt) 0.19 else 0.46)).coerceIn(-1.0,1.0)
        m = m.copy(progress=visual)
        when (m.phase) {
            Phase.BACK -> {
                if (span-angle >= minArc*0.25 && forward > minSpeed*0.5) {
                    if (span < minArc) {
                        // Ignore a small waggle at address without using up the shot.
                        back = 0; span = 0.0
                        m = m.copy(phase=Phase.ARMED,progress=0.0)
                        return m
                    }
                    if (top-back < 45_000_000L) return reject("上杆过急，请轻柔抬起")
                    m = m.copy(phase=Phase.DOWN)
                }
            }
            Phase.DOWN -> {
                if (forward < -minSpeed && angle > .4*span) {
                    if (reverseSince==0L) reverseSince=t
                    if (t-reverseSince>60_000_000L) return reject("请连续下挥，避免反复晃动")
                } else reverseSince=0
                while (recent.isNotEmpty() && t-recent.first().ns>=45_000_000L) recent.removeFirst()
                if (forward>0) recent.addLast(NearBall(t,velocity,dt))
                if (angle <= minArc*0.22 && forward > minSpeed*0.5) {
                    val side = V(-out.z,0.0,out.x)
                    val miss = abs(head dot side)
                    if (miss > min(0.32,0.08 + 0.38*span)) return reject("偏离球位，请沿原弧线下挥")
                    val path = atan2(velocity dot side,forward)
                    if (abs(path) > 1.15) return reject("下杆方向偏离，请沿原弧线下挥")
                    contact = Contact(
                        rate=velocity.length(), arc=span, plane=atan2(abs(out.z),abs(out.x)),
                        attack=atan2(velocity.y,hypot(velocity.x,velocity.z)),
                        path=path, twist=2*atan2(q.v.y,q.w), miss=miss
                    )
                    for (sample in recent) observe(sample.velocity,sample.seconds,1-(t-sample.ns)/45e6)
                    impact = t
                    through = angle
                    m = m.copy(phase=Phase.IMPACT)
                }
            }
            Phase.IMPACT, Phase.FOLLOW -> {
                if (forward>0) observe(velocity,dt,1-(t-impact)/45e6)
                through = min(through,angle)
                m = m.copy(phase=Phase.FOLLOW)
                if (t-impact >= 100_000_000L) {
                    val average = contactVelocity*(1.0/weight)
                    val side = V(-out.z,0.0,out.x)
                    val hit = checkNotNull(contact).copy(rate=average.length(),
                        path=atan2(average dot side,-(average dot out)))
                    if (through > -minArc*0.10) {
                        if (t-impact > 320_000_000L) return reject("请挥过球位，再自然收杆")
                        return m
                    }
                    val tempo = (top-back).toDouble() / (impact-top)
                    if (hz < 25 || tempo !in 0.10..10.0) return reject("节奏中断，请连贯挥杆")
                    val confidence = (1-hit.miss*1.6).coerceIn(0.0,1.0)
                    m = m.copy(phase=Phase.VALID,result=SwingResult(true,confidence,
                        tempo=tempo,contact=hit))
                }
            }
            else -> Unit
        }
        return m
    }
}
