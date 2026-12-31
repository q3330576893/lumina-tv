package com.lumina.tv

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Resolve real default Android text in JVM samples without an Android Context. */
internal fun sampleString(id: Int): String {
    val name = R.string::class.java.fields.single { it.getInt(null) == id }.name
    val root = if (File("src/main").isDirectory) File(".") else File("app")
    val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(root.resolve("src/main/res/values/strings.xml"))
    val strings = document.getElementsByTagName("string")
    return (0 until strings.length).map { strings.item(it) }
        .single { it.attributes.getNamedItem("name").nodeValue == name }.textContent
}
