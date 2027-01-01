package com.lumina.tv

import java.io.DataInputStream
import java.io.File

/** Compare ART profile descriptors with the compiled JVM method table, including Compose lowering. */
object BaselineProfileChecks {
    private fun methods(owner: String): Set<String> {
        val stream = checkNotNull(javaClass.classLoader.getResourceAsStream("$owner.class")) { "Missing compiled class $owner" }
        return DataInputStream(stream).use { input ->
            check(input.readInt() == 0xCAFEBABE.toInt())
            input.readUnsignedShort(); input.readUnsignedShort()
            val strings = arrayOfNulls<String>(input.readUnsignedShort())
            var index = 1
            while (index < strings.size) {
                when (val tag = input.readUnsignedByte()) {
                    1 -> strings[index] = input.readUTF()
                    3, 4, 9, 10, 11, 12, 17, 18 -> input.skipNBytes(4)
                    5, 6 -> { input.skipNBytes(8); index++ }
                    7, 8, 16, 19, 20 -> input.skipNBytes(2)
                    15 -> input.skipNBytes(3)
                    else -> error("Unknown class constant tag $tag")
                }
                index++
            }
            fun attributes() {
                repeat(input.readUnsignedShort()) {
                    input.readUnsignedShort()
                    input.skipNBytes(input.readInt().toLong() and 0xffffffffL)
                }
            }
            input.skipNBytes(6)
            input.skipNBytes(input.readUnsignedShort() * 2L)
            repeat(input.readUnsignedShort()) { input.skipNBytes(6); attributes() }
            buildSet {
                repeat(input.readUnsignedShort()) {
                    input.readUnsignedShort()
                    val name = strings[input.readUnsignedShort()]
                    val descriptor = strings[input.readUnsignedShort()]
                    add("$name$descriptor")
                    attributes()
                }
            }
        }
    }

    fun run() {
        val root = if (File("src/main").isDirectory) File(".") else File("app")
        val rows = root.resolve("src/main/baseline-prof.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        val failures = mutableListOf<String>()
        rows.forEach { rule ->
            val owner = rule.substringAfter('L').substringBefore(';')
            val signature = rule.substringAfter("->")
            val actual = methods(owner)
            if (signature !in actual) {
                val name = signature.substringBefore('(')
                failures += "$owner->$signature; compiled candidates=${actual.filter { it.substringBefore('(') == name }}"
            }
            check(signature + "invalid" !in actual) // A changed descriptor is never accepted by name alone.
        }
        check(failures.isEmpty()) { "Stale baseline rules:\n" + failures.joinToString("\n") }
        println("R-C75 PASS: ${rows.size} baseline rules match compiled classes and method descriptors")
    }
}
