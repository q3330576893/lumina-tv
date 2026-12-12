package com.lumina.tv.player.erika

import android.view.Surface
import com.sun.jna.IntegerType
import com.sun.jna.JNIEnv
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import java.io.Closeable
import java.io.File

/** Minimal, pointer-based subset of the v0.3.9 C ABI. All strings are UTF-8. */
internal object ErikaNative {
    const val OK = 0
    const val NO_EVENT = 5
    const val ANDROID_NATIVE_WINDOW = 7

    const val STATE_IDLE = 0
    const val STATE_OPENING = 1
    const val STATE_READY = 2
    const val STATE_PLAYING = 3
    const val STATE_PAUSED = 4
    const val STATE_STOPPED = 5
    const val STATE_CLOSED = 6
    const val STATE_ERROR = 7

    const val EVENT_STATE = 1
    const val EVENT_DURATION = 2
    const val EVENT_POSITION = 3
    const val EVENT_ERROR = 9
    const val EVENT_ENDED = 14

    interface Api : Library {
        fun erika_presenter_create(): Pointer?
        fun erika_presenter_destroy(handle: Pointer)
        fun erika_presenter_open_with_options(handle: Pointer, uri: String, options: OpenOptions): Int
        fun erika_presenter_play(handle: Pointer): Int
        fun erika_presenter_pause(handle: Pointer): Int
        fun erika_presenter_seek(handle: Pointer, positionMicros: Long): Int
        fun erika_presenter_attach_wgpu_surface(
            handle: Pointer,
            kind: Int,
            rawWindow: Long,
            rawDisplay: Long,
            width: Int,
            height: Int,
            scale: Double,
        ): Int
        fun erika_presenter_resize_surface(handle: Pointer, width: Int, height: Int, scale: Double): Int
        fun erika_presenter_detach_surface(handle: Pointer): Int
        fun erika_presenter_render_tick(handle: Pointer, timeSeconds: Double, outStats: Pointer?): Int
        fun erika_presenter_audio_only_tick(handle: Pointer, outStats: Pointer?): Int
        fun erika_presenter_poll_event(handle: Pointer, outEvent: Event): Int
        fun erika_last_error_message(): Pointer?
        fun erika_string_free(value: Pointer)
    }

    /** Only libandroid accepts Java object arguments; the Erika ABI never does. */
    interface AndroidApi : Library {
        fun ANativeWindow_fromSurface(env: JNIEnv, surface: Surface): Pointer?
        fun ANativeWindow_getWidth(window: Pointer): Int
        fun ANativeWindow_getHeight(window: Pointer): Int
        fun ANativeWindow_release(window: Pointer)
    }

    class UIntPtr(value: Long = 0) : IntegerType(Native.POINTER_SIZE, value, true) {
        override fun toByte(): Byte = toLong().toByte()
        override fun toShort(): Short = toLong().toShort()
    }

    @Structure.FieldOrder("name", "value")
    class HttpHeader : Structure {
        @JvmField var name: Pointer? = null
        @JvmField var value: Pointer? = null

        constructor() : super(ALIGN_GNUC)
        constructor(pointer: Pointer) : super(pointer, ALIGN_GNUC)
    }

    @Structure.FieldOrder(
        "headers", "header_count", "http_read_ahead_bytes", "http_back_buffer_bytes",
        "start_position_micros", "reserved",
    )
    class OpenOptions : Structure(ALIGN_GNUC) {
        @JvmField var headers: Pointer? = null
        @JvmField var header_count = UIntPtr()
        @JvmField var http_read_ahead_bytes = 0L
        @JvmField var http_back_buffer_bytes = 0L
        @JvmField var start_position_micros = 0L
        @JvmField var reserved = LongArray(1)

        fun checkLayout() {
            val prefix = 2 * Native.POINTER_SIZE
            check(size() == prefix + 32 && fieldOffset("header_count") == Native.POINTER_SIZE)
            check(fieldOffset("http_read_ahead_bytes") == prefix)
            check(fieldOffset("start_position_micros") == prefix + 16)
            check(fieldOffset("reserved") == prefix + 24)
        }
    }

    @Structure.FieldOrder("width", "height", "primaries", "transfer")
    class VideoParams : Structure(ALIGN_GNUC) {
        @JvmField var width = 0
        @JvmField var height = 0
        @JvmField var primaries = 0
        @JvmField var transfer = 0
    }

    @Structure.FieldOrder("video", "audio", "subtitle")
    class TrackCounts : Structure(ALIGN_GNUC) {
        @JvmField var video = 0
        @JvmField var audio = 0
        @JvmField var subtitle = 0
    }

    @Structure.FieldOrder("kind", "status", "state", "duration_micros", "position_micros", "buffering", "video", "tracks")
    class Event : Structure(ALIGN_GNUC) {
        @JvmField var kind = 0
        @JvmField var status = 0
        @JvmField var state = 0
        @JvmField var duration_micros = 0L
        @JvmField var position_micros = 0L
        // C bool is one byte. JNA's default Java Boolean mapping is four bytes.
        @JvmField var buffering: Byte = 0
        @JvmField var video = VideoParams()
        @JvmField var tracks = TrackCounts()

        fun checkLayout() {
            check(size() == 64 && fieldOffset("duration_micros") == 16)
            check(fieldOffset("position_micros") == 24 && fieldOffset("buffering") == 32)
            check(fieldOffset("video") == 36 && fieldOffset("tracks") == 52)
        }
    }

    fun load(nativeLibraryDirectory: String): Api {
        check(Native.POINTER_SIZE == 4 || Native.POINTER_SIZE == 8)
        OpenOptions().checkLayout()
        Event().checkLayout()
        check(HttpHeader().size() == 2 * Native.POINTER_SIZE)

        val path = File(nativeLibraryDirectory, "liberika_capi.so").absolutePath
        // JNA uses dlopen, which alone does not execute the bundled JNI_OnLoad.
        System.load(path)
        val options = mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")
        return try {
            Native.load("liberika_capi", Api::class.java, options)
        } catch (aliasFailure: UnsatisfiedLinkError) {
            // Android's mapLibraryName may turn the requested alias into libliberika_capi.so.
            try {
                Native.load(path, Api::class.java, options)
            } catch (pathFailure: UnsatisfiedLinkError) {
                pathFailure.addSuppressed(aliasFailure)
                throw pathFailure
            }
        }
    }

    fun loadAndroid(): AndroidApi = Native.load(
        "android",
        AndroidApi::class.java,
        mapOf(Library.OPTION_ALLOW_OBJECTS to true),
    )

    /** The error slot is thread-local. Copy before any other fallible native call. */
    fun takeError(api: Api, fallback: String): String {
        val pointer = api.erika_last_error_message() ?: return fallback
        return try {
            pointer.getString(0, "UTF-8").takeIf { it.isNotBlank() } ?: fallback
        } finally {
            api.erika_string_free(pointer)
        }
    }

    /** Keeps the contiguous header array and UTF-8 buffers alive for the entire open call. */
    class OpenRequest(headers: Map<String, String>, startMicros: Long) : Closeable {
        private val allocations = mutableListOf<Memory>()
        val options = OpenOptions()

        init {
            try {
                if (headers.isNotEmpty()) {
                    val stride = HttpHeader().size().toLong()
                    val table = allocate(stride * headers.size)
                    headers.entries.forEachIndexed { index, entry ->
                        HttpHeader(table.share(index * stride)).apply {
                            name = utf8(entry.key)
                            value = utf8(entry.value)
                            write()
                        }
                    }
                    options.headers = table
                    options.header_count = UIntPtr(headers.size.toLong())
                }
                options.start_position_micros = startMicros
                options.write()
            } catch (failure: Exception) {
                close()
                throw failure
            }
        }

        private fun allocate(bytes: Long): Memory = Memory(bytes).also(allocations::add)

        private fun utf8(value: String): Memory {
            val bytes = value.toByteArray(Charsets.UTF_8)
            return allocate(bytes.size.toLong() + 1).apply {
                write(0, bytes, 0, bytes.size)
                setByte(bytes.size.toLong(), 0.toByte())
            }
        }

        override fun close() {
            allocations.asReversed().forEach { it.close() }
            allocations.clear()
        }
    }
}
