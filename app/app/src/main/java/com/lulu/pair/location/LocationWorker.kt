package com.lulu.pair.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.BatteryManager
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.lulu.pair.data.LocationPoint
import com.lulu.pair.data.Message
import com.lulu.pair.data.MsgKind
import com.lulu.pair.data.Store
import com.lulu.pair.data.Wire
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToInt

class LocationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val prefs = AutoShare.prefs(context)
    private val store = Store(context)

    private fun active() = !isStopped && prefs.getString("id", null) == id.toString() && store.paired

    private fun finish(status: String): Result {
        synchronized(AutoShare) {
            if (active()) prefs.edit().putString("status", status).apply()
        }
        // 本轮失败也不重试，不缓存待发送的坐标。
        return Result.success()
    }

    override suspend fun doWork(): Result {
        if (!active()) return Result.success()
        if (!AutoShare.permitted(applicationContext)) return finish("已暂停，请允许始终访问位置")
        val battery = applicationContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val interval = SharePolicy.intervalMinutes(
            battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY), battery.isCharging,
            LocalTime.now().hour, prefs.getInt("stable", 0) >= 2,
        ) ?: return finish("电量不足 10%，已暂停")
        if (!SharePolicy.due(System.currentTimeMillis(), prefs.getLong("last", 0), interval)) {
            return finish("省电中，约每 $interval 分钟更新")
        }
        val fix = try {
            withTimeoutOrNull(12_000L) { networkFix() }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null // 部分设备没有网络定位提供方
        } ?: return finish("未取得近期网络位置，本次跳过")

        val point = LocationPoint(fix.latitude, fix.longitude, fix.accuracy, fix.time,
            weather = prefs.getBoolean("weather", false))
        val msg = Message(from = store.seat.wire, kind = MsgKind.LOCATION, ts = fix.time, location = point)
        val body = buildJsonObject {
            put("seat", msg.from)
            put("msg", Wire.outgoing(msg))
        }
        val request = try {
            Request.Builder().url("${store.serverUrl}/location")
                .header("Authorization", "Bearer ${store.pairCode}")
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        } catch (_: IllegalArgumentException) {
            return finish("请检查服务器地址")
        }
        when (post(request)) {
            200 -> Unit
            404 -> return finish("请更新服务器以支持自动位置")
            else -> return finish("本次未确认送达，请检查网络和服务器")
        }
        synchronized(AutoShare) {
            if (active()) {
                // 仅保留上次约 1 公里网格，连续三次同格才降频。
                val cell = "${(point.lat * 100).roundToInt()}:${(point.lon * 100).roundToInt()}"
                val stable = if (cell == prefs.getString("cell", null)) prefs.getInt("stable", 0) + 1 else 0
                prefs.edit().putString("cell", cell).putInt("stable", stable)
                    .putLong("last", System.currentTimeMillis()).remove("status").apply()
            }
        }
        return Result.success()
    }

    @SuppressLint("MissingPermission")
    private suspend fun networkFix(): Location? {
        val manager = applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val provider = LocationManager.NETWORK_PROVIDER
        if (!manager.isProviderEnabled(provider)) return null
        fun recent(fix: Location): Boolean {
            val age = SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos
            return age in 0L..300_000_000_000L && fix.hasAccuracy() && fix.accuracy in 0f..100000f
        }
        manager.getLastKnownLocation(provider)?.takeIf(::recent)?.let { return it }
        return suspendCancellableCoroutine { cont ->
            val signal = CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(
                manager, provider, signal, ContextCompat.getMainExecutor(applicationContext),
            ) { cont.resume(it?.takeIf(::recent)) }
        }
    }

    private suspend fun post(request: Request): Int = suspendCancellableCoroutine { cont ->
        synchronized(AutoShare) {
            // 取位置期间可能已关闭、解除配对或重新开启，旧任务不能借用新授权。
            if (!active() || !AutoShare.permitted(applicationContext)) {
                cont.resume(0)
                return@synchronized
            }
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = cont.resume(0)
                override fun onResponse(call: Call, response: Response) {
                    response.use { cont.resume(it.code) }
                }
            })
        }
    }

    private companion object {
        val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false).retryOnConnectionFailure(false).build()
    }
}
