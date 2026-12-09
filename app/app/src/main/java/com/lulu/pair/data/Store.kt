package com.lulu.pair.data

import android.content.Context

/**
 * 本机设置和配对信息。两个人的 App，用 SharedPreferences 足够了，
 * 不引入 DataStore（多一个依赖）也不用 SQLite（历史消息在服务器上）。
 */
class Store(context: Context) {
    private val sp = context.getSharedPreferences("lulu", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = sp.getString("serverUrl", "") ?: ""
        set(v) = sp.edit().putString("serverUrl", v.trim().trimEnd('/')).apply()

    var pairCode: String
        get() = sp.getString("pairCode", "") ?: ""
        set(v) = sp.edit().putString("pairCode", v.trim().uppercase()).apply()

    var seat: Seat
        get() = Seat.from(sp.getString("seat", null)) ?: Seat.LULU
        set(v) = sp.edit().putString("seat", v.wire).apply()

    var aiEnabled: Boolean
        get() = sp.getBoolean("aiEnabled", true)
        set(v) = sp.edit().putBoolean("aiEnabled", v).apply()

    var sound: Boolean
        get() = sp.getBoolean("sound", true)
        set(v) = sp.edit().putBoolean("sound", v).apply()

    var vibrate: Boolean
        get() = sp.getBoolean("vibrate", true)
        set(v) = sp.edit().putBoolean("vibrate", v).apply()

    var readReceipt: Boolean
        get() = sp.getBoolean("readReceipt", true)
        set(v) = sp.edit().putBoolean("readReceipt", v).apply()

    var quietHours: String
        get() = sp.getString("quietHours", "23:00 – 08:00") ?: "23:00 – 08:00"
        set(v) = sp.edit().putString("quietHours", v).apply()

    /** 快捷栏 8 格；第一次用时由调用方给默认值。 */
    var quickBar: List<String>
        get() = (sp.getString("quickBar", null) ?: "").split(",").filter { it.isNotBlank() }
        set(v) = sp.edit().putString("quickBar", v.take(8).joinToString(",")).apply()

    val paired: Boolean get() = serverUrl.isNotBlank() && pairCode.length == 24

    fun prefs(): Prefs = Prefs(
        serverUrl = serverUrl,
        pairCode = pairCode,
        seat = seat,
        aiEnabled = aiEnabled,
        sound = sound,
        vibrate = vibrate,
        readReceipt = readReceipt,
        quietHours = quietHours,
        quickBar = quickBar,
    )

    fun clearPairing() {
        sp.edit().remove("serverUrl").remove("pairCode").remove("seat").apply()
    }
}
