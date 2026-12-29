package com.ghostaku.pocketgolf

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import golf.StepSnapshot
import golf.StepWindow
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal fun partnerSteps(activity:MainActivity):PartnerSteps=XiaomiSteps(activity)

/** For a signed partner app configured for HEALTHKIT_STEPS_READ only.
 * The service validates the grant on every request. Never add individual
 * phone and wearable observations to the daily aggregate. */
private class XiaomiSteps(private val activity:MainActivity):PartnerSteps {
    override val id="mi"
    override val name="小米运动健康"
    override val detail="需登录小米账号并同意运动健康隐私协议。只读当天步数合计。"
    override fun support()=try {
        if(activity.packageManager.getApplicationInfo("com.xiaomi.healthkit",0).enabled)
            Support.AVAILABLE else Support.UNSUPPORTED
    } catch(_:android.content.pm.PackageManager.NameNotFoundException) { Support.UNSUPPORTED }
    override fun consent():Intent=SettingController().getAuthorizationIntent(activity)
    override fun accepted(data:Intent?)=data!=null && MiAuthResult.fromIntent(data)?.isSuccess==true
    override fun settings()=Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:com.xiaomi.healthkit"))
    override suspend fun permitted()=support()==Support.AVAILABLE
    override suspend fun read(w:StepWindow):StepSnapshot?=withTimeoutOrNull(8000) {
        suspendCancellableCoroutine<StepSnapshot?> { receiver ->
            MiHealthKit.getDataController(activity)
                .readTodaySummation(listOf(DataType.DT_CONTINUOUS_STEPS_DELTA))
                .addOnSuccessListener { sets ->
                    if(receiver.isActive) receiver.resumeWith(runCatching {
                        val point=sets.singleOrNull()?.samplePoints?.singleOrNull()
                        val steps=point?.getValue(Field.FIELD_STEPS_TOTAL)?.asIntValue()
                        steps?.let { StepSnapshot(id,it.toLong(),windowed=false) }
                    })
                }.addOnFailureListener { e ->
                    if(receiver.isActive) receiver.resumeWithException(
                        if(e.message?.contains("50003")==true) SecurityException(e) else e)
                }
        }
    }
}
