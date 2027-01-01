#!/usr/bin/env python3
"""Freeze JNA declarations for both Android ABIs; this does not certify the vendor C header."""
import argparse
import json
from pathlib import Path
import re

SOURCE = Path("app/src/main/java/com/lumina/tv/player/erika/ErikaNative.kt")
BASELINE = Path(__file__).with_name("erika-layouts.json")
NAMES = ("TrackInfo", "SubtitleStyle", "PresenterStats")


def layouts(source):
    result = {}
    for name in NAMES:
        start = source.index("class " + name + " :")
        annotation = source[source.rfind("@Structure.FieldOrder", 0, start):start]
        order = re.findall(r'"(\w+)"', annotation)
        body_start = source.index("{", start)
        depth, end = 1, body_start + 1
        while depth:
            depth += (source[end] == "{") - (source[end] == "}")
            end += 1
        fields = {}
        for field, explicit, value in re.findall(r"@JvmField var (\w+)(?:: ([\w?]+))? = ([^\n]+)", source[body_start:end]):
            kind = "pointer" if explicit == "Pointer?" else "u8" if explicit == "Byte" else \
                   "i64" if value.strip().endswith("L") else "f64" if "." in value else "i32"
            fields[field] = kind
        if set(fields) != set(order) or len(order) != len(fields):
            raise ValueError("Invalid FieldOrder for " + name)
        abi_layouts = {}
        for abi, pointer in (("armeabi-v7a", 4), ("arm64-v8a", 8)):
            offset, alignment, offsets = 0, 1, {}
            for field in order:
                size = {"pointer": pointer, "u8": 1, "i64": 8, "f64": 8, "i32": 4}[fields[field]]
                offset = (offset + size - 1) // size * size
                offsets[field] = offset
                offset += size
                alignment = max(alignment, size)
            abi_layouts[abi] = {"size": (offset + alignment - 1) // alignment * alignment, "offsets": offsets}
        result[name] = {"fields": [[field, fields[field]] for field in order], "layouts": abi_layouts}
    return result


def check_layouts(source=SOURCE, baseline=BASELINE):
    expected = json.loads(Path(baseline).read_text(encoding="utf-8"))
    actual = layouts(Path(source).read_text(encoding="utf-8"))
    if actual != expected["structures"]:
        raise ValueError("Erika structure declaration/layout changed; review both ABI baselines against vendor headers")
    return {"status": "pass", "scope": expected["scope"],
            "sizes": {name: {abi: row["size"] for abi, row in spec["layouts"].items()} for name, spec in actual.items()}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=SOURCE)
    parser.add_argument("--baseline", type=Path, default=BASELINE)
    args = parser.parse_args()
    print(json.dumps(check_layouts(args.source, args.baseline), indent=2))


if __name__ == "__main__":
    main()
