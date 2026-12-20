package golf

import kotlin.math.*

enum class Stage { PLAY, WALK, ARRIVED, WON }

data class Round(
    val id: Long, val stage: Stage = Stage.PLAY, val shots: Int = 0,
    val x: Double = 0.0, val y: Double = 0.0, val fromX: Double = 0.0, val fromY: Double = 0.0,
    val steps: Int = 0, val credit: Int = 0, val assisted: Boolean = false,
    val source: String = "", val boot: Int = -1, val ns: Long = 0L, val total: Long = 0L,
    val since: Long = 0L, val finish: Long = 0L, val touched: Boolean = false,
    val version: Int = 1, val holeIndex: Int = 0, val previousScores: String = "",
    val previousSteps: Int = 0, val penalty: String = "", val penalties: Int = 0,
    val previousAid: Boolean = false
) {
    fun hole() = Bay.holes[holeIndex]
    fun pos() = V(x,y)
    fun lie() = hole().lie(pos())
    fun distance() = (hole().cup-pos()).length()
    fun putt() = lie()==Lie.GREEN
    fun scores() = previousScores.split(',').mapNotNull { it.toIntOrNull() } + shots
    fun next(newId: Long): Round {
        require(stage==Stage.WON)
        if (holeIndex==Bay.holes.lastIndex) return Round(newId)
        return Round(newId,holeIndex=holeIndex+1,previousScores=scores().joinToString(","),
            previousSteps=previousSteps+steps,previousAid=previousAid || assisted || touched)
    }
    fun route() = hole().route(V(fromX,fromY),pos())
    fun leg() = WalkLeg(route().zipWithNext { a,b -> (a-b).length() }.sum(), credit,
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
        val foul = shot.lie.penalty
        // Stroke and distance: replay from the last safe position. No invented walk.
        val p = if (foul) pos() else shot.path.last()
        val walk = (p-pos()).length() > 0.01
        return copy(stage = when { shot.inCup -> Stage.WON; walk -> Stage.WALK; else -> Stage.PLAY },
            x = p.x, y = p.y, fromX = x, fromY = y, credit = 0, source = "", boot = -1, ns = 0, total = 0,
            shots = shot.number + if (foul) 1 else 0, since = if (since == 0L) now else since,
            penalty = if (foul) shot.lie.label else "", penalties=penalties+if (foul) 1 else 0,
            finish = if (shot.inCup) now else 0, touched = touched || shot.touch)
    }
}

data class Launch(val speed: Double, val elevation: Double, val offset: Double, val curve: Double)
data class Shot(val roundId: Long, val number: Int, val path: List<V>, val inCup: Boolean,
                val touch: Boolean, val launch: Launch, val club: Club, val lie: Lie,
                val carry: Double, val roll: Double, val swing: SwingResult) {
    val playbackMillis get() = ((path.size-1)*1000/120).coerceIn(700,4800)
    fun distance() = (path.last()-path.first()).length()
}

object SimulationCore {
    private const val DT = 1.0/120
    private const val G = 9.81

    // Suggestions do not change the motion model. The accessible tap uses this
    // fraction; a manual pull or a measured swing keeps its own speed.
    fun guide(r: Round, club: Club): Double {
        val d = r.distance()
        if (club == Club.PUTTER) {
            val slope = r.hole().downhill dot (r.hole().cup-r.pos()).unit()
            return (sqrt(2*(Lie.GREEN.drag-G*slope)*(d+.12))/club.speed).coerceIn(.05,1.0)
        }
        return (sqrt(d/club.metres)/club.efficiency(r.lie())).coerceIn(.12,1.0)
    }

    private fun launch(club: Club,lie: Lie,swing: SwingResult,touch: Boolean): Launch {
        val hit = if (touch) null else requireNotNull(swing.contact)
        val gain = club.efficiency(lie)
        val mismatch = if (hit==null) 0.0 else hit.twist-hit.path
        val transfer = if (hit==null) 1.0 else
            (1 - club.forgiveness*(.85*hit.miss + .20*abs(mismatch))).coerceIn(.58,1.0)
        val heading = if (hit==null) 0.0 else
            (club.forgiveness*(.28*hit.path+.60*hit.twist)).coerceIn(-.24,.24)
        val putt = club==Club.PUTTER
        val pace = if (hit==null) swing.power else hit.rate / (if (putt) club.speed/6.15 else 1.25)
        val speed = club.speed * pace.coerceIn(0.0,1.0) * transfer * gain
        if (putt) return Launch(speed,0.0,heading,0.0)
        val delta = if (hit==null) 0.0 else .24*(hit.plane-.5) + .55*hit.attack
        val loft = (Math.toRadians(club.loft)+delta).coerceIn(.14,1.09)
        return Launch(speed,loft,heading,(.55*mismatch*club.forgiveness).coerceIn(-.16,.16))
    }

    fun shoot(r: Round, swing: SwingResult, aim: Double, touch: Boolean, club:Club=Club.recommend(r)): Shot {
        require(r.stage == Stage.PLAY && swing.valid)
        val hole = r.hole()
        val target = atan2(-r.x,hole.length-r.y) + aim.coerceIn(-1.25,1.25)
        val launch = launch(club,r.lie(),swing,touch)
        val theta = target + launch.offset
        val dir = V(sin(theta),cos(theta))
        var p = r.pos()
        val path = mutableListOf(p)
        var v = dir * (launch.speed*cos(launch.elevation)) + V(z=launch.speed*sin(launch.elevation))
        var rolling = club==Club.PUTTER
        var captured = false
        var carry: Double? = if (rolling) 0.0 else null
        var roll = 0.0
        // Height is relative to a locally planar surface. First hole is flat
        // except for the putting break. Wind is a velocity, never a ground force.
        val grade = if (r.holeIndex==0) V() else hole.downhill
        val normal = (grade+V(z=1.0)).unit()
        for (i in 1..2400) {
            val prev = p
            if (!rolling) {
                val relative = v-hole.wind
                val side = V(v.y,-v.x) * launch.curve
                v += (side - V(z=G) - relative*(.003*relative.length())) * DT
                val delta = v*DT
                p += delta + V(z=grade dot delta)
                if (p.z <= 0) {
                    val f = (prev.z/(prev.z-p.z).coerceAtLeast(1e-10)).coerceIn(0.0,1.0)
                    p = (prev+(p-prev)*f).copy(z=0.0)
                    if (carry==null) carry = (p-r.pos()).length()
                    val ground = hole.lie(p)
                    if (ground.penalty) { path.add(p); break }
                    val perpendicular = normal*(v dot normal)
                    v = (v-perpendicular)*ground.retention - perpendicular*ground.bounce
                    rolling = (v dot normal)<.45
                    if (rolling) v = v.copy(z=0.0)
                }
            } else {
                if (v.length()<.015) break
                val ground = hole.lie(prev)
                val slope = if (ground==Lie.GREEN) hole.downhill else grade
                v += slope*(G*DT)
                v -= v.unit()*min(v.length(), DT*ground.drag)
                p += v*DT
                val segment = p-prev
                roll += segment.length()
                val u = (((hole.cup-prev) dot segment)/(segment dot segment).coerceAtLeast(1e-10)).coerceIn(0.0,1.0)
                if ((prev+segment*u-hole.cup).length()<=.16 && v.length()<=1.25) {
                    captured = true
                    path.add(hole.cup)
                    break
                }
                if (hole.lie(p).penalty) { path.add(p); break }
            }
            path.add(p)
        }
        return Shot(r.id,r.shots+1,path,captured,touch,launch,club,hole.lie(path.last()),carry ?: 0.0,roll,if (touch) swing.copy(power=swing.power.coerceIn(0.0,1.0)) else swing)
    }
}
