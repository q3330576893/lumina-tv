import json
from pathlib import Path
import struct
import tempfile
import unittest
from check_erika_layouts import check_layouts, layouts, SOURCE
from native_elf import inspect_elf


def elf(abi="arm64-v8a", symbol="erika_open", dependency="libc.so", align=16384):
    wide = abi == "arm64-v8a"
    data = bytearray(1024)
    data[:6] = b"\x7fELF" + bytes((2 if wide else 1, 1))
    struct.pack_into("<H", data, 18, 183 if wide else 40)
    if wide:
        struct.pack_into("<QQ", data, 32, 64, 512)
        struct.pack_into("<HHHH", data, 54, 56, 1, 64, 4)
        struct.pack_into("<IIQQQQQQ", data, 64, 1, 5, 0, 0, 0, len(data), len(data), align)
    else:
        struct.pack_into("<II", data, 28, 64, 512)
        struct.pack_into("<HHHH", data, 42, 32, 1, 40, 4)
        struct.pack_into("<IIIIIIII", data, 64, 1, 0, 0, 0, len(data), len(data), 5, align)
    strings = b"\0" + symbol.encode() + b"\0" + dependency.encode() + b"\0"
    data[256:256+len(strings)] = strings
    def section(i, kind, offset, size, link, step):
        struct.pack_into("<IIQQQQIIQQ" if wide else "<IIIIIIIIII", data,
                         512 + i * (64 if wide else 40), 0, kind, 0, 0, offset, size, link, 0, 1, step)
    section(1, 3, 256, len(strings), 0, 0)
    section(2, 11, 320, 24 if wide else 16, 1, 24 if wide else 16)
    if wide: struct.pack_into("<IBBHQQ", data, 320, 1, 0x12, 0, 1, 0, 0)
    else: struct.pack_into("<IIIBBH", data, 320, 1, 0, 0, 0x12, 0, 1)
    section(3, 6, 384, 16 if wide else 8, 1, 16 if wide else 8)
    struct.pack_into("<QQ" if wide else "<II", data, 384, 1, len(symbol)+2)
    return data


class NativeContracts(unittest.TestCase):
    def test_both_abis_and_rejections(self):
        for abi in ("arm64-v8a", "armeabi-v7a"):
            self.assertEqual(inspect_elf(elf(abi), abi, set(), {"erika_open"})["needed"], ["libc.so"])
            with self.assertRaisesRegex(ValueError, "missing exports"):
                inspect_elf(elf(abi, symbol="other"), abi, set(), {"erika_open"})
            with self.assertRaisesRegex(ValueError, "unresolved DT_NEEDED"):
                inspect_elf(elf(abi, dependency="libunknown.so"), abi, set())
        with self.assertRaisesRegex(ValueError, "16 KiB"):
            inspect_elf(elf(align=4096), "arm64-v8a", set())

    def test_layout_drift(self):
        self.assertEqual(check_layouts()["status"], "pass")
        source = SOURCE.read_text(encoding="utf-8")
        changed = source.replace("@JvmField var can_remove: Byte = 0", "@JvmField var can_remove = 0L")
        self.assertNotEqual(layouts(source), layouts(changed))
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "ErikaNative.kt"
            file.write_text(changed, encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "structure declaration/layout changed"):
                check_layouts(file)

if __name__ == "__main__": unittest.main()
