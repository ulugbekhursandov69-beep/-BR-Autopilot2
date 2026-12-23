package com.brautopilot.app.util

interface TimeProvider {
    fun nowMs(): Long
}

class SystemTimeProvider : TimeProvider {
    override fun nowMs(): Long = System.currentTimeMillis()
}
