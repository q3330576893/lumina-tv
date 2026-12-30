package com.lumina.tv.data

import android.app.ActivityManager
import android.content.Context

internal fun isLowMemoryDevice(isLowRamDevice: Boolean, memoryClassMb: Int): Boolean =
    isLowRamDevice || memoryClassMb < 192

internal fun Context.isLowMemoryDevice(): Boolean {
    val manager = getSystemService(ActivityManager::class.java)
    return isLowMemoryDevice(manager?.isLowRamDevice ?: true, manager?.memoryClass ?: 0)
}
