package com.ghostaku.pocketgolf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.ZoneId

internal enum class HealthState(val title:String) {
    CONNECT("连接健康步数"), LOADING("同步中…"), READY("刷新步数"), INSTALL("安装或更新 Health Connect"),
    UNAVAILABLE("设备不支持 Health Connect"), DENIED("管理步数权限"), ERROR("重新同步")
}

internal val stepRead = HealthPermission.getReadPermission(StepsRecord::class)

internal suspend fun readToday(client:HealthConnectClient, store:RoundDao):HealthState {
    if (stepRead !in client.permissionController.getGrantedPermissions()) return HealthState.CONNECT
    val now=Instant.now()
    val zone=ZoneId.systemDefault()
    val date=now.atZone(zone).toLocalDate()
    val day=date.toEpochDay()
    val old=store.wallet() ?: StepWallet()
    // Retain the first boundary across zone changes and exclude previously imported time.
    val startMs=if (old.day==day) old.startMs else maxOf(old.syncedMs,date.atStartOfDay(zone).toInstant().toEpochMilli())
    if (now.toEpochMilli()<=startMs || old.day>day) return HealthState.ERROR
    val result=client.aggregate(AggregateRequest(
        metrics=setOf(StepsRecord.COUNT_TOTAL),
        timeRangeFilter=TimeRangeFilter.between(Instant.ofEpochMilli(startMs),now)
    ))
    store.syncSteps(day,startMs,now.toEpochMilli(),result[StepsRecord.COUNT_TOTAL] ?: 0L)
    return HealthState.READY
}

internal const val healthMessage="仅在前台读取 Health Connect 的今日总步数。每步折合 0.65 米，点击前往球位才扣步。已同步的余额可跨天、跨局使用。"

class HealthPrivacyActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().verticalScroll(rememberScrollState())
                .padding(28.dp),horizontalAlignment=Alignment.Start) {
                Label("Pocket Golf",18,Accent,weight=FontWeight.Bold)
                Spacer(Modifier.height(36.dp))
                Label("步数与隐私",34,weight=FontWeight.Bold)
                listOf(healthMessage,"打开游戏、返回前台、前往新球位或手动刷新时同步。不会读取路线、心率或其他健康数据，也不会在后台计步。",
                    "本机仅保留最近一天的汇总数、同步时间、余额、扣步和球局进度。数据不会上传、出售或与其他应用共享。",
                    "可在 Health Connect 中撤销读取权限。清除 Pocket Golf 的应用数据或卸载游戏可删除本机存档和余额，不会改动健康记录。"
                ).forEach { msg ->
                    Spacer(Modifier.height(24.dp))
                    androidx.compose.foundation.text.BasicText(msg,style=androidx.compose.ui.text.TextStyle(
                        fontSize=16.sp,color=Primary))
                }
                Spacer(Modifier.height(20.dp))
                Action("返回",::finish)
            }
        }
    }
}
