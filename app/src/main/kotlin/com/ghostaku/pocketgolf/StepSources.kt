package com.ghostaku.pocketgolf

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import golf.StepKind
import golf.StepSnapshot
import golf.StepWindow
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal enum class Support { AVAILABLE, UPDATE, UNSUPPORTED }

internal interface StepSource {
    val id:String
    val name:String
    val detail:String
    fun support():Support
    suspend fun permitted():Boolean
    fun authorize(sync:StepSync)
    fun settings():Intent
    /** A missing aggregate / timeout is different from a measured zero. */
    suspend fun read(w:StepWindow):StepSnapshot?
}

internal val stepRead = HealthPermission.getReadPermission(StepsRecord::class)

internal class ConnectSteps(private val context:Context):StepSource {
    override val id="hc"
    override val name="Health Connect"
    override val detail="读取今天的步数总计。请先让运动应用向 Health Connect 写入步数。"
    override fun support()=when(HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> Support.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Support.UPDATE
        else -> Support.UNSUPPORTED
    }
    private val client by lazy { HealthConnectClient.getOrCreate(context) }
    override suspend fun permitted()=stepRead in client.permissionController.getGrantedPermissions()
    override fun authorize(sync:StepSync)=sync.requestConnect()
    override fun settings()=Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
    override suspend fun read(w:StepWindow):StepSnapshot?=withContext(Dispatchers.IO) {
        val result=client.aggregate(AggregateRequest(
            metrics=setOf(StepsRecord.COUNT_TOTAL),
            timeRangeFilter=TimeRangeFilter.between(Instant.ofEpochMilli(w.startMs),Instant.ofEpochMilli(w.endMs))
        ))
        result[StepsRecord.COUNT_TOTAL]?.let { StepSnapshot(id,it) }
    }
}

internal class PhoneSteps(private val context:Context):StepSource {
    override val id="phone"
    override val name="手机计步器"
    override val detail="只读本机计步器。首次、换日和重启后先记起点，无法补领之前的步数。系统停计的时段可能漏记。"
    private val manager by lazy { context.getSystemService(SensorManager::class.java) }
    private val sensor get()=manager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    override fun support()=if(sensor!=null) Support.AVAILABLE else Support.UNSUPPORTED
    override suspend fun permitted()=Build.VERSION.SDK_INT<29 ||
        context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)==PackageManager.PERMISSION_GRANTED
    override fun authorize(sync:StepSync)=sync.requestMotion()
    override fun settings()=Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+context.packageName))
    override suspend fun read(w:StepWindow):StepSnapshot? {
        val counter=sensor ?: return null
        val service=manager ?: return null
        val boot=Settings.Global.getInt(context.contentResolver,Settings.Global.BOOT_COUNT,-1)
        if(boot<0) return null
        // The listener lives for one event only. Pausing cancels the coroutine and
        // unregisters even if this device never delivers an initial reading.
        return withTimeoutOrNull(5500) {
            var listener:SensorEventListener?=null
            try {
                suspendCancellableCoroutine<StepSnapshot?> { continuation ->
                    val once=object:SensorEventListener {
                        override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int)=Unit
                        override fun onSensorChanged(event:SensorEvent) {
                            if(!continuation.isActive) return
                            val n=event.values.firstOrNull()
                            continuation.resume(if(n==null || !n.isFinite() || n<0) null else
                                StepSnapshot(id,n.toLong(),StepKind.COUNTER,boot))
                        }
                    }
                    listener=once
                    if(!service.registerListener(once,counter,SensorManager.SENSOR_DELAY_NORMAL))
                        continuation.resume(null)
                }
            } finally { listener?.let { service.unregisterListener(it) } }
        }
    }
}

/** OEM variants implement their own first-party consent sheet. No credentials
 * or partner SDK are loaded by the ordinary offline build. */
internal interface PartnerSteps:StepSource {
    fun consent():Intent
    fun accepted(data:Intent?):Boolean
    override fun authorize(sync:StepSync)=sync.requestPartner(consent())
}
