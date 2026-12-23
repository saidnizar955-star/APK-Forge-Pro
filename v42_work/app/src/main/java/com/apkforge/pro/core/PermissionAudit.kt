package com.apkforge.pro.core

/** Flags permissions that expose private data or powerful abilities. A hint for review, not a verdict. */
object PermissionAudit {

    private val SENSITIVE = mapOf(
        "READ_SMS" to "يقرأ الرسائل",
        "RECEIVE_SMS" to "يستقبل الرسائل",
        "SEND_SMS" to "يبعت رسائل (ممكن تكلف فلوس)",
        "READ_CONTACTS" to "يقرأ جهات الاتصال",
        "READ_CALL_LOG" to "يقرأ سجل المكالمات",
        "CALL_PHONE" to "يتصل من غير شاشة الاتصال",
        "CAMERA" to "الكاميرا",
        "RECORD_AUDIO" to "يسجل صوت",
        "ACCESS_FINE_LOCATION" to "الموقع الدقيق",
        "ACCESS_BACKGROUND_LOCATION" to "الموقع في الخلفية",
        "SYSTEM_ALERT_WINDOW" to "يرسم فوق التطبيقات",
        "BIND_ACCESSIBILITY_SERVICE" to "خدمة إمكانية الوصول (تحكم واسع)",
        "REQUEST_INSTALL_PACKAGES" to "يطلب تثبيت تطبيقات",
        "MANAGE_EXTERNAL_STORAGE" to "يوصل لكل الملفات"
    )

    fun flagged(permissions: List<String>): List<Pair<String, String>> = permissions.distinct().mapNotNull { p ->
        val name = p.substringAfterLast('.')
        SENSITIVE[name]?.let { name to it }
    }

    fun report(permissions: List<String>): String {
        val found = flagged(permissions)
        if (found.isEmpty()) return "\n\nSensitive permissions: none of the watched list"
        return "\n\nSensitive permissions (${found.size}):\n" + found.joinToString("\n") { "! ${it.first}: ${it.second}" }
    }
}
