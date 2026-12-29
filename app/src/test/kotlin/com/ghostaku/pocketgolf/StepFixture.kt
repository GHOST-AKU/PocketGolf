package com.ghostaku.pocketgolf

import golf.StepSnapshot
import golf.StepWindow

// Synthetic daily totals are confined to test sources, never the phone build.
internal suspend fun RoundDao.syncSteps(day:Long,startMs:Long,endMs:Long,total:Long) {
    val selected=selectSteps("hc")
    importSteps(selected.revision,StepWindow(day,startMs,endMs,startMs),StepSnapshot("hc",total))
}
