package com.lumina.tv.player.erika

import android.view.Surface
import com.sun.jna.IntegerType
import com.sun.jna.JNIEnv
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.PointerByReference
import java.io.Closeable
import java.io.File

/** Zero delegates to the bundled presenter's default (2 MiB). */
internal fun erikaReadAheadBytes(lowReadAhead: Boolean): Long = if (lowReadAhead) 512 * 1024L else 0L

/** Minimal, pointer-based subset of the v0.3.9 C ABI. All strings are UTF-8. */
internal object ErikaNative {
    const val OK = 0
    const val NULL_POINTER = 1
    const val INVALID_UTF8 = 2
    const val PLAYER_ERROR = 3
    const val PANIC = 4
    const val NO_EVENT = 5

    fun statusName(status: Int): String = when (status) {
        OK -> "Ok"
        NULL_POINTER -> "NullPointer"
        INVALID_UTF8 -> "InvalidUtf8"
        PLAYER_ERROR -> "PlayerError"
        PANIC -> "Panic"
        NO_EVENT -> "NoEvent"
        else -> "Unknown"
    }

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
    const val EVENT_TRACKS = 4
    const val EVENT_BUFFERING = 5
    const val EVENT_SELECTION = 10
    const val EVENT_ERROR = 9
    const val EVENT_VIDEO_DECODER = 11
    const val EVENT_AUDIO_OUTPUT = 12
    const val EVENT_ENDED = 14

    interface Api : Library {
        fun erika_presenter_create(): Pointer?
        fun erika_presenter_destroy(handle: Pointer)
        fun erika_presenter_open_with_options(handle: Pointer, uri: String, options: OpenOptions): Int
        fun erika_cold_open_cancellation_create(): Pointer?
        fun erika_cold_open_cancellation_interrupt(ticket: Pointer)
        fun erika_cold_open_cancellation_release(ticket: Pointer)
        fun erika_presenter_open_with_options_cancellable(handle: Pointer, uri: String, options: OpenOptions, ticket: Pointer): Int
        fun erika_presenter_play(handle: Pointer): Int
        fun erika_presenter_pause(handle: Pointer): Int
        fun erika_presenter_seek(handle: Pointer, positionMicros: Long): Int
        fun erika_presenter_set_playback_rate(handle: Pointer, rate: Double): Int
        fun erika_presenter_set_volume(handle: Pointer, volume: Double): Int
        fun erika_presenter_set_subtitle_scale(handle: Pointer, scale: Double): Int
        fun erika_presenter_set_subtitle_delay(handle: Pointer, delayMicros: Long): Int
        fun erika_presenter_set_subtitle_style(handle: Pointer, style: SubtitleStyle): Int
        fun erika_presenter_tracks(handle: Pointer, tracks: Pointer?, capacity: UIntPtr, count: Pointer): Int
        fun erika_track_info_free(track: TrackInfo)
        fun erika_presenter_select_audio_track(handle: Pointer, id: Long): Int
        fun erika_presenter_select_subtitle_track(handle: Pointer, id: Long): Int
        fun erika_presenter_add_external_subtitle(handle: Pointer, uri: String, id: com.sun.jna.ptr.LongByReference): Int
        fun erika_presenter_get_stats(handle: Pointer, stats: PresenterStats): Int
        fun erika_presenter_get_output_status(handle: Pointer, status: OutputStatus): Int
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
        // Optional since older bundles lack these symbols. Keep calls on the handle's owner thread.
        fun erika_presenter_get_diagnostics_json(handle: Pointer, outJson: PointerByReference): Int
        fun erika_log_read_json(limit: Int, minLevel: Int, sinceSeq: Long, outJson: PointerByReference): Int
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

    @Structure.FieldOrder("id", "kind", "source", "selected", "can_remove", "title", "language", "codec", "width", "height", "sample_rate", "channels", "pixel_format", "sample_format", "profile", "level", "bit_rate", "frame_rate_numerator", "frame_rate_denominator")
    class TrackInfo : Structure(ALIGN_GNUC) {
        @JvmField var id = 0L
        @JvmField var kind = 0
        @JvmField var source = 0
        @JvmField var selected: Byte = 0
        @JvmField var can_remove: Byte = 0
        @JvmField var title: Pointer? = null
        @JvmField var language: Pointer? = null
        @JvmField var codec: Pointer? = null
        @JvmField var width = 0
        @JvmField var height = 0
        @JvmField var sample_rate = 0
        @JvmField var channels = 0
        @JvmField var pixel_format: Pointer? = null
        @JvmField var sample_format: Pointer? = null
        @JvmField var profile: Pointer? = null
        @JvmField var level = 0
        @JvmField var bit_rate = 0L
        @JvmField var frame_rate_numerator = 0
        @JvmField var frame_rate_denominator = 0

        fun checkLayout() {
            val wide = Native.POINTER_SIZE == 8
            check(size() == if (wide) 112 else 80)
            check(fieldOffset("selected") == 16 && fieldOffset("title") == (if (wide) 24 else 20))
            check(fieldOffset("bit_rate") == if (wide) 96 else 64)
        }
    }

    @Structure.FieldOrder("font_family", "font_file_path", "primary_color_rgba", "outline_color_rgba", "font_size", "outline_width", "bold", "italic", "underline", "strike_out", "spacing", "scale_x_percent", "scale_y_percent", "border_style", "shadow_depth", "blur", "alignment", "margin_left", "margin_right", "margin_vertical", "override_mask")
    class SubtitleStyle : Structure(ALIGN_GNUC), Structure.ByValue {
        @JvmField var font_family: Pointer? = null
        @JvmField var font_file_path: Pointer? = null
        @JvmField var primary_color_rgba = 0
        @JvmField var outline_color_rgba = 0
        @JvmField var font_size = 0.0
        @JvmField var outline_width = 0.0
        @JvmField var bold: Byte = 0
        @JvmField var italic: Byte = 0
        @JvmField var underline: Byte = 0
        @JvmField var strike_out: Byte = 0
        @JvmField var spacing = 0.0
        @JvmField var scale_x_percent = 0.0
        @JvmField var scale_y_percent = 0.0
        @JvmField var border_style = 0
        @JvmField var shadow_depth = 0.0
        @JvmField var blur = 0.0
        @JvmField var alignment = 0
        @JvmField var margin_left = 0
        @JvmField var margin_right = 0
        @JvmField var margin_vertical = 0
        @JvmField var override_mask = 0

        fun checkLayout() {
            val wide = Native.POINTER_SIZE == 8
            check(size() == if (wide) 120 else 112)
            check(fieldOffset("font_size") == if (wide) 24 else 16)
            check(fieldOffset("bold") == if (wide) 40 else 32)
            check(fieldOffset("override_mask") == if (wide) 112 else 104)
        }
    }

    @Structure.FieldOrder("decoded_video_frames", "rendered_video_frames", "rendered_test_frames", "pushed_audio_frames", "overlay_frames", "danmaku_frames", "danmaku_items", "import_failures", "render_failures", "audio_failures", "software_video_frames", "hardware_video_frames", "zero_copy_video_frames", "cpu_video_frame_fallbacks", "last_render_micros", "last_render_current_micros", "audio_clock_read_frames", "audio_clock_queued_frames", "audio_clock_underflow_frames", "audio_recovery_state", "audio_last_error_code", "audio_recovery_attempts", "audio_recovery_count", "audio_recovery_failures", "direct_zero_copy_video_frames", "shared_handle_video_frames", "hdr_source_frames", "hdr10_output_frames", "sdr_tonemap_frames", "hdr10_metadata_updates", "hdr10_metadata_failures", "hdr10_output_failures", "hdr10_output_active", "video_frame_backpressure_drops")
    class PresenterStats : Structure(ALIGN_GNUC) {
        @JvmField var decoded_video_frames = 0L
        @JvmField var rendered_video_frames = 0L
        @JvmField var rendered_test_frames = 0L
        @JvmField var pushed_audio_frames = 0L
        @JvmField var overlay_frames = 0L
        @JvmField var danmaku_frames = 0L
        @JvmField var danmaku_items = 0L
        @JvmField var import_failures = 0L
        @JvmField var render_failures = 0L
        @JvmField var audio_failures = 0L
        @JvmField var software_video_frames = 0L
        @JvmField var hardware_video_frames = 0L
        @JvmField var zero_copy_video_frames = 0L
        @JvmField var cpu_video_frame_fallbacks = 0L
        @JvmField var last_render_micros = 0L
        @JvmField var last_render_current_micros = 0L
        @JvmField var audio_clock_read_frames = 0L
        @JvmField var audio_clock_queued_frames = 0L
        @JvmField var audio_clock_underflow_frames = 0L
        @JvmField var audio_recovery_state = 0
        @JvmField var audio_last_error_code = 0
        @JvmField var audio_recovery_attempts = 0L
        @JvmField var audio_recovery_count = 0L
        @JvmField var audio_recovery_failures = 0L
        @JvmField var direct_zero_copy_video_frames = 0L
        @JvmField var shared_handle_video_frames = 0L
        @JvmField var hdr_source_frames = 0L
        @JvmField var hdr10_output_frames = 0L
        @JvmField var sdr_tonemap_frames = 0L
        @JvmField var hdr10_metadata_updates = 0L
        @JvmField var hdr10_metadata_failures = 0L
        @JvmField var hdr10_output_failures = 0L
        @JvmField var hdr10_output_active: Byte = 0
        @JvmField var video_frame_backpressure_drops = 0L

        fun checkLayout() {
            check(size() == 264 && fieldOffset("audio_recovery_state") == 152)
            check(fieldOffset("hdr10_output_active") == 248 && fieldOffset("video_frame_backpressure_drops") == 256)
        }
    }

    // v0.3.9 crates/erika_capi/include/erika.h, ErikaOutputStatus. C bool occupies one byte.
    @Structure.FieldOrder(
        "requested_mode", "active_encoding", "surface_format", "native_data_space",
        "requested_headroom", "active_headroom", "active_headroom_known", "extended_linear_active",
        "fallback_reason", "fallback_count", "data_space_failures", "headroom_updates", "extended_linear_frames",
    )
    class OutputStatus : Structure(ALIGN_GNUC) {
        @JvmField var requested_mode = 0
        @JvmField var active_encoding = 0
        @JvmField var surface_format = 0
        @JvmField var native_data_space = 0
        @JvmField var requested_headroom = 0f
        @JvmField var active_headroom = 0f
        @JvmField var active_headroom_known: Byte = 0
        @JvmField var extended_linear_active: Byte = 0
        @JvmField var fallback_reason = 0
        @JvmField var fallback_count = 0L
        @JvmField var data_space_failures = 0L
        @JvmField var headroom_updates = 0L
        @JvmField var extended_linear_frames = 0L

        fun checkLayout() {
            check(size() == 64 && fieldOffset("active_encoding") == 4)
            check(fieldOffset("active_headroom_known") == 24 && fieldOffset("fallback_reason") == 28)
            check(fieldOffset("fallback_count") == 32 && fieldOffset("extended_linear_frames") == 56)
        }
    }

    fun load(nativeLibraryDirectory: String): Api {
        check(Native.POINTER_SIZE == 4 || Native.POINTER_SIZE == 8)
        OpenOptions().checkLayout()
        Event().checkLayout()
        OutputStatus().checkLayout()
        TrackInfo().checkLayout()
        SubtitleStyle().checkLayout()
        PresenterStats().checkLayout()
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

    data class ErrorCapture(val httpStatus: Int?, val message: String)

    // A nested AVIO error can put the HTTP status beyond even the sanitized message limit.
    fun captureError(message: String) = ErrorCapture(erikaHttpStatus(message), sanitizeErikaError(message))

    /** The error slot is thread-local. Copy before any other fallible native call. */
    fun takeError(api: Api): ErrorCapture? {
        val pointer = api.erika_last_error_message() ?: return null
        return try {
            pointer.getString(0, "UTF-8").takeIf { it.isNotBlank() }?.let(::captureError)
        } finally {
            api.erika_string_free(pointer)
        }
    }

    data class JsonCapture(val status: String, val json: String? = null)

    fun diagnostics(api: Api, handle: Pointer, onStatus: (Int) -> Unit): ByteArray? {
        val output = PointerByReference()
        try {
            val status = api.erika_presenter_get_diagnostics_json(handle, output)
            onStatus(status)
            if (status != OK) return null
            val pointer = output.value ?: return null
            // NUL-terminated UTF-8 needs at most three bytes per UTF-16 code unit.
            val length = pointer.indexOf(0L, 0)
            if (length !in 1L..(3L * MAX_DIAGNOSTIC_CHARS)) return null
            return pointer.getByteArray(0L, length.toInt())
        } finally {
            output.value?.let(api::erika_string_free)
        }
    }

    // The native ring itself is bounded to 2000 entries / 512 KiB; each entry is <= 4 KiB.
    fun logs(api: Api, sinceSeq: Long, limit: Int = 32): JsonCapture = readJson(api, 160 * 1024) {
        api.erika_log_read_json(limit.coerceIn(1, 32), -1, sinceSeq, it)
    }

    private inline fun readJson(api: Api, maxChars: Int, read: (PointerByReference) -> Int): JsonCapture {
        val output = PointerByReference()
        return try {
            val status = read(output)
            if (status != OK) JsonCapture("native_status_$status")
            else output.value?.let { pointer ->
                // Native owns a NUL-terminated allocation; never read a fixed block beyond its end.
                val text = pointer.getString(0, "UTF-8")
                if (text.length > maxChars) JsonCapture("oversized") else JsonCapture("available", text)
            } ?: JsonCapture("empty")
        } catch (_: UnsatisfiedLinkError) {
            JsonCapture("symbol_unavailable")
        } catch (failure: Exception) {
            JsonCapture("read_failed:${failure.javaClass.simpleName}")
        } finally {
            output.value?.let(api::erika_string_free)
        }
    }

    /** Keeps the contiguous header array and UTF-8 buffers alive for the entire open call. */
    class OpenRequest(headers: Map<String, String>, startMicros: Long, lowReadAhead: Boolean = false) : Closeable {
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
                options.http_read_ahead_bytes = erikaReadAheadBytes(lowReadAhead)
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
