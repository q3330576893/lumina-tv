# Native ABI verification

`python scripts/check_erika_layouts.py` compares the frozen field order, scalar
types, sizeof and every offsetof for TrackInfo, SubtitleStyle and PresenterStats
on Android ARM32/ARM64. `test_native_contracts.py` also rejects changed field
types, missing ELF exports, unresolved dependencies and insufficient ARM64 LOAD
alignment. These tests are included in samples.

The packaged artifact checker inspects every ELF's actual dynamic symbol table,
DT_NEEDED entries and LOAD segments. It requires all existing 32 Erika API
exports, resolves bundled/system dependencies and enforces 16 KiB ARM64 page
alignment. The JSON report records exports, dependencies, alignment and structure
sizes. No bindings, ABI selection or native binaries are changed.

The layout baseline freezes the current JNA declarations; the matching vendor
C headers are unavailable locally. It is a regression check, not proof that the
vendor binary uses those C layouts. JNA also checks the three structures before
loading Erika on a device; desktop JNA checks run when a desktop dispatch library
is available. Neither mechanism substitutes for vendor header comparison.

Before release, record on both armeabi-v7a and arm64-v8a: OS, binary hash/vendor
version, successful initialization, track enumeration, nondefault subtitle style,
presenter statistics, rendering and destruction. These device checks remain
NOT_RUN in this batch. Compare the pinned JSON against sizeof/offsetof from the
matching vendor headers before changing the native binary or declarations.
