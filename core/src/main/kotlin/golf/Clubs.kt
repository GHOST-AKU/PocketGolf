package golf

import kotlin.math.*

enum class Club(val code:String, val label:String, val metres:Int, val speed:Double, val loft:Double,
                val forgiveness:Double, val lesson:String) {
    DRIVER("1W","一号木",220,75.21,16.0,1.2,"低弹道，适合宽阔的长洞开球。先看落点，再决定是否跨水。"),
    IRON7("7i","7 号铁",140,45.39,26.0,1.0,"中长距离过渡。遇到水障碍时，把下一杆留在宽球道上。"),
    IRON9("9i","9 号铁",110,36.16,34.0,.86,"较高的弹道适合越过近处障碍，攻旗时给滚动留出空间。"),
    WEDGE("SW","沙坑杆",55,22.70,42.0,.72,"高抛、短滚。沙坑会削弱初速，用这支杆更容易脱困。"),
    CHIP("LW","短切杆",25,14.10,43.0,.65,"适合果岭边的短距离。小幅上杆，沿原弧线回到球位。"),
    PUTTER("PT","推杆",20,7.35,0.0,.7,"贴地滚动。看清坡向，略朝上坡一侧瞄，双肩带动小幅摆动。");

    fun efficiency(lie: Lie): Double = when (lie) {
        Lie.SAND -> when (this) { WEDGE -> .84; CHIP -> .76; else -> .44 }
        Lie.ROUGH -> if (this==DRIVER) .65 else .86
        else -> 1.0
    }
    companion object {
        fun recommend(r: Round): Club {
            val d = r.distance()
            return when {
                r.putt() -> PUTTER
                r.lie()==Lie.SAND -> WEDGE
                r.holeIndex==0 && d<=30.0 -> CHIP
                d<=25.5 -> CHIP
                d<=56 -> WEDGE
                d<=113 -> IRON9
                d<=158 || r.lie()==Lie.ROUGH -> IRON7
                else -> DRIVER
            }
        }
    }
}
