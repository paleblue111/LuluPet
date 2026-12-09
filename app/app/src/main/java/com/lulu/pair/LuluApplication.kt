package com.lulu.pair

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

/**
 * 全局 Application：只做一件事——建一个通知渠道。
 * 没做常驻前台服务：两个人用的小工具，杀后台就杀后台，重开补收就行。
 */
class LuluApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_MESSAGES, "新消息", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "TA 发来的消息和提醒"
                }
            )
        }
    }

    companion object {
        const val CHANNEL_MESSAGES = "messages"
    }
}
