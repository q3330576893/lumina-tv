# Offline verification

Use JDK 17 and the provisioned SDK/cache, then run Gradle with
`--offline --no-daemon --console=plain --profile :app:verifyOffline`.
Gradle's `build/reports/profile` records configuration, compilation and each
JavaExec wall time; `app/build/reports/offline/*.tsv` records suite outcomes.
Reports are build outputs and must not be committed.

`offline-suites.tsv` is the inventory for standalone tasks and aggregate
dependencies. M30 belongs to samples; `m30Checks` is its independent entry.
Only B12 (instance-local playback policies) and E6Vtt (local byte fixtures and
read-only source checks) share a process. Neither installs hooks, changes global
settings, starts a server nor runs deadline tests. All other suites retain their
own JVM and classpath; B1/B6 retain test resources, B16 retains its task timeout,
and B4 remains ordered after P4. The CI signing jobs and caches are unchanged.

For isolation diagnosis use `-PofflineIsolated=true :app:verifyOffline`.
For reproducible order checks use `-PofflineShuffleSeed=42 :app:sharedOfflineChecks`.
Standalone `:app:b12Checks` and `:app:e6VttChecks` remain available.

Local warm-class baseline on 2027-01-01 (JDK 17, Windows, Gradle 8.11.1,
offline, `--profile :app:b12Checks :app:e6VttChecks -x :app:samples`):
B12 0.557s, E6Vtt 0.669s, combined two-fork wall time 1.226s.
This measures JVM startup plus assertions; it makes no claim about cold caches,
R8 or tag jobs. Compare subsequent profiles under the same cache conditions
before merging further suites or changing CI cache policy.
Shared JVM measured 0.590s (versus 1.226s for two forks, about 52% less for these two tasks).
