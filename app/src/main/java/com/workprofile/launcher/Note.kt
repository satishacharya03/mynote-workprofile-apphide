package com.workprofile.launcher

data class Note(
    val id: Long = 0,
    val title: String,
    val content: String,
    val timestamp: Long,
    val color: Int // Logic to pick random color can handle this
)
