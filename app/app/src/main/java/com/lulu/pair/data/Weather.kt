package com.lulu.pair.data

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class WeatherUpdate(val status: String, val expiresAt: Long = 0, val report: WeatherReport? = null) {
    fun current(now: Long) = report?.takeIf { status == "ok" && now < expiresAt }
}

@Serializable
data class WeatherReport(
    val zone: String, val observedAt: Long, val temp: Double, val feels: Double,
    val humidity: Int, val wind: Double, val code: Int, val day: Boolean,
    val hours: List<ForecastHour>,
) {
    fun upcoming(now: Long) = hours.filter { it.time > now }.take(6)

    fun needsUmbrella(now: Long): Boolean = raining(code) || upcoming(now).take(3).any {
        raining(it.code) || ((it.rain ?: 0) >= 60 && it.code !in 71..77 && it.code !in 85..86)
    }
}

@Serializable
data class ForecastHour(val time: Long, val temp: Double, val code: Int, val day: Boolean, val rain: Int? = null)

private fun raining(code: Int) = code in 51..67 || code in 80..82 || code in 95..99

// 天气和小时预报使用同一地点的时区；没有有效预报时，只用在线对方的手机时差。
fun partnerZone(offsetMinutes: Int?, report: WeatherReport?): ZoneId? {
    if (report != null) runCatching { ZoneId.of(report.zone) }.getOrNull()?.let { return it }
    return offsetMinutes?.takeIf { it in -840..840 }?.let { ZoneOffset.ofTotalSeconds(it * 60) }
}

private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
fun localClock(time: Long, zone: ZoneId): String = Instant.ofEpochMilli(time).atZone(zone).format(clock)

/** Open-Meteo 的 WMO 天气代码。 */
fun weatherLabel(code: Int, day: Boolean = true): String = when (code) {
    0 -> if (day) "☀️ 晴" else "🌙 晴"
    1 -> if (day) "🌤️ 少云" else "🌙 少云"
    2 -> if (day) "⛅ 多云" else "☁️ 多云"
    3 -> "☁️ 阴"
    45, 48 -> "🌫️ 雾"
    51, 53, 55 -> "🌦️ 毛毛雨"
    56, 57, 66, 67 -> "🌧️ 冻雨"
    61 -> "🌧️ 小雨"
    63 -> "🌧️ 中雨"
    65 -> "🌧️ 大雨"
    71 -> "🌨️ 小雪"
    73 -> "🌨️ 中雪"
    75 -> "🌨️ 大雪"
    77 -> "🌨️ 雪粒"
    80, 81, 82 -> "🌦️ 阵雨"
    85, 86 -> "🌨️ 阵雪"
    95 -> "⛈️ 雷雨"
    96, 99 -> "⛈️ 雷雨伴冰雹"
    else -> "天气未知"
}
