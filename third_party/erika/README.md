# Erika Android C ABI bundle

This directory preserves the notices supplied with the official liberika Android C ABI bundle used by LuminaTV.

- Upstream: https://github.com/AimesSoft/liberika
- Release: https://github.com/AimesSoft/liberika/releases/tag/v0.3.9
- Bundle source URL: https://github.com/AimesSoft/liberika/releases/download/v0.3.9/erika-capi-android.zip
- Version / ref: `v0.3.9`
- Full source commit: `ef9916e9b9e8c3cd1df00d83ec0dd5a796d9ec20`
- Upstream build timestamp: `2026-12-09T17:09:05Z`
- Dependency profile: `lgpl`
- Included Android ABIs: `arm64-v8a`, `armeabi-v7a`
- Runtime libraries: `liberika_capi.so` and `libc++_shared.so`, copied unchanged into `app/src/main/jniLibs/<abi>/`.
- Input: the already downloaded `.temp/erika/erika-capi-android.zip`; no replacement download was performed for this integration.

`MANIFEST.txt`, `LICENSE`, `THIRD_PARTY_NOTICES.md`, and all files under `licenses/` are copied byte-for-byte from that bundle. Erika itself is MPL-2.0. The binary also statically embeds dependencies and assets under the licenses documented in `THIRD_PARTY_NOTICES.md`, including LGPL components. Keep these notices and the upstream corresponding-source/relinking instructions with any distribution; this directory does not replace those obligations.

The bundle directly requires Android's `libaaudio.so`, so its system-library dependency floor is API 26, consistent with this application's current `minSdk = 26`. `libc++_shared.so` is the only non-system `DT_NEEDED` entry and is supplied for each ABI. This static dependency inspection does not establish runtime compatibility on a device.

Local ELF inspection found 16,384-byte `PT_LOAD` alignment for both `arm64-v8a` libraries and 4,096-byte alignment for both `armeabi-v7a` libraries. No `readelf` or `objdump` tool was available, so this evidence comes from a local Python ELF parser, not the standard-tool or device acceptance check. APK ZIP alignment is a separate packaging concern.

The detailed file sizes, SHA-256 digests, inspection method, and limitations are recorded in `.temp/dispatch-20261213/A-ARTIFACTS.md`; machine-readable inspection output is `.temp/erika/elf-inspection.json`.
