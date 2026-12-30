package com.lumina.tv.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioProfile
import android.media.MediaCodecList
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

data class AudioProfileInfo(
    val maxChannels: Int,
    val channelMasks: Set<Int>,
    val sampleRates: Set<Int>,
)

data class AudioProbeEvidence(
    val api: String,
    val input: String,
    val rawResult: String,
    val state: String,
) {
    fun json(): JSONObject = JSONObject()
        .put("api", api).put("input", JSONObject(input)).put("rawResult", JSONObject(rawResult)).put("state", state)
}

data class AudioCapabilities(val profiles: Map<Int, List<AudioProfileInfo>>, val probe: AudioProbeEvidence? = null)
typealias AudioCaps = AudioCapabilities

enum class AudioSupport { PASSTHROUGH, DECODE_ONLY, UNSUPPORTED }

data class AudioCapabilitySummary(
    val codecs: Map<Int, AudioSupport>,
    val maxChannels: Int,
)

/** Platform decoder availability is process-wide. Route profiles must never enter this cache. */
internal class AudioDecoderCache(private val enumerate: () -> Set<String>) {
    private data class Key(val enc: Int, val channels: Int, val rate: Int, val mime: String)
    private val answers = LinkedHashMap<Key, Boolean>()
    private val types by lazy { enumerate().mapTo(hashSetOf()) { it.lowercase() } }

    @Synchronized fun supports(enc: Int, channels: Int, rate: Int, mime: String): Boolean {
        val key = Key(enc, channels, rate, mime.lowercase())
        answers[key]?.let { return it }
        // A failed platform query is retryable, unlike a known unsupported MIME.
        val supported = runCatching { key.mime in types }.getOrElse { return false }
        if (answers.size >= 128) answers.remove(answers.keys.first())
        answers[key] = supported
        return supported
    }
}

object AudioCodecMatrix {
    private val decoders = AudioDecoderCache {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.asSequence()
            .filterNot { it.isEncoder }.flatMap { it.supportedTypes.asSequence() }.toSet()
    }

    val PASSTHROUGH_ENCODINGS: Set<Int> = setOf(5, 6, 7, 8, 14, 17, 18, 30)

    fun currentAudioSupport(caps: AudioCaps): AudioCapabilitySummary {
        val codecs = PASSTHROUGH_ENCODINGS.associateWith { encoding ->
            val selectedEncoding = fallback(encoding, caps)
            if (selectedEncoding != 0 && !caps.profiles[selectedEncoding].isNullOrEmpty()) {
                AudioSupport.PASSTHROUGH
            } else {
                AudioSupport.UNSUPPORTED
            }
        }
        val maxChannels = caps.profiles.values.asSequence().flatten()
            .maxOfOrNull { it.maxChannels }
            ?.coerceAtLeast(2)
            ?: 2
        return AudioCapabilitySummary(codecs, maxChannels)
    }

    fun encoding(mime: String?, codecs: String?): Int {
        val normalizedMime = mime.orEmpty().substringBefore(';').trim().lowercase()
        val normalizedCodecs = codecs.orEmpty().lowercase()
        return when (normalizedMime) {
            "audio/ac3" -> 5
            "audio/eac3" -> 6
            "audio/eac3-joc" -> 18
            "audio/vnd.dts" -> 7
            "audio/vnd.dts.hd" -> if (mime.orEmpty().contains("profile=lbr", true)) 8 else 8
            "audio/vnd.dts.uhd" -> if (mime.orEmpty().contains("profile=p2", true)) 30 else 0
            "audio/true-hd" -> 14
            "audio/ac4" -> 17
            "audio/mpeg" -> 9
            "audio/opus" -> 20
            "audio/mp4a-latm" -> when {
                normalizedCodecs.contains(".40.29") -> AudioFormat.ENCODING_AAC_HE_V2
                normalizedCodecs.contains(".40.5") -> AudioFormat.ENCODING_AAC_HE_V1
                normalizedCodecs.contains(".40.39") -> AudioFormat.ENCODING_AAC_ELD
                else -> AudioFormat.ENCODING_AAC_LC
            }
            else -> 0
        }
    }

    fun fallback(enc: Int, caps: AudioCaps): Int {
        if (!caps.profiles[enc].isNullOrEmpty()) return enc
        val candidate = when (enc) {
            18 -> 6
            8, 30 -> 7
            else -> return 0
        }
        return candidate.takeIf { !caps.profiles[candidate].isNullOrEmpty() } ?: 0
    }

    fun channelMask(channels: Int): Int = when (channels) {
        1 -> 4
        2 -> 12
        6 -> 252
        8 -> 6396
        else -> 0
    }

    fun canPassthrough(enc: Int, channels: Int, sampleRate: Int, caps: AudioCaps): Boolean {
        if (enc !in PASSTHROUGH_ENCODINGS) return false
        val selectedEncoding = fallback(enc, caps)
        if (selectedEncoding == 0) return false
        val profiles = caps.profiles[selectedEncoding].orEmpty()
        val mask = channelMask(channels)
        return channels > 0 && mask != 0 && profiles.any { profile ->
            val rateOk = sampleRate <= 0 || profile.sampleRates.isEmpty() || sampleRate in profile.sampleRates
            channels <= profile.maxChannels && mask in profile.channelMasks && rateOk
        }
    }

    fun support(context: Context, enc: Int, channels: Int, sampleRate: Int, caps: AudioCaps, mime: String?): AudioSupport =
        support(enc, channels, sampleRate, caps, mime)

    fun support(enc: Int, channels: Int, sampleRate: Int, caps: AudioCaps, mime: String?): AudioSupport =
        support(enc, channels, sampleRate, caps, mime, decoders)

    internal fun support(enc: Int, channels: Int, sampleRate: Int, caps: AudioCaps, mime: String?,
                         cache: AudioDecoderCache): AudioSupport {
        if (canPassthrough(enc, channels, sampleRate, caps)) return AudioSupport.PASSTHROUGH
        if (enc == 0 && mime == "audio/raw") return AudioSupport.DECODE_ONLY
        val audioMime = mime ?: mimeForEncoding(enc)
        val decodable = audioMime != null && cache.supports(enc, channels, sampleRate, audioMime)
        return if (decodable) AudioSupport.DECODE_ONLY else AudioSupport.UNSUPPORTED
    }

    private fun mimeForEncoding(enc: Int): String? = when (enc) {
        5 -> "audio/ac3"
        6, 18 -> "audio/eac3"
        7, 8, 30 -> "audio/vnd.dts"
        9 -> "audio/mpeg"
        10, 11, 12, 15 -> "audio/mp4a-latm"
        14 -> "audio/true-hd"
        17 -> "audio/ac4"
        20 -> "audio/opus"
        else -> null
    }
}

fun detect(context: Context): AudioCaps {
    val profiles = linkedMapOf(
        AudioFormat.ENCODING_PCM_16BIT to mutableListOf(
            AudioProfileInfo(2, setOf(AudioFormat.CHANNEL_OUT_STEREO), emptySet())
        ),
    )
    if (Build.VERSION.SDK_INT >= 33) {
        val api = "AudioManager.getDirectProfilesForAttributes"
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
        val input = JSONObject().put("usage", AudioAttributes.USAGE_MEDIA)
            .put("contentType", AudioAttributes.CONTENT_TYPE_MOVIE).put("sdkInt", Build.VERSION.SDK_INT)
        val raw = try {
            val found = (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                .getDirectProfilesForAttributes(attributes)
            val rawProfiles = JSONArray()
            found.forEach { profile: AudioProfile ->
                val masks = profile.channelMasks.filter { it != 0 }.toSet()
                rawProfiles.put(JSONObject().put("format", profile.format)
                    .put("channelMasks", JSONArray(profile.channelMasks.toList()))
                    .put("sampleRates", JSONArray(profile.sampleRates.toList())))
                if (masks.isNotEmpty()) {
                    val maxChannels = masks.maxOf { mask -> if (mask == 6396) 8 else Integer.bitCount(mask) }
                    profiles.getOrPut(profile.format) { mutableListOf() }
                        .add(AudioProfileInfo(maxChannels, masks, profile.sampleRates.toSet()))
                }
            }
            AudioProbeEvidence(api, input.toString(), JSONObject().put("profiles", rawProfiles).toString(), "ok")
        } catch (error: Exception) {
            return AudioCapabilities(emptyMap(), AudioProbeEvidence(api, input.toString(),
                JSONObject().put("exceptionClass", error.javaClass.name).toString(), "read_failed"))
        }
        return AudioCaps(profiles.mapValues { (_, encodingProfiles) -> encodingProfiles.toList() }, raw)
    } else {
        val api = "AudioManager.ACTION_HDMI_AUDIO_PLUG broadcast extras"
        val rawInput = JSONObject().put("action", AudioManager.ACTION_HDMI_AUDIO_PLUG)
            .put("sdkInt", Build.VERSION.SDK_INT)
        val rawResult = try {
            val intent = context.registerReceiver(null, android.content.IntentFilter(AudioManager.ACTION_HDMI_AUDIO_PLUG))
            val connected = intent?.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 0) == 1
            val encodings = intent?.getIntArrayExtra(AudioManager.EXTRA_ENCODINGS) ?: intArrayOf()
            val maxChannels = (intent?.getIntExtra(AudioManager.EXTRA_MAX_CHANNEL_COUNT, 2) ?: 2).coerceAtLeast(2)
            if (connected) {
                encodings.forEach { enc ->
                    val masks = listOf(1, 2, 6, 8).mapNotNull { count ->
                        AudioCodecMatrix.channelMask(count).takeIf { count <= maxChannels }
                    }.toSet()
                    if (masks.isNotEmpty()) profiles[enc] = mutableListOf(AudioProfileInfo(maxChannels, masks, emptySet()))
                }
            }
            AudioProbeEvidence(api, rawInput.toString(), JSONObject()
                .put("plugged", connected).put("encodings", JSONArray(encodings.toList()))
                .put("maxChannelCount", maxChannels).toString(), if (intent == null) "no_broadcast" else "ok")
        } catch (error: Exception) {
            return AudioCapabilities(emptyMap(), AudioProbeEvidence(api, rawInput.toString(),
                JSONObject().put("exceptionClass", error.javaClass.name).toString(), "read_failed"))
        }
        return AudioCaps(profiles.mapValues { (_, encodingProfiles) -> encodingProfiles.toList() }, rawResult)
    }
}
