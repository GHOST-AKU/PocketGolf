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
        if (stage != Stage.PLAY || shot.holeToken != id || shot.number != shots + 1) return this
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

/** Old maps may have grass where a new shoreline now lies. Only the
 * migration uses this search. A new water shot still incurs stroke and distance. */
fun Round.restoreShore():Round {
    if(stage==Stage.WON) return this
    val h=hole()
    fun dry(p:V):V {
        if(!h.lie(p).penalty) return p
        var radius=.25
        val limit=h.length+2*h.width
        while(radius<=limit) {
            for(i in 0 until 48) {
                val angle=i*PI/24
                val q=V(p.x+radius*cos(angle),p.y+radius*sin(angle))
                if(!h.lie(q).penalty && h.lakes.all { it.waterDistance(q.x,q.y)>.18 } &&
                    h.scenery.walkable(q,q)) return q
            }
            radius+=.25
        }
        return V()
    }
    val end=dry(pos())
    val start=if(stage==Stage.WALK) dry(V(fromX,fromY)) else V(fromX,fromY)
    val moved=copy(x=end.x,y=end.y,fromX=start.x,fromY=start.y)
    return if(stage==Stage.WALK && moved!=this && moved.leg().remaining==0)
        moved.copy(stage=Stage.ARRIVED) else moved
}

data class Launch(val speed: Double, val elevation: Double, val offset: Double, val backspin: Double, val sidespin: Double, val limited: Boolean)
data class Shot(val holeToken: Long, val number: Int, val path: List<V>, val inCup: Boolean,
                val touch: Boolean, val launch: Launch, val club: Club, val lie: Lie,
                val carry: Double, val roll: Double, val swing: SwingResult,
                val cupResult:CupResult=CupResult.NONE,val cupIndex:Int=-1,
                val impacts:List<Impact> = emptyList()) {
    val playbackMillis get() = ((path.size-1)*1000/120).coerceIn(700,4800)
    fun distance() = (path.last()-path.first()).length()
}

object SimulationCore {
    const val ALGORITHM=103
    private const val DT = 1.0/120
    private const val G = 9.81

    // Regulation-sized virtual ball. 1/2 rho A / mass is in inverse metres.
    private const val RADIUS = BALL_RADIUS
    private const val AIR = .5*1.225*PI*RADIUS*RADIUS/.04593
    private const val RPM = 2*PI/60

    // Deliberately no Round, flag or distance in the strike model.
    fun launch(club: Club,lie: Lie,swing: SwingResult,touch: Boolean): Launch {
        val hit = if (touch) null else requireNotNull(swing.contact)
        val gain = club.efficiency(lie)
        val mismatch = if (hit==null) 0.0 else hit.twist-hit.path
        val transfer = if (hit==null) 1.0 else
            (1 - club.forgiveness*(.85*hit.miss + .20*abs(mismatch))).coerceIn(.58,1.0)
        val heading = if (hit==null) 0.0 else
            (club.forgiveness*(.28*hit.path+.60*hit.twist)*(if(club==Club.PUTTER) .76 else 1.0)).coerceIn(-.24,.24)
        val putt = club==Club.PUTTER
        val pace = when {
            hit==null -> swing.power
            putt -> hit.rate*6.15/club.speed
            else -> (hit.rate/2.65).coerceAtLeast(0.0).pow(.72) *
                (.72+.28*sqrt((hit.arc/.40).coerceIn(0.0,1.0)))
        }
        val speed = club.speed * pace.coerceIn(0.0,1.0) * transfer * gain
        if (putt) return Launch(speed,0.0,heading,0.0,0.0,pace>=1.0)
        val delta = if (hit==null) 0.0 else .12*hit.plane + .40*hit.attack.coerceIn(-.35,.35)
        val loft = (Math.toRadians(club.loft)+delta).coerceIn(.14,1.09)
        val spin = club.rpm*(speed/club.speed)*gain
        val axis = (mismatch*club.forgiveness*1.6).coerceIn(-.65,.65)
        return Launch(speed,loft,heading,spin*cos(axis),spin*sin(axis),pace>=1.0)
    }

    private fun acceleration(v:V,wind:V,spin:V):V {
        val air=v-wind
        val speed=air.length()
        val magnus=spin cross air
        val ratio=RADIUS*magnus.length()/(speed*speed).coerceAtLeast(1e-8)
        val lift=(.59*ratio).coerceAtMost(.265)
        val drag=.205+.10*ratio.coerceAtMost(.55)
        return (magnus.unit()*lift-air.unit()*drag)*(AIR*speed*speed)-V(z=G)
    }

    fun shoot(r: Round, swing: SwingResult, aim: Double, touch: Boolean, club:Club): Shot =
        simulate(r.hole(),r,swing,aim,touch,club)

    internal fun simulate(hole:Hole,r:Round,swing:SwingResult,aim:Double,touch:Boolean,club:Club):Shot {
        require(r.stage == Stage.PLAY && swing.valid)
        val target = atan2(-r.x,hole.length-r.y) + aim.coerceIn(-1.25,1.25)
        val launch = launch(club,hole.lie(r.pos()),swing,touch)
        val theta = target + launch.offset
        val dir = V(sin(theta),cos(theta))
        var spin = (V(dir.y,-dir.x)*launch.backspin - V(z=launch.sidespin))*RPM
        var p = r.pos()
        val path = mutableListOf(p)
        var v = dir * (launch.speed*cos(launch.elevation)) + V(z=launch.speed*sin(launch.elevation))
        var rolling = club==Club.PUTTER
        var captured = false
        var cupResult=CupResult.NONE
        var cupIndex=-1
        var carry: Double? = if (rolling) 0.0 else null
        var roll = 0.0
        // The public replay path stores clearance above the turf (0 for a putt).
        // Aerodynamics and obstacle sweeps use absolute world coordinates.
        val scenery=hole.scenery
        val impacts=mutableListOf<Impact>()
        fun deflect(hit:Hit,velocity:V,at:V):V {
            fun record(response:V):V {
                val out=if(rolling) response.copy(z=0.0) else response
                impacts+=Impact(path.size,hit.kind,hit.source.label,velocity.length(),out.length())
                return out
            }
            spin*=.42
            val n=hit.normal
            if(hit.kind==ImpactKind.LEAVES) {
                // Yielding foliage slows and knocks the shot down, once at entry.
                return record(velocity*.58+n*(.12*velocity.length())-V(z=1.25))
            }
            val normal=n*(n dot velocity)
            val rebound=when(hit.kind) {
                ImpactKind.TRUNK -> .34
                ImpactKind.CANVAS -> .11
                ImpactKind.ROCK -> .56
                else -> .47
            }
            val out=(velocity-normal)*.66-normal*rebound
            if(n.z>.55 && out.copy(z=0.0).length()<2.2) {
                // A roof sheds slow balls to the nearest edge instead of trapping them.
                val side=if(at.y>=hit.source.origin.y) 1.0 else -1.0
                return record(out.copy(y=side*2.4,z=max(1.1,out.z)))
            }
            return record(out)
        }
        fun V.centre()=copy(z=z+RADIUS)
        for (i in 1..2400) {
            val prev = p
            if (!rolling) {
                // Midpoint integration of air-relative drag and spin lift.
                val mid=v+acceleration(v,hole.wind,spin)*(.5*DT)
                val dv=acceleration(mid,hole.wind,spin)*DT
                val delta=mid*DT
                spin *= exp(-DT/21.0)
                val start=hole.world(prev)
                val end=start+delta
                val gap=end.z-hole.height(end)
                var contact=1.0
                if(gap<=0.0) {
                    // Root-find the crossing on the actual slope, including a
                    // descent onto a ridge. Keep the result at ground level.
                    var lo=0.0
                    repeat(12) {
                        val mid=(lo+contact)*.5
                        val q=start+delta*mid
                        if(q.z>hole.height(q)) lo=mid else contact=mid
                    }
                }
                val hit=scenery.firstHit(start.centre(),end.centre())
                if(hit!=null && hit.fraction<contact) {
                    val at=start+delta*hit.fraction
                    v=deflect(hit,v+dv*hit.fraction,at)
                    val out=if(hit.kind==ImpactKind.LEAVES) at+delta.unit()*.001 else at+hit.normal*.001
                    p=out.copy(z=max(0.0,out.z-hole.height(out)))
                } else if(gap>0) {
                    p=end.copy(z=gap)
                    v+=dv
                } else {
                    p=(start+delta*contact).copy(z=0.0)
                    if (carry==null) carry = (p-r.pos()).length()
                    if ((hole.cup-p).length()<=CUP_RADIUS) {
                        path.add(p)
                        cupIndex=path.lastIndex
                        cupResult=CupResult.DIRECT
                        roll+=Cup.finish(path,hole.cup,p,v.copy(z=0.0),false).roll
                        captured=true
                        break
                    }
                    val ground = hole.lie(p)
                    if (ground.penalty) { path.add(p); break }
                    v+=dv*contact
                    val normal=hole.normalAt(p)
                    val perpendicular = normal*(v dot normal)
                    val tangential = v-perpendicular
                    // Contact-patch slip includes residual spin. The impulse
                    // tends toward rolling, bounded by the normal impulse.
                    val arm=normal*(-RADIUS)
                    val slip=tangential+(spin cross arm)
                    val friction=min(slip.length()/3.5,.45*(1+ground.bounce)*perpendicular.length())
                    val impulse=slip.unit()*-friction
                    spin=(spin+(arm cross impulse)*(2.5/(RADIUS*RADIUS)))*ground.retention
                    v=(tangential+impulse)*ground.retention-perpendicular*ground.bounce
                    rolling = (v dot normal)<.45
                    if (rolling) v = v.copy(z=0.0)
                }
            } else {
                if (v.length()<.015) break
                val ground = hole.lie(prev)
                val slope=hole.slopeAt(prev)
                // Project gravity onto the local tangent plane; the putter
                // and ground roll remain attached across the crest of a hill.
                v += slope*(G*DT/(1+(slope dot slope)))
                v -= v.unit()*min(v.length(), DT*ground.drag)
                val gap=hole.cup-prev
                if(ground==Lie.GREEN && gap.length()<.36) {
                    val speed=v.length()
                    if (speed<1.75 && (v dot gap)>0) {
                        val n=v.unit()
                        val across=gap-n*(gap dot n)
                        v=(v+across*(DT*17*(1-speed/1.75))).unit()*speed
                    }
                    when(val contact=Cup.result(gap,v,v.length()*DT)) {
                        CupResult.DIRECT,CupResult.RIM -> {
                            cupResult=contact
                            val rim=contact==CupResult.RIM
                            val entry=Cup.finish(path,hole.cup,prev,v,rim)
                            roll+=entry.roll
                            cupIndex=entry.index
                            captured=true
                            break
                        }
                        CupResult.LIP_OUT -> if(cupResult==CupResult.NONE) {
                            cupResult=contact
                            cupIndex=path.lastIndex
                            val side=if((gap cross v).z>0) 1.0 else -1.0
                            v=(v+V(-v.y,v.x)*(.41*side)).unit()*(speed*.63)
                        }
                        else -> Unit
                    }
                }
                val next=prev+v*DT
                val hit=scenery.firstHit(hole.world(prev).centre(),hole.world(next).centre())
                if(hit==null) p=next else {
                    val at=prev+v*(DT*hit.fraction)
                    v=deflect(hit,v,at)
                    p=at+hit.normal.copy(z=0.0)*.001
                }
                roll += (p-prev).length()
                if (hole.lie(p).penalty) { path.add(p); break }
            }
            path.add(p)
        }
        return Shot(r.id,r.shots+1,path,captured,touch,launch,club,hole.lie(path.last()),carry ?: 0.0,roll,if (touch) swing.copy(power=swing.power.coerceIn(0.0,1.0)) else swing,cupResult,cupIndex,impacts)
    }
}
