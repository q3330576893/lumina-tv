package com.lumina.tv

import com.lumina.tv.data.*
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.buffer

internal object StrmTextChecks {
    fun run() {
        fun read(text: String, status: Int = 200, maxBytes: Int = text.toByteArray().size): Result<String> {
            val stream = object : okio.ForwardingSource(Buffer().writeUtf8(text)) {
                var readBytes = 0L
                var closed = false
                override fun read(sink: Buffer, byteCount: Long): Long =
                    super.read(sink, minOf(13L, byteCount)).also { if (it > 0) readBytes += it }
                override fun close() { closed = true; super.close() }
            }
            val reply = Response.Builder().request(Request.Builder().url("http://localhost/").build())
                .protocol(Protocol.HTTP_1_1).code(status).message("fixture").body(stream.buffer().asResponseBody()).build()
            return runCatching { reply.use { it.readStrmText() } }.also {
                check(stream.closed && stream.readBytes <= maxBytes)
            }
        }
        val client = EmbyClient("http://localhost/")
        val url = "https://example.invalid/movie"
        check(read(url).getOrThrow() == url)
        val config = read("\uFEFF#EXTVLCOPT:http-user-agent=My TV\r\n# 注释\n$url\n" +
            "#EXTVLCOPT:http-referrer=here\n#EXTHTTP:{\"X-Test\":\"yes\"}").getOrThrow()
        fun parse(name: String) = EmbyClient::class.java.getDeclaredMethod(name, String::class.java)
            .apply { isAccessible = true }.invoke(client, config)
        check(parse("extractStrmUrl") == url)
        check(parse("parseStrmOptions") == mapOf("User-Agent" to "My TV", "Referer" to "here", "X-Test" to "yes"))
        check((read("error", 403, 0).exceptionOrNull() as EmbyException).httpStatus == 403)
        check("单行" in read("集".repeat(20000), maxBytes = STRM_LINE_BYTES + 13).exceptionOrNull()?.message.orEmpty())
        check("文件" in read("$url\n" + "#x\n".repeat(50000), maxBytes = STRM_BYTES + 13).exceptionOrNull()?.message.orEmpty())
    }
}
