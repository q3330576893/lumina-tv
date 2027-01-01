#!/usr/bin/env python3
"""Review dependency verification changes without updating or trusting metadata."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import xml.etree.ElementTree as ET

NS = {"v": "https://schema.gradle.org/dependency-verification"}


def inventory(path):
    root = ET.parse(path).getroot()
    if root.findtext("v:configuration/v:verify-metadata", namespaces=NS) != "true":
        raise ValueError("Dependency metadata verification must remain enabled")
    result = {}
    for component in root.findall("v:components/v:component", NS):
        coordinate = tuple(component.attrib[k] for k in ("group", "name", "version"))
        for artifact in component.findall("v:artifact", NS):
            hashes = {}
            for digest in artifact.findall("v:sha256", NS):
                hashes[digest.attrib["value"]] = digest.get("origin", "unspecified")
                for extra in digest.findall("v:also-trust", NS):
                    hashes[extra.attrib["value"]] = extra.get("origin", "additional trusted checksum")
            result[coordinate + (artifact.attrib["name"],)] = hashes
    return result


def compare(before, after, cache=None):
    old, new = inventory(before), inventory(after)
    rows = []
    for key in sorted(old.keys() | new.keys()):
        if old.get(key) == new.get(key):
            continue
        local = []
        if cache and key in new:
            group, module, version, artifact = key
            directory = Path(cache) / "caches/modules-2/files-2.1" / group / module / version
            for file in sorted(directory.glob("*/" + artifact)):
                with file.open("rb") as stream:
                    digest = hashlib.file_digest(stream, "sha256").hexdigest()
                local.append({"path": str(file), "sha256": digest, "matchesProposed": digest in new[key]})
        rows.append({"coordinate": ":".join(key[:3]), "artifact": key[3],
                     "change": "added" if key not in old else "removed" if key not in new else "changed",
                     "before": old.get(key, {}), "after": new.get(key, {}), "localSources": local})
    return {"changes": rows, "automaticTrust": False,
            "newCoordinates": sorted({r["coordinate"] for r in rows if r["change"] == "added"} -
                                     {":".join(k[:3]) for k in old})}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before", type=Path)
    parser.add_argument("after", type=Path)
    parser.add_argument("--cache", type=Path, default=os.environ.get("GRADLE_USER_HOME"))
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    report = compare(args.before, args.after, args.cache)
    text = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(text, encoding="utf-8")
    print(text, end="")


if __name__ == "__main__":
    main()
