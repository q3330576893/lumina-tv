package com.lumina.tv

import com.lumina.tv.data.PlaybackStartIntent
import com.lumina.tv.data.playbackInfoPositionTicks
import org.json.JSONObject

internal object ResumePositionChecks {
    fun run() {
        fun source(ticks: Long) = JSONObject().put("UserData", JSONObject().put("PlaybackPositionTicks", ticks))
        val info = JSONObject().put("UserData", JSONObject()).put("Item", source(20_000))
        fun position(intent: PlaybackStartIntent = PlaybackStartIntent.Resume, fallback: JSONObject? = source(30_000)) =
            intent.positionMs(99, playbackInfoPositionTicks(info, fallback)?.div(10_000))

        check(position() == 2L)
        info.getJSONObject("Item").getJSONObject("UserData").put("PlaybackPositionTicks", -1)
        check(position() == 3L)
        info.getJSONObject("UserData").put("PlaybackPositionTicks", 0)
        check(position() == 0L)
        info.getJSONObject("UserData").put("PlaybackPositionTicks", "invalid")
        info.remove("Item")
        check(position(fallback = JSONObject()) == 99L)
        check(position(PlaybackStartIntent.FromStart) == 0L)
        check(position(PlaybackStartIntent.Restore(77)) == 77L)
    }
}
