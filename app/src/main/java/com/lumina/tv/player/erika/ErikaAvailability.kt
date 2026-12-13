package com.lumina.tv.player.erika

import android.content.Context
import com.lumina.tv.data.MediaSource
import java.io.File

/** All native/device/content eligibility belongs here, including future device gates. */
internal fun erikaUnavailableReason(context: Context, source: MediaSource?, initializationFailed: Boolean = false): String? {
    if (initializationFailed) return "Erika 初始化失败"
    if (!File(context.applicationInfo.nativeLibraryDir, "liberika_capi.so").isFile) return "Erika native 库不可用"
    val video = source?.streams?.firstOrNull { it.type == "Video" }
    val range = video?.videoRangeType.orEmpty()
    if (video?.dvProfile != null || range.contains("DOVI", true) || range.contains("DOLBY", true) || range.equals("DV", true)) {
        return "Dolby Vision 片源使用 Media3"
    }
    return null
}
