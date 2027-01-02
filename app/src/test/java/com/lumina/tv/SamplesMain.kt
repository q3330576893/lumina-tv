package com.lumina.tv

import com.lumina.tv.data.LanguageNormalizationSamples
import com.lumina.tv.data.RecommendationScoreSamples
import com.lumina.tv.data.RegionBucketEdgeSamples
import com.lumina.tv.data.S1SecurityChecks
import com.lumina.tv.data.S5WideImageChecks
import com.lumina.tv.data.runDvProfileParsingAssertions
import com.lumina.tv.data.main as regionBucketSamples
import com.lumina.tv.player.S2LanguageChecks
import com.lumina.tv.player.A1ReliabilityChecks
import com.lumina.tv.player.main as playbackErrorSamples

/** Single entry point for the repository's check()-based sample assertions. */
object SamplesMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val suites = listOf<Pair<String, () -> Unit>>(
            "V7 M22C lost keystore recovery" to { M22CChecks.run() },
            "V7 M22 credential persistence" to { M22Checks.run() },
            "V7 M21 fixed user agent" to { M21Checks.run() },
            "V7 M19-1 default focus navigation" to { M19NavigationChecks.run() },
            "V7 M19-2 quiet focus recovery" to { M19LoggingChecks.run() },
            "V7 M19-3 readable diagnostic exports" to { M19ExportChecks.run() },
            "V7 M19-4 compact sort button" to { M19SortChecks.run() },
            "V7 M16 TV safe area and focus guard" to { M16Checks.main(emptyArray()) },
            "V7 M17 motion and lighting" to { M17Checks.main(emptyArray()) },
            "V6 M15 visual layers and picker bounds" to { M15Checks.main(emptyArray()) },
            "V6 M14 focus and animation" to { M14Checks.main(emptyArray()) },
            "V6 M13 playback reliability" to { M13Checks.main(emptyArray()) },
            "V6 M12 Home Hero" to { M12Checks.main(emptyArray()) },
            "M07 P1 first frame" to { com.lumina.tv.player.P1FirstFrameChecks.run() },
            "M07 P1 prewarm" to { com.lumina.tv.player.P1PrewarmChecks.run() },
            "M07 P1 buffer factory" to { com.lumina.tv.player.P1BufferFactoryChecks.run() },
            "V6 M03 startup" to { com.lumina.tv.player.M03Checks.main(emptyArray()) },
            "DV profile parsing" to { runDvProfileParsingAssertions() },
            "Playback error classification" to { playbackErrorSamples() },
            "Region buckets" to { regionBucketSamples() },
            "Language normalization" to { LanguageNormalizationSamples.main(emptyArray()) },
            "Region bucket edges" to { RegionBucketEdgeSamples.main(emptyArray()) },
            "Recommendation scores" to { RecommendationScoreSamples.main(emptyArray()) },
            "S1 security" to { S1SecurityChecks.main(emptyArray()) },
            "S2 language" to { S2LanguageChecks.main(emptyArray()) },
            "S5 wide images" to { S5WideImageChecks.main(emptyArray()) },
            "V6 M00 diagnostics" to { M00Checks.main(emptyArray()) },
            "V6 M01 login and notice lifecycle" to { M01Checks.main(emptyArray()) },
            "A1 reliability" to { A1ReliabilityChecks.main(emptyArray()) },
        )
        check(suites.count { !it.first.startsWith("V7 M19-") && !it.first.startsWith("V7 M21 ") && !it.first.startsWith("V7 M22 ") && !it.first.startsWith("V7 M22C ") } == 22) { "Expected all 22 baseline suites including M16 and M17." }
        val allSuites = suites + listOf<Pair<String, () -> Unit>>(
            "S-3 detail version and resume hints" to { DetailVersionHintChecks.run() },
            "S-2 detail source state and retry" to { DetailSourceStateChecks.run() },
            "R-C64 login persistence choices" to { LoginStorageChecks.run() },
            "R-C63 transport consent" to { HttpTransportChecks.run() },
            "R-S6 actual APK digest and export timing" to { ApkDigestChecks.run() },
            "R-C90 elapsed-realtime diagnostics" to { DiagnosticClockChecks.run() },
            "R-C89 same-item external link evidence" to { ExternalLinkEvidenceChecks.run() },
            "R-C88 transfer progress shadow comparison" to { MediaTransferProgressChecks.run() },
            "R-C87 active playback ownership" to { ActivePlaybackContextChecks.run() },
            "R-C86 UTF-8 diagnostic budgets" to { DiagnosticTextChecks.run() },
            "R-C85 bounded media log windows" to { MediaLogWindowChecks.run() },
            "R-C84 diagnostic scenarios" to { DiagnosticScenarioChecks.run() },
            "R-C81 device preflight states" to { EngineeringScriptChecks.run("test_device_preflight.py") },
            "R-C80 local TV verification status" to { EngineeringScriptChecks.run("test_build_tv.py") },
            "R-C79 dependency verification diff" to { EngineeringScriptChecks.run("test_dependency_diff.py") },
            "R-C78 dual ABI native contracts" to { EngineeringScriptChecks.run("test_native_contracts.py") },
            "R-C77 archived mapping binding" to { EngineeringScriptChecks.run("test_mapping_digest.py") },
            "R-C75 compiled baseline descriptors" to { BaselineProfileChecks.run() },
            "R-C74 shared subtitle renderer" to { SubtitleRendererChecks.run() },
            "R-C72 cross-layer behavior" to { CrossLayerBehaviorChecks.main(emptyArray()) },
            "R-C71 shared pure suite order" to {
                val report = java.io.File.createTempFile("shared-offline", ".tsv")
                try {
                    for (seed in listOf("1", "42")) {
                        System.setProperty("offline.shuffleSeed", seed)
                        SharedOfflineChecks.main(arrayOf(report.path,
                            "B12", "com.lumina.tv.player.B12Checks", "E6Vtt", "com.lumina.tv.player.E6VttChecks"))
                        check(report.readLines().drop(1).all { it.endsWith("\tPASS") })
                    }
                } finally { System.clearProperty("offline.shuffleSeed"); report.delete() }
            },
            "R-C70 suite reporting" to { OfflineSuiteRunnerChecks.run() },
            "R-C57 settings rail scrolling" to { SettingsRailScrollChecks.run() },
            "R-C58 detail parallax gates" to { DetailParallaxChecks.run() },
            "R-C59 Hero frame alignment" to { HeroFrameAlignmentChecks.run() },
            "R-C60 strict track memory scope" to { com.lumina.tv.data.T10TrackMemoryChecks.main(emptyArray()) },
            "R-C62 pairing and remote lifetimes" to { PairingLifecycleChecks.run() },
            "R-C66 system log minimization" to { SystemLogPrivacyChecks.run() },
            "R-C67 minimal shareable diagnostics" to { DiagnosticShareChecks.run() },
            "R-C68 login probe failure classification and TLS" to { LoginProbeChecks.run() },
            "R-C69 metadata header authentication" to { MetadataHeaderAuthChecks.run() },
            "V7 M23 startup and first screen" to { M23Checks.run() },
            "V7 M24 grid safe areas" to { M24Checks.run() },
            "V8 M25 Flow home visuals" to { M25Checks.run() },
            "V8 M26 home row focus lift" to { M26Checks.run() },
            "V8 M27 image cache and request sizes" to { M27Checks.run() },
            "V8 M30 liquid glass rendering and policy diagnostics" to { M30Checks.run() },
            "V8 M31 color token ARGB preservation" to { M31ColorChecks.run() },
            "V8 M32 null safety and IO retry context" to { M32Checks.run() },
            "V8 M33 dimension token value preservation" to { M33DimensionChecks.run() },
            "R-C12 pairing request identity" to { PairRequestLedgerChecks.run() },
            "R-C13 main thread config delivery" to { MainThreadDeliveryChecks.run() },
            "R-C15 library restore progress" to { LibraryRestoreChecks.run() },
            "R-C16 display ID validation" to { DisplayMediaIdChecks.run() },
            "R-C17 library sort recovery" to { LibrarySortChecks.run() },
            "R-C18 bounded cause traversal" to { ThrowableCauseChecks.run() },
            "R-C19 preview release outcomes" to { PreviewReleaseChecks.run() },
            "R-C21 PlaybackInfo resume position" to { ResumePositionChecks.run() },
            "R-C23 session summary and scoped content" to { SessionSummaryChecks.run() },
            "R-C24 serial account writes" to { AccountWritesChecks.run() },
            "R-C25 cached pinyin ranking" to { SearchPinyinChecks.run() },
            "R-C29 playback subtitle offset" to { PlayerSubtitleOffsetChecks.run() },
            "R-C30 cache factory eligibility" to { PlaybackCacheOpeningChecks.run() },
            "R-C32 Home card focus and preferences" to { HomeCardPerformanceChecks.run() },
            "R-C34 boot and startup work" to { StartupWorkChecks.run() },
            "R-C49 bounded JSON and episode pages" to { BoundedJsonChecks.run() },
            "R-C51 bounded STRM download" to { StrmTextChecks.run() },
            "R-C61 account search history" to { SearchHistoryChecks.run() },
            "R-C83 frozen playback failures" to { PlaybackFailureSnapshotChecks.run() },
            "R-C11 retirement permits" to { E4Checks.checkRetirementPermits() },
            "R-C26 on-demand external subtitles" to { com.lumina.tv.player.B1SubtitleChecks.run() },
            "R-S3 audio decoder cache and routes" to { com.lumina.tv.player.P4TrackChecks.audioProfiles() },
            "R-S4 buffered AppLog" to { B9Checks.bufferedProcessLog() },
            "R-C07 navigation entry lifetime" to { NavigationStackChecks.run() },
            "R-C31 preview prefix reuse" to { PreviewPrefixChecks.run() },
            "R-C38 playback cache span trimming" to { PlaybackCacheTrimChecks.run() },
            "R-C41 library page totals and concurrent requests" to { com.lumina.tv.data.T09Checks.libraryPages() },
            "R-C42 detail probe lifetime" to { com.lumina.tv.player.P1PrewarmChecks.detailProbeLifetime() },
            "R-C44/45 metadata" to { MetadataChecks.run() },
            "Erika playback" to { ErikaChecks.run() },
        )
        OfflineSuiteRunner.run(allSuites, java.io.File("build/reports/offline/samples.tsv"))
        println("All sample assertions passed (${allSuites.size} suites).")
    }
}
