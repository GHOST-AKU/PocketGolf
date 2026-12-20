package golf

import kotlin.math.ceil
import kotlin.math.min

data class Reading(val source: String, val boot: Int, val ns: Long, val total: Long)
data class WalkLeg(val meters: Double, val credited: Int = 0, val last: Reading? = null) {
    val required get() = ceil(meters / 0.65).toInt()
    val remaining get() = (required - credited).coerceAtLeast(0)
    fun accept(r: Reading): WalkLeg {
        if (remaining == 0 || r.total < 0) return this
        val prev = last
        if (prev == null || prev.boot != r.boot || prev.source != r.source) return copy(last = r)
        if (r.ns <= prev.ns) return this
        val delta = (r.total - prev.total).coerceAtLeast(0)
        return copy(credited = credited + min(delta, remaining.toLong()).toInt(), last = r)
    }
}
