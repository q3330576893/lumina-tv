# R-S6 APK digest measurement

Measured 2027-01-01 on the Windows workspace host, JDK 17, using the exact
`DiagExporter.apkSha256` path called by `withBuildIdentity`. No connected ADB
device was available. These are host component measurements, not Android TV
end-to-end export times. First read is not guaranteed to be a cold filesystem read.

Input: existing `app/build/outputs/apk/release/app-release-unsigned.apk`,
47,505,045 bytes. The 128 KiB streaming SHA-256 implementation was preserved.
All eleven hashes matched a separate whole-file SHA-256 calculation; fixture
checks also verify changed APK bytes change the digest, and missing input fails.
No certificate digest is used. No digest cache was introduced.

| Iteration | APK SHA-256 ms | archive ms |
| --- | ---: | ---: |
| first | 205.338 | 62.143 |
| 1 | 166.227 | 61.170 |
| 2 | 156.533 | 62.057 |
| 3 | 149.693 | 62.225 |
| 4 | 149.590 | 67.603 |
| 5 | 144.942 | 59.564 |
| 6 | 147.930 | 70.572 |
| 7 | 143.616 | 57.646 |
| 8 | 140.449 | 59.485 |
| 9 | 139.199 | 63.113 |
| 10 | 140.089 | 62.570 |

Warm digest median: 146.436 ms; range: 139.199-166.227 ms.
Archive stage: real `writeArchive` with permission-success callbacks, generated
build identity and bounded technical log fixture. It excludes logcat capture,
MediaStore publication and copying. It includes both permission archive variants.

Decision: keep recomputing the actual installed base APK digest. The observed
host cost is modest for an occasional worker-thread export and does not establish
a need for cache invalidation complexity. TV storage/CPU may differ; new
`buildIdentity.baseApkSha256DurationMs` records the actual device digest duration
on each export, with `baseApkSha256Source=installed_base_apk_bytes`. Revisit caching
only with device measurements showing material export latency.

Reproduce: `:app:samples`, suite `R-S6 actual APK digest and export timing`.
Benchmark runs only when that assembled APK exists; correctness fixtures always run.
Full Android export timing and genuine cold-read timing remain unmeasured.
