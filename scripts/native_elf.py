"""Minimal little-endian ELF inspection for packaged Android libraries (stdlib only)."""
import struct

SYSTEM_LIBRARIES = {
    "libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so", "libz.so",
    "libaaudio.so", "libmediandk.so", "libOpenSLES.so", "libEGL.so", "libGLESv2.so",
    "libGLESv3.so", "libjnigraphics.so", "libvulkan.so", "libsync.so",
}


def inspect_elf(data, abi, available, required_symbols=()):
    def require(ok, message):
        if not ok:
            raise ValueError(f"{abi}: {message}")
    require(data[:4] == b"\x7fELF" and data[5] == 1, "invalid little-endian ELF")
    is64 = data[4] == 2
    expected = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40)}
    require((data[4], struct.unpack_from("<H", data, 18)[0]) == expected[abi], "wrong ELF machine")
    if is64:
        phoff, shoff = struct.unpack_from("<QQ", data, 32)
        phsize, phnum, shsize, shnum = struct.unpack_from("<HHHH", data, 54)
    else:
        phoff, shoff = struct.unpack_from("<II", data, 28)
        phsize, phnum, shsize, shnum = struct.unpack_from("<HHHH", data, 42)
    require(phnum > 0 and shnum > 0, "missing program/section table")
    def unpack(fmt, offset):
        return struct.unpack_from("<" + fmt, data, offset)
    sections = [unpack("IIQQQQIIQQ" if is64 else "IIIIIIIIII", shoff + i * shsize) for i in range(shnum)]
    def section_bytes(section):
        offset, size = section[4:6]
        require(offset + size <= len(data), "truncated section")
        return data[offset:offset + size]
    def string(table, offset):
        require(0 <= offset < len(table), "invalid string offset")
        end = table.find(b"\0", offset)
        require(end >= 0, "unterminated string")
        return table[offset:end].decode("ascii")
    exports, needed = set(), set()
    for section in sections:
        if section[1] not in (6, 11):
            continue
        table = section_bytes(sections[section[6]])
        entries = section_bytes(section)
        step = section[9]
        require(step > 0 and len(entries) % step == 0, "invalid dynamic entry size")
        for offset in range(0, len(entries), step):
            if section[1] == 6:
                tag, value = struct.unpack_from("<QQ" if is64 else "<II", entries, offset)
                if tag == 1:
                    needed.add(string(table, value))
            else:
                if is64:
                    name, info, other, index, _, _ = struct.unpack_from("<IBBHQQ", entries, offset)
                else:
                    name, _, _, info, other, index = struct.unpack_from("<IIIBBH", entries, offset)
                if index and info >> 4 in (1, 2) and other & 3 in (0, 3):
                    exports.add(string(table, name))
    require(set(required_symbols) <= exports, "missing exports: " + str(sorted(set(required_symbols) - exports)))
    require(needed <= set(available) | SYSTEM_LIBRARIES, "unresolved DT_NEEDED: " + str(sorted(needed - set(available) - SYSTEM_LIBRARIES)))
    require(bool(needed), "missing dynamic dependencies")
    loads = []
    for i in range(phnum):
        row = unpack("IIQQQQQQ" if is64 else "IIIIIIII", phoff + i * phsize)
        if row[0] != 1:
            continue
        offset, address, alignment = (row[2], row[3], row[7]) if is64 else (row[1], row[2], row[7])
        if abi == "arm64-v8a":
            require(alignment >= 16384 and alignment & (alignment - 1) == 0 and
                    offset % 16384 == address % 16384, "LOAD segment lacks 16 KiB page alignment")
        loads.append(alignment)
    require(bool(loads), "missing LOAD segment")
    return {"exportsChecked": sorted(required_symbols), "needed": sorted(needed), "loadAlignments": loads}
