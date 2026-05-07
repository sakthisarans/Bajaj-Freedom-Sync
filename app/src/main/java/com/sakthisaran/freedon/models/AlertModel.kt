package com.sakthisaran.freedon.models

data class AlertModel(
    var name: String = "",
    var message: String = "",
    var timestamp: Long = 0,
    var type: Int = 0 // 1: SMS, 2: WhatsApp
)
