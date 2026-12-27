package golf

import kotlin.math.*

enum class ImpactKind(val label:String) {
    LEAVES("穿过树冠"), TRUNK("撞到树干"), ROCK("礁石反弹"),
    WALL("墙面反弹"), ROOF("屋顶反弹"), SAIL("碰到风车叶片"), CANVAS("碰到船帆")
}

data class Impact(val index:Int, val kind:ImpactKind, val name:String,
                  val incomingSpeed:Double, val outgoingSpeed:Double)
internal data class Hit(val fraction:Double,val normal:V,val kind:ImpactKind,val source:Obstacle)

sealed class Obstacle(val origin:V, val span:Double, val label:String) {
    // Positions are world-space ball centres, including the radius above the lie.
    internal abstract fun sweep(a:V,b:V):Hit?
}

enum class Species { PINE, BROADLEAF, ORANGE, CYPRESS }

class Tree(base:V,val species:Species,val radius:Double,val height:Double) :
    Obstacle(base,radius,if(species==Species.ORANGE) "橘树" else if(species==Species.PINE) "松树" else "树木") {
    val trunk=radius*.115
    val crownHeight=height*when(species) {
        Species.PINE,Species.CYPRESS -> .40
        else -> .325
    }
    val crown=origin+V(z=height-crownHeight)

    // Ray vs infinite trunk (clipped to height), then an ellipsoid of foliage.
    // Only an entry counts. Travelling inside the crown does not drain energy per tick.
    override fun sweep(a:V,b:V):Hit? {
        if(min(a.z,b.z)>origin.z+height+BALL_RADIUS) return null
        val d=b-a
        fun entry(p:V,ratio:Double,r:Double):Double? {
            val aa=d.x*d.x+d.y*d.y+d.z*d.z*ratio
            val ab=p.x*d.x+p.y*d.y+p.z*d.z*ratio
            val cc=p.x*p.x+p.y*p.y+p.z*p.z*ratio-r*r
            if(aa<1e-12 || ab>=0 || cc< -1e-8) return null
            val disc=ab*ab-aa*cc
            if(disc<0) return null
            return ((-ab-sqrt(disc))/aa).takeIf { it in 0.0..1.0 }
        }
        val t=entry(a-origin,0.0,trunk+BALL_RADIUS)
        val stem=t?.takeIf { a.z+d.z*it<crown.z }
        val ratio=(radius+BALL_RADIUS)/(crownHeight+BALL_RADIUS)
        val leaf=entry(a-crown,ratio*ratio,radius+BALL_RADIUS)
        if(stem!=null && (leaf==null || stem<=leaf)) {
            return Hit(stem,(a+d*stem-origin).copy(z=0.0).unit(),ImpactKind.TRUNK,this)
        }
        return leaf?.let {
            val p=a+d*it-crown
            Hit(it,p.copy(z=p.z*ratio*ratio).unit(),ImpactKind.LEAVES,this)
        }
    }
}

enum class Material { PLASTER, TILE, GLASS, SLATE, ROCK, BLADE, BRASS, TIMBER, CANVAS, HULL }
class Face(val points:List<V>,val material:Material,inside:V) {
    val normal:V
    val offset:Double
    init {
        val a=points.first()
        val n=((points[1]-a) cross (points[2]-a)).unit()
        require(n.length()>.99)
        normal=if((n dot (a-inside))<0) n*(-1.0) else n
        offset=normal dot a
    }
}

// Shared convex meshes for rendering and continuous sphere sweeps. This clips
// a whole fixed step against expanded planes, even on a thin windmill sail.
class Solid(val faces:List<Face>,val kind:ImpactKind) {
    internal fun sweep(a:V,b:V,owner:Obstacle):Hit? {
        var enter=-1.0
        var exit=1.0
        var contact:Face?=null
        for(f in faces) {
            val from=(f.normal dot a)-f.offset-BALL_RADIUS
            val to=(f.normal dot b)-f.offset-BALL_RADIUS
            if(from>0 && to>0) return null
            if(from<=0 && to<=0) continue
            val t=from/(from-to)
            if(from>0) {
                if(t>enter) { enter=t;contact=f }
            } else exit=min(exit,t)
            if(enter>exit) return null
        }
        return contact?.let { Hit(enter,it.normal,kind,owner) }
    }
}

enum class Landmark(val title:String) {
    REEF("礁石"), BOATHOUSE("船屋"), MILL("风车"), TOWER("灯塔"),
    SALT_HOUSE("盐仓"), GATE("闸楼"), CLUBHOUSE("会所"), YACHT("帆船")
}

class Building(base:V,val type:Landmark,val halfX:Double,val halfY:Double,val height:Double,
               val solids:List<Solid>):Obstacle(base,max(max(halfX,halfY),if(type==Landmark.MILL) 15.0 else 0.0),type.title) {
    override fun sweep(a:V,b:V):Hit? {
        if(min(a.z,b.z)>origin.z+height+BALL_RADIUS) return null
        var best:Hit?=null
        for(s in solids) {
            val next=s.sweep(a,b,this) ?: continue
            if(best==null || next.fraction<best.fraction) best=next
        }
        return best
    }

    // Clip a walking segment against the convex foundation. If a shot
    // finished against a wall, only shrink the clearance to that endpoint.
    // It may then move away from the wall, never through the building.
    private val foundation=solids.first().faces.first().points
    private val normals=foundation.indices.map { i ->
        val edge=foundation[(i+1)%foundation.size]-foundation[i]
        V(edge.y,-edge.x).unit()
    }
    fun blocksWalk(a:V,b:V):Boolean {
        if(max(a.x,b.x)<origin.x-halfX-.2 || min(a.x,b.x)>origin.x+halfX+.2 ||
            max(a.y,b.y)<origin.y-halfY-.2 || min(a.y,b.y)>origin.y+halfY+.2) return false
        fun distance(p:V,i:Int)=(p.x-foundation[i].x)*normals[i].x+(p.y-foundation[i].y)*normals[i].y
        val inset=minOf(.12,foundation.indices.maxOf { distance(a,it) }-1e-5,
            foundation.indices.maxOf { distance(b,it) }-1e-5)
        var lo=0.0
        var hi=1.0
        for(i in foundation.indices) {
            val u=distance(a,i)-inset
            val v=distance(b,i)-inset
            if(u>0 && v>0) return false
            if(u<=0 && v<=0) continue
            if(u>0) lo=max(lo,u/(u-v)) else hi=min(hi,u/(u-v))
            if(lo>hi) return false
        }
        return true
    }
}

// Construct solids from two corresponding convex rings in world coordinates.
// The last few metres below the foundation are buried in the terrain.
internal fun building(origin:V,type:Landmark,rx:Double,ry:Double,h:Double):Building {
    val parts=mutableListOf<Solid>()
    fun shell(lower:List<V>,upper:List<V>,mat:Material,kind:ImpactKind) {
        val centre=(lower+upper).reduce(V::plus)*(1.0/(lower.size+upper.size))
        val faces=mutableListOf(Face(lower,mat,centre),Face(upper,mat,centre))
        for(i in lower.indices) {
            val j=(i+1)%lower.size
            faces.add(Face(listOf(lower[i],lower[j],upper[j],upper[i]),mat,centre))
        }
        parts.add(Solid(faces,kind))
    }
    fun rect(z:Double,x:Double=rx,y:Double=ry)=listOf(V(-x,-y,z),V(x,-y,z),V(x,y,z),V(-x,y,z)).map { it+origin }
    fun circle(z:Double,k:Double,n:Int=12)=List(n) {
        val theta=it*2*PI/n
        origin+V(rx*k*cos(theta),ry*k*sin(theta),z)
    }
    fun band(z1:Double,z2:Double,k1:Double,k2:Double,m:Material) =
        shell(circle(z1,k1),circle(z2,k2),m,if(m==Material.TILE) ImpactKind.ROOF else ImpactKind.WALL)
    when(type) {
        Landmark.YACHT -> {
            // Moored broadside. The two triangular sail panels have thickness
            // and a slight rake, so they can be seen and struck from either side.
            fun deck(z:Double,k:Double)=listOf(V(-rx,-ry,z),V(rx*.52,-ry,z),
                V(rx,0.0,z),V(rx*.52,ry,z),V(-rx,ry,z)).map {
                origin+V(it.x*k,it.y*k,it.z)
            }
            shell(deck(-.8,.8),deck(2.1,1.0),Material.HULL,ImpactKind.WALL)
            shell(rect(2.1,.30,.30),rect(h,.30,.30),Material.TIMBER,ImpactKind.WALL)
            fun sail(a:V,b:V,c:V) {
                fun face(y:Double)=listOf(a,b,c).map { origin+it+V(y=y) }
                shell(face(-.1),face(.1),Material.CANVAS,ImpactKind.CANVAS)
            }
            sail(V(-rx*.96,ry,3.0),V(-.8,-.4,3.0),V(-.8,0.0,h-.6))
            sail(V(.85,-.4,3.0),V(rx*.91,-ry,3.0),V(.85,0.0,h*.80))
        }
        Landmark.REEF -> {
            shell(circle(-4.0,1.0,7),circle(h,.52,7),Material.ROCK,ImpactKind.ROCK)
        }
        Landmark.TOWER -> {
            band(-4.0,h*.28,1.0,.85,Material.PLASTER)
            band(h*.28,h*.52,.85,.72,Material.TILE)
            band(h*.52,h*.73,.72,.60,Material.PLASTER)
            band(h*.73,h*.78,.92,.92,Material.SLATE)
            band(h*.78,h*.9,.54,.54,Material.GLASS)
            band(h*.9,h,.76,.12,Material.TILE)
        }
        Landmark.MILL -> {
            band(-4.0,h*.66,1.0,.64,Material.PLASTER)
            band(h*.66,h*.86,.78,.13,Material.TILE)
            val hub=origin+V(0.0,-ry*.86,h*.58)
            for(i in 0..3) {
                val angle=.52+i*PI/2
                val axis=V(cos(angle),0.0,sin(angle))
                val edge=V(-sin(angle),0.0,cos(angle))
                fun blade(d:Double):List<V> {
                    val p=hub+V(y=d)
                    return listOf(p-edge*.42,p+axis*14.0-edge*.42,p+axis*14.0+edge*2.6,p+edge*.42)
                }
                shell(blade(-.36),blade(.36),Material.BLADE,ImpactKind.SAIL)
            }
        }
        else -> {
            val roof=h*.70
            val wall=if(type==Landmark.SALT_HOUSE) Material.TIMBER else Material.PLASTER
            shell(rect(-5.0),rect(roof),wall,ImpactKind.WALL)
            val cap=if(type==Landmark.GATE) Material.SLATE else Material.TILE
            shell(rect(roof),rect(h,rx*.88,ry*.08),cap,ImpactKind.ROOF)
        }
    }
    return Building(origin,type,rx,ry,h,parts)
}
