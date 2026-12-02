package com.lumina.tv

object M24Checks {
    fun run() {
        M24GridChecks.run()
        M24MpvChecks.run()
        println("M24 PASS grid safe areas and optional mpv subtitle margins")
    }
}
