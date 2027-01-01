# Dependency upgrade review

Keep dependency verification enabled. This batch changes no versions and adds
no trusted checksums. A checksum proves byte identity; a local cache hit alone
does not establish publisher provenance.

Review one family at a time, in this order:

1. Gradle/JDK/AGP/Kotlin/Compose compiler compatibility. Keep SDK and signing
   decisions separate; inspect plugin mappings in settings.gradle.kts.
2. Compose BOM, UI/foundation/material and TV integration. Check compiler
   compatibility, focus behavior, baseline descriptors and glass contracts.
3. Media3 and its matching Jellyfin FFmpeg extension together. Check declared
   compatibility, decoder loading, both ABIs and subtitle/audio behavior.
4. HTTP, image, JNA and other libraries individually, with their own call sites
   and runtime regression evidence.

Before proposing removal or an upgrade, inspect actual imports/call sites and
resolved debugRuntimeClasspath, releaseRuntimeClasspath and samplesJson trees:

```powershell
git grep -n -E 'androidx.tv.material|androidx.lifecycle.viewmodel' -- app/src/main
./gradlew.bat --offline --no-daemon :app:dependencies --configuration debugRuntimeClasspath
./gradlew.bat --offline --no-daemon :app:dependencies --configuration releaseRuntimeClasspath
./gradlew.bat --offline --no-daemon :app:dependencies --configuration samplesJson
```

The 2027-01-01 source scan found no direct imports of tv-material or
lifecycle-viewmodel-compose. That does not prove they are safe to remove;
their declarations are retained pending resolved-tree and runtime review.

Save the current XML outside the checkout before any authorized upgrade. After
reviewing proposed metadata, compare it without mutating either file:

```text
python scripts/dependency_diff.py before.xml gradle/verification-metadata.xml --cache CACHE --report app/build/reports/dependencies/diff.json
```

The report lists new coordinates, added/removed artifacts, changed SHA-256 trust
sets, origin labels and exact local-cache paths plus recomputed SHA-256 values.
It never auto-trusts unknown bytes. Check upstream release information and an
independent authenticated source before accepting new checksums; do not accept
a changed digest for an existing version without explaining the discrepancy.

Then resolve debug/release/samplesJson offline with verification, compile both
variants, run samples and verifyOffline, validate the minified dual-ABI APK and
complete device gates. A separately provisioned empty-cache check needs approved
network provisioning; it was not attempted in this offline batch. Missing cache
or failed verification blocks the upgrade; preserve the current build.
