package com.lulu.pair.location

internal object SharePolicy {
    // WorkManager 按调度窗口执行，不能假设相邻两次唤醒一定相隔一小时。
    fun intervalMinutes(battery: Int, charging: Boolean, hour: Int, stationary: Boolean): Int? = when {
        charging -> 60
        battery in 0..9 -> null
        battery in 10..19 || hour in 0..6 || stationary -> 120
        else -> 60
    }

    fun due(now: Long, last: Long, interval: Int): Boolean =
        last <= 0 || now < last || now - last >= (interval - 5) * 60_000L
}
