package com.sakthisaran.freedon.models

data class MissedCallModel(
    var name: String = "",
    var number: String = "",
    var timestamp: Long = 0,
    var count: Int = 0
)
