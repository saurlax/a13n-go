package com.saurlax.a13ngo.mobile

import android.text.InputType

// A label is evidence about a control, not proof of its effect. Require approval
// for unknown buttons, especially generic confirmations on multi-step flows.
internal object MobilePolicy {
    private val navigationLabels = setOf(
        "home", "back", "navigate up", "previous", "menu", "more options", "search", "find",
        "settings", "help", "details", "history", "favorites", "recent", "profile", "library",
        "clock", "alarm", "alarms", "timer", "stopwatch", "cities", "calendar", "today",
        "day", "week", "month", "year", "photos", "albums", "folders", "downloads", "inbox",
        "首页", "主页", "返回", "上一级", "上一页", "菜单", "更多选项", "搜索", "查找", "设置", "帮助",
        "详情", "历史记录", "收藏", "最近", "我的", "时钟", "闹钟", "计时器", "秒表", "城市", "日历",
        "今天", "日", "周", "月", "年", "照片", "相册", "文件夹", "下载内容", "收件箱",
    )
    private val sensitive = Regex(
        "pay|checkout|buy|order|transfer|delete|remove|erase|send|submit|post|publish|confirm|" +
            "password|passcode|otp|verification|secret|credit|card|account|pin_code|amount|" +
            "付|购买|下单|转账|删除|移除|清空|发送|提交|发布|确认|密码|验证码|密钥|银行卡|账号|金额",
        RegexOption.IGNORE_CASE,
    )

    fun navigation(label: String?, description: String?, id: String?): Boolean {
        val names = listOfNotNull(label, description).filter { it.isNotBlank() }
        return names.isNotEmpty() && names.all { it.trim().lowercase() in navigationLabels } &&
            !sensitive.containsMatchIn(id.orEmpty())
    }

    fun ordinaryField(label: String?, description: String?, hint: String?, id: String?, type: Int): Boolean {
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        if (variation != InputType.TYPE_TEXT_VARIATION_NORMAL &&
            variation != InputType.TYPE_TEXT_VARIATION_FILTER &&
            variation != InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE &&
            variation != InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE) return false
        return listOfNotNull(label, description, hint, id).none { sensitive.containsMatchIn(it) }
    }
}
