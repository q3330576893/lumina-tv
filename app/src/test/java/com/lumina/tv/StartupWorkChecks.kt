package com.lumina.tv

import com.lumina.tv.data.B2MemoryPrefs
import com.lumina.tv.data.Prefs
import java.io.File

internal object StartupWorkChecks {
    fun run() {
        val disk = B2MemoryPrefs()
        check(!Prefs.readBootLaunch(disk.sp) && disk.commitAttempts == 0)
        disk.values["boot_launch"] = true
        check(Prefs.readBootLaunch(disk.sp) && disk.commitAttempts == 0)
        val prefs = Prefs(disk.sp, secretLog = {})
        prefs.bootLaunch = false
        check(!Prefs.readBootLaunch(disk.sp))

        val root = File("src/main/java/com/lumina/tv")
        val receiver = root.resolve("BootReceiver.kt").readText()
        check("AppRuntime.init(" !in receiver && "SecureStore" !in receiver)
        check(receiver.indexOf("!Prefs.bootLaunchEnabled(context)") in 0 until receiver.indexOf("capability(context)"))
        val activity = root.resolve("MainActivity.kt").readText()
        check("AppRuntime.init(this@MainActivity)" in activity && "delay(250)" in activity)
        val source = root.resolve("ui/screens/player/PlayerControllerSource.kt").readText()
        val monitor = "StartupMainMonitor(startup)"
        val erikaBranch = source.indexOf("if (activeEngine == \"erika\") {", source.indexOf("startup.selected(selectedEngine)"))
        check(source.indexOf(monitor) in erikaBranch until source.indexOf("openErika(target, generation, startup)"))
        val sampler = root.resolve("player/erika/StartupMainMonitor.kt").readText()
        check(sampler.indexOf("if (!traceLooper) return") in 0 until sampler.indexOf("main.setMessageLogging(printer)"))
    }
}
