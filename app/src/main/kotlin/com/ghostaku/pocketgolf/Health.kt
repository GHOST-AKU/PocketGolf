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

internal const val healthMessage="仅在前台读取一个来源的步数，每步折合 0.65 米。确认前往球位或下一洞发球台才扣步，余额跨天、跨局保留。"

class HealthPrivacyActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().verticalScroll(rememberScrollState())
                .padding(28.dp),horizontalAlignment=Alignment.Start) {
                Label("Pocket Golf",18,Accent,weight=FontWeight.Bold)
                Spacer(Modifier.height(36.dp))
                Label("步数与隐私",34,weight=FontWeight.Bold)
                listOf(healthMessage,"同意后，在打开游戏、返回前台、前往新球位或手动刷新时同步。健康服务提供当日汇总，手机计步器只计算已记录起点后的差额。我们不读取路线或心率，不在后台监听。",
                    "游戏只在本机保存步数汇总、同步起点、最近读数和余额。球局保存击球结果、步行前后余额、来源和扣步数。游戏不上传、出售或分享这些记录。",
                    "可在步数页停止同步，并在系统或健康服务设置中撤销读取权限。清除游戏的应用数据或卸载可删除本机存档和余额，不会改动健康记录。"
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
