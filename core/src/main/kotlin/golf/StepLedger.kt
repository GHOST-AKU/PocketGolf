package golf

import java.time.Instant
import java.time.ZoneId

/** A single time window for a foreground read. Keep the opening boundary
 * stable when travelling, never import an instant from two different days. */
data class StepWindow(val day:Long,val startMs:Long,val endMs:Long,val midnightMs:Long) {
    companion object {
        fun today(now:Long,zone:ZoneId,previousDay:Long,previousStart:Long,lastRead:Long):StepWindow? {
            val local=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val day=local.toEpochDay()
            val midnight=local.atStartOfDay(zone).toInstant().toEpochMilli()
            val start=if(day==previousDay) previousStart else maxOf(midnight,lastRead)
            if(day<previousDay || now<=lastRead || now<=start) return null
            return StepWindow(day,start,now,midnight)
        }
    }
}

enum class StepKind { DAY, COUNTER }

/** A total of zero is data. Absence, cancellation and denial never produce a snapshot. */
data class StepSnapshot(
    val source:String,val total:Long,val kind:StepKind=StepKind.DAY,
    val boot:Int=-1,val windowed:Boolean=true
)

/** Only aggregate amounts, the most recent cursor and the selected source
 * survive. A switch can consume a new baseline but cannot mint a second day. */
data class StepLedger(
    val day:Long=-1,val startMs:Long=0,val syncedMs:Long=0,
    val today:Long=0,val carried:Long=0,val used:Long=0,
    val high:Long=0,val lastSource:String="",val counter:Long=-1,val boot:Int=-1,val period:Long=0
) {
    val available get()=(carried+today-used).coerceAtLeast(0L)

    fun observe(window:StepWindow,snapshot:StepSnapshot):StepLedger? {
        val stamp=window.endMs
        if(snapshot.total<0 || snapshot.source.isBlank() || stamp<=syncedMs ||
            window.day<day || stamp<=window.startMs) return null
        val same=day==window.day
        if(same && window.startMs!=startMs || !same && window.startMs<syncedMs) return null
        val cur=if(same) this else StepLedger(day=window.day,startMs=window.startMs,carried=available)
        val switched=cur.lastSource.isNotEmpty() && cur.lastSource!=snapshot.source
        val n=snapshot.total
        val gain:Long
        val peak:Long
        if(snapshot.kind==StepKind.COUNTER) {
            // First observation, day change, new boot and hardware reset
            // establish a cursor. The device's since-boot reading is never a balance.
            if(snapshot.boot<0) return null
            gain=if(!switched && cur.counter>=0 && snapshot.boot==cur.boot)
                (n-cur.counter).coerceAtLeast(0) else 0L
            if(gain>Long.MAX_VALUE-cur.high) return null
            peak=cur.high+gain
        } else {
            // Some SDKs can only return a local-day sum. On an overlapping
            // timezone boundary that first sum is a baseline, not a new deposit.
            val overlap=!snapshot.windowed && window.midnightMs!=window.startMs
            val reset=switched || (overlap && cur.lastSource.isEmpty()) ||
                (!snapshot.windowed && cur.period!=0L && cur.period!=window.midnightMs)
            gain=if(reset) 0L else (n-cur.high).coerceAtLeast(0)
            peak=maxOf(cur.high,n)
        }
        if(gain>Long.MAX_VALUE-cur.carried-cur.today) return null
        return cur.copy(syncedMs=stamp,today=cur.today+gain,high=peak,lastSource=snapshot.source,
            counter=when {
                snapshot.kind!=StepKind.COUNTER -> -1
                !switched && snapshot.boot==cur.boot -> maxOf(n,cur.counter)
                else -> n
            },boot=snapshot.boot,period=if(snapshot.windowed) window.startMs else window.midnightMs)
    }
}
