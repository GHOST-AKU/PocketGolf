package golf

import kotlin.math.*

const val HOLE = 30.0
const val GREEN = 10.0
enum class Stage { PLAY, WALK, ARRIVED, WON }

// One saved round, with the active straight, obstacle-free walking segment inline.
data class Round(
    val id: Long, val stage: Stage = Stage.PLAY, val shots: Int = 0,
    val x: Double = 0.0, val y: Double = 0.0, val fromX: Double = 0.0, val fromY: Double = 0.0,
    val steps: Int = 0, val credit: Int = 0, val assisted: Boolean = false,
    val source: String = "", val boot: Int = -1, val ns: Long = 0L, val total: Long = 0L,
    val since: Long = 0L, val finish: Long = 0L, val touched: Boolean = false,
    val version: Int = 1
) {
    fun distance() = hypot(HOLE - y, x)
    fun putt() = distance() <= GREEN
    fun leg() = WalkLeg(hypot(x - fromX, y - fromY), credit,
        if (source.isEmpty()) null else Reading(source, boot, ns, total))
    fun applyStep(r: Reading): Round {
        if (stage != Stage.WALK) return this
        val previous = leg()
        val next = previous.accept(r)
        if (previous == next) return this
        return copy(source = r.source, boot = r.boot, ns = r.ns, total = r.total,
            steps = steps + next.credited - credit, credit = next.credited,
            stage = if (next.remaining == 0) Stage.ARRIVED else Stage.WALK)
    }

    fun settle(shot: Shot, now: Long): Round {
        if (stage != Stage.PLAY || shot.roundId != id || shot.number != shots + 1) return this
        val p = shot.path.last()
        return copy(stage = if (shot.inCup) Stage.WON else Stage.WALK,
            x = p.x, y = p.y, fromX = x, fromY = y, credit = 0, source = "", boot = -1, ns = 0, total = 0,
            shots = shot.number, since = if (since == 0L) now else since,
            finish = if (shot.inCup) now else 0, touched = touched || shot.touch)
    }
}

data class Shot(val roundId: Long, val number: Int, val path: List<V>, val inCup: Boolean, val touch: Boolean)

// The teaching hole has no random wind or hazards. z is height above the local turf.
// A slight downhill gradient on the green is included in the rolling acceleration.
object SimulationCore {
    private const val DT = 1.0/120
    private const val G = 9.81
    private const val FRICTION = 1.35
    fun shoot(r: Round, swing: SwingResult, aim: Double, touch: Boolean): Shot {
        require(r.stage == Stage.PLAY && swing.valid)
        val d = r.distance()
        val power = swing.power.coerceIn(0.0, 1.0)
        val theta = atan2(-r.x, HOLE-r.y) + aim.coerceIn(-0.36, 0.36) + swing.aimOffset.coerceIn(-0.05,0.05)
        val dir = V(sin(theta),cos(theta))
        // A smooth 80% putt reaches the cup. A rushed putt can cross it.
        val speed = if (r.putt()) sqrt(2 * (FRICTION - 0.045*dir.y) * (d + 0.11)) * (0.4 + 0.75 * power)
            else 14.1 * sqrt((d / HOLE).coerceIn(0.38, 1.0) * (0.16 + power * 0.84))
        var p = V(r.x, r.y)
        val path = mutableListOf(p)
        var v = if (r.putt()) dir * speed else dir * (speed * cos(0.75)) + V(z = speed * sin(0.75))
        var rolling = r.putt()
        var captured = false
        val cup = V(0.0, HOLE)
        for (i in 1..1800) {
            val prev = p
            if (!rolling) {
                v -= (V(z = G) + v * (0.003 * v.length())) * DT
                p += v * DT
                if (p.z <= 0) {
                    p = p.copy(z = 0.0)
                    v = V(v.x * 0.57, v.y * 0.57, -v.z * 0.18)
                    rolling = v.z < 0.45
                    if (rolling) v = v.copy(z = 0.0)
                }
            } else {
                if (v.length() < 0.015) break
                val green = (p - cup).length() <= GREEN
                v += (if (green) V(y = 0.045) else V()) * DT
                v -= v.unit() * min(v.length(), DT * if (green) FRICTION else 2.6)
                p += v * DT
                val segment = p - prev
                val u = (((cup - prev) dot segment) / (segment dot segment).coerceAtLeast(1e-10)).coerceIn(0.0,1.0)
                if ((prev + segment * u - cup).length() <= 0.16 && v.length() <= 1.25) {
                    captured = true
                    path.add(cup)
                    break
                }
            }
            path.add(p)
        }
        return Shot(r.id, r.shots + 1, path, captured, touch)
    }
}
