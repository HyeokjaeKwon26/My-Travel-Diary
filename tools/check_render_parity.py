"""Compare matching Android rendering probes with -e auditLabels true.

Run regionalDrive, movingFrames and movingWindows on the same device.
Pass the two directories containing the pulled CSVs as arguments; no device or access to personal trips is needed.
"""
import argparse
import csv
from pathlib import Path


def load(folder, filename, keys, expected):
    with (folder / filename).open(encoding="utf-8", newline="") as stream:
        rows = list(csv.DictReader(stream))
    indexed = {tuple(row[key] for key in keys): row for row in rows}
    if len(indexed) != expected or len(rows) != expected:
        raise ValueError(f"{folder}/{filename} incomplete or duplicate frames")
    return indexed


def compare(before, after, filename, keys, size, fields):
    a, b = [load(folder, filename, keys, size) for folder in (before, after)]
    if a.keys() != b.keys():
        raise ValueError(f"Different frame samples in {filename}")
    for field in fields:
        if not any(int(row[field]) for row in a.values()):
            raise ValueError(f"{field} absent. Re-run the instrumented tests with auditLabels=true")
        changed = [k for k in a if a[k][field] != b[k][field]]
        if changed:
            raise ValueError(f"{filename} {field} changed in {len(changed)} frames, first {changed[0]}")
    print(f"OK {filename} {size} frames {', '.join(fields)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("candidate", type=Path)
    args = parser.parse_args()
    pair = (args.reference, args.candidate)
    compare(*pair, "coverage.csv", ("film", "span", "frame"), 576, ("count", "signature"))
    compare(*pair, "frames.csv", ("round", "index", "seconds"), 144, ("rgba",))
    compare(*pair, "regional.csv", ("extent", "frame"), 108, ("count", "labels", "rgba"))


if __name__ == "__main__":
    main()
