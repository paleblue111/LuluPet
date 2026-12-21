package com.lulu.pair.ui

import com.lulu.pair.data.Sticker

/**
 * 内置表情目录，由 tools/app_assets/build_sticker_catalog.py 从
 * web/assets/manifest.json 生成（77 个，id / 名字 / 分组 / 拼音和原项目一致）。
 * 面板预览在 res/drawable-nodpi/sticker_<id>.webp，聊天原图在 assets/stickers/<id>.gif。
 */
object Stickers {
    val groups = listOf(
        "love" to "爱意 · 撒娇",
        "happy" to "开心 · 得意 · 加油",
        "sad" to "委屈 · 生气 · 难过",
        "wow" to "无语 · 惊讶 · 疑问",
        "daily" to "作息 · 日常",
        "reply" to "回应 · 招呼",
        "season" to "天气 · 节日",
    )
    val groupTitles: Map<String, String> = groups.toMap()

    val defaultFavorites = listOf("missyou", "hug", "kiss", "nuzzle", "flower", "night", "morning", "run")

    // 保留非正方形原图的宽高比，气泡不必等首帧解码后再重新布局。
    val aspectRatios = mapOf(
        "hug" to 510f / 400f,
        "kiss" to 486f / 340f,
        "nuzzle" to 576f / 340f,
        "flower" to 714f / 400f,
        "night" to 712f / 400f,
        "heart" to 315f / 400f,
        "shy" to 440f / 400f,
        "angry" to 520f / 400f,
        "cry" to 496f / 400f,
        "happy" to 377f / 400f,
        "dance" to 554f / 340f,
        "eat" to 656f / 400f,
        "milktea" to 598f / 340f,
        "holdhands" to 512f / 400f,
        "sleeptogether" to 236f / 400f,
        "whatsup" to 250f / 400f,
        "goodgirl" to 295f / 400f,
        "celebrate" to 656f / 400f,
        "hi" to 370f / 400f,
        "wink" to 406f / 400f,
        "mwah" to 360f / 288f,
        "mwah2" to 360f / 331f,
        "sajiao2" to 272f / 313f,
        "anwei" to 360f / 288f,
        "haha2" to 314f / 361f,
        "xiaosi" to 360f / 288f,
        "heihei2" to 314f / 361f,
        "biye" to 360f / 331f,
        "jiayou" to 266f / 306f,
        "heng2" to 360f / 414f,
        "lengzhan" to 360f / 189f,
        "xiongni" to 360f / 212f,
        "kunkun" to 360f / 288f,
        "ganfan" to 360f / 304f,
        "xiexie" to 300f / 301f,
        "huilai" to 360f / 288f,
        "facai" to 360f / 339f,
    )

    private val raw = listOf(
        T("missyou", "想你了", "love", "xiang ni le", "xnl", emptyList()),
        T("hug", "抱抱", "love", "bao bao", "bb", listOf("拥抱")),
        T("kiss", "亲亲", "love", "qin qin", "qq", emptyList()),
        T("nuzzle", "贴贴", "love", "tie tie", "tt", emptyList()),
        T("flower", "送你花", "love", "song ni hua", "snh", emptyList()),
        T("night", "晚安", "daily", "wan an", "wa", listOf("睡觉")),
        T("morning", "早安", "daily", "zao an", "za", listOf("起床")),
        T("run", "奔向你", "love", "ben xiang ni", "bxn", emptyList()),
        T("heart", "比心", "love", "bi xin", "bx", listOf("爱心")),
        T("shy", "害羞", "love", "hai xiu", "hx", emptyList()),
        T("angry", "生气", "sad", "sheng qi", "sq", emptyList()),
        T("cry", "哭哭", "sad", "ku ku", "kk", emptyList()),
        T("happy", "开心", "happy", "kai xin", "kx", emptyList()),
        T("dance", "跳舞", "happy", "tiao wu", "tw", emptyList()),
        T("eat", "吃饭啦", "daily", "chi fan la", "cfl", listOf("干饭")),
        T("milktea", "喝奶茶", "daily", "he nai cha", "hnc", emptyList()),
        T("holdhands", "牵手", "love", "qian shou", "qs", emptyList()),
        T("sleeptogether", "一起睡", "love", "yi qi shui", "yqs", emptyList()),
        T("whatsup", "在干嘛", "wow", "zai gan ma", "zgm", emptyList()),
        T("goodgirl", "乖乖", "love", "guai guai", "gg", emptyList()),
        T("celebrate", "撒花", "happy", "sa hua", "sh", emptyList()),
        T("bleh", "略略略", "happy", "lue lue lue", "lll", listOf("lvelvelve")),
        T("hi", "你好呀", "reply", "ni hao ya", "nhy", emptyList()),
        T("wink", "放电", "love", "fang dian", "fd", emptyList()),
        T("mwah", "么么哒", "love", "me me da", "mmd", emptyList()),
        T("mwah2", "么么哒", "love", "me me da", "mmd", emptyList()),
        T("sajiao", "撒娇", "love", "sa jiao", "sj", emptyList()),
        T("sajiao2", "撒娇", "love", "sa jiao", "sj", emptyList()),
        T("baituo", "拜托啦", "love", "bai tuo la", "btl", emptyList()),
        T("xindong", "心动", "love", "xin dong", "xd", emptyList()),
        T("aini", "爱你", "love", "ai ni", "an", emptyList()),
        T("xingfu", "好幸福", "love", "hao xing fu", "hxf", emptyList()),
        T("anwei", "安慰", "love", "an wei", "aw", emptyList()),
        T("haha", "哈哈哈", "happy", "ha ha ha", "hhh", emptyList()),
        T("haha2", "哈哈哈", "happy", "ha ha ha", "hhh", emptyList()),
        T("xiaosi", "笑死", "happy", "xiao si", "xs", emptyList()),
        T("heihei", "嘿嘿", "happy", "hei hei", "hh", emptyList()),
        T("heihei2", "嘿嘿", "happy", "hei hei", "hh", emptyList()),
        T("biye", "比耶", "happy", "bi ye", "by", emptyList()),
        T("ye", "耶", "happy", "ye", "y", emptyList()),
        T("deyi", "得意", "happy", "de yi", "dy", emptyList()),
        T("jiayou", "加油", "happy", "jia you", "jy", emptyList()),
        T("chongya", "冲鸭", "happy", "chong ya", "cy", emptyList()),
        T("weiqu", "委屈", "sad", "wei qu", "wq", emptyList()),
        T("heng", "哼", "sad", "heng", "h", emptyList()),
        T("heng2", "哼", "sad", "heng", "h", emptyList()),
        T("lengzhan", "冷战", "sad", "leng zhan", "lz", emptyList()),
        T("xinsui", "心碎", "sad", "xin sui", "xs", emptyList()),
        T("xiongni", "凶你哦", "sad", "xiong ni o", "xno", emptyList()),
        T("wuyu", "无语", "wow", "wu yu", "wy", emptyList()),
        T("wow", "哇", "wow", "wa", "w", emptyList()),
        T("xiasi", "吓死", "wow", "xia si", "xs", emptyList()),
        T("ah", "啊？", "wow", "a", "a", emptyList()),
        T("chigua", "吃瓜", "wow", "chi gua", "cg", emptyList()),
        T("kunle", "困了", "daily", "kun le", "kl", listOf("睡觉")),
        T("kunkun", "困困", "daily", "kun kun", "kk", emptyList()),
        T("wanan", "晚安", "daily", "wan an", "wa", listOf("睡觉")),
        T("ganfan", "干饭", "daily", "gan fan", "gf", listOf("吃饭")),
        T("e", "饿了", "daily", "e le", "el", emptyList()),
        T("shangban", "上班中", "daily", "shang ban zhong", "sbz", emptyList()),
        T("xiaban", "下班啦", "daily", "xia ban la", "xbl", emptyList()),
        T("daojia", "到家啦", "daily", "dao jia la", "djl", emptyList()),
        T("leitan", "累瘫", "daily", "lei tan", "lt", emptyList()),
        T("aqi", "阿嚏", "daily", "a ti", "at", emptyList()),
        T("haode", "好的", "reply", "hao de", "hd", listOf("ok")),
        T("shoudao", "收到", "reply", "shou dao", "sd", listOf("ok")),
        T("duibuqi", "对不起", "reply", "dui bu qi", "dbq", listOf("抱歉", "道歉")),
        T("buma", "不嘛", "reply", "bu ma", "bm", emptyList()),
        T("xiexie", "谢谢", "reply", "xie xie", "xx", listOf("感谢")),
        T("dengni", "等你", "reply", "deng ni", "dn", emptyList()),
        T("baibai", "拜拜", "reply", "bai bai", "bb", emptyList()),
        T("huilai", "我回来啦", "reply", "wo hui lai la", "whll", emptyList()),
        T("wowowo", "我我我", "reply", "wo wo wo", "www", emptyList()),
        T("xiayu", "下雨了", "season", "xia yu le", "xyl", emptyList()),
        T("haore", "好热", "season", "hao re", "hr", emptyList()),
        T("facai", "发财", "season", "fa cai", "fc", listOf("新年", "过年")),
        T("shengdan", "圣诞快乐", "season", "sheng dan kuai le", "sdkl", listOf("christmas")),
    )

    val all: List<Sticker> = raw.map {
        Sticker(it.id, it.label, it.group, it.pinyin, it.initials, it.keywords)
    }

    val byId: Map<String, Sticker> = all.associateBy { it.id }

    fun label(id: String?): String = id?.let { byId[it]?.label } ?: "表情"
}

private class T(
    val id: String,
    val label: String,
    val group: String,
    val pinyin: String,
    val initials: String,
    val keywords: List<String> = emptyList(),
)
