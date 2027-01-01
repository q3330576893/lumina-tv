package com.lumina.tv

import java.io.File
import java.lang.reflect.InvocationTargetException

/** Only inventory entries explicitly audited as pure may use this process. */
object SharedOfflineChecks {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size >= 3 && args.size % 2 == 1)
        val suites = args.drop(1).chunked(2).map { (id, className) ->
            id to {
                try {
                    Class.forName(className).getMethod("main", Array<String>::class.java)
                        .invoke(null, emptyArray<String>() as Any)
                } catch (error: InvocationTargetException) {
                    throw error.targetException
                }
                Unit
            }
        }
        val seed = System.getProperty("offline.shuffleSeed")?.toInt()
        OfflineSuiteRunner.run(if (seed == null) suites else suites.shuffled(kotlin.random.Random(seed)), File(args[0]))
    }
}
