"""Check artifacts produced by JourneyContractAndroidTest in both editions.
Usage: python tools/verify_journey_contract.py artifacts/system-review
"""
import argparse
import csv
from datetime import datetime, timedelta, timezone
import hashlib
import json
from math import isclose, radians
from pathlib import Path
import zipfile


def require(condition, message):
    if not condition:
        raise ValueError(message)


def verify(root):
    expected = radians(0.06) * 6_371_000
    result = {"expectedMeters": expected, "stages": {}, "photoSha256": {}}
    baseline = None
    kst = timezone(timedelta(hours=9))
    for edition in ("2D", "3D"):
        folder = root / edition
        with zipfile.ZipFile(folder / "trip.zip") as archive:
            photos = sorted(hashlib.sha256(archive.read(name)).hexdigest()
                            for name in archive.namelist() if name.startswith("media/") and name.endswith(".bin"))
            require(len(set(photos)) == len(photos) == 4, f"{edition}: four distinct photos required")
            result["photoSha256"][edition] = photos
        other = root / ("2D" if edition == "3D" else "3D")
        require((folder / "other.zip").read_bytes() == (other / "trip.zip").read_bytes(),
                f"{edition}: cross-restore input differs from peer archive")
        for stage in ("import", "reopened", "restored", "cross"):
            path = folder / (stage + ".tsv")
            with path.open(encoding="utf-8") as f:
                rows = list(csv.DictReader(f, delimiter="\t"))
            key = f"{edition}/{stage}"
            require(len(rows) == 1001, f"{key}: sample count")
            if baseline is None:
                baseline = rows
            time_before = meters_before = 0
            for i, row in enumerate(rows):
                at = int(row["timeMs"])
                meters = float(row["meters"])
                lat = float(row["lat"])
                local = datetime.fromtimestamp(at / 1000, kst)
                day = (local.date() - datetime(2026, 7, 4).date()).days + 1
                require(row == baseline[i], f"{key}: divergence at {i}: {row} != {baseline[i]}")
                require(int(row["sample"]) == i and at >= time_before and meters >= meters_before - 0.01,
                        f"{key}: non-monotonic sample {i}")
                require(int(row["day"]) == day and row["label"] == f"Day {day}", f"{key}: day at {i}")
                require(not 35.18 <= lat <= 37.54, f"{key}: fabricated position at {i}")
                if row["gap"] == "true":
                    require(float(row["speed"]) == 0 and isclose(lat, 37.55, abs_tol=1e-5) and
                            isclose(meters, expected * 2 / 3, abs_tol=10), f"{key}: movement in gap at {i}")
                time_before, meters_before = at, meters
            require(abs(meters_before - expected) <= 15, f"{key}: geodesic error")
            gap = [r for r in rows if r["gap"] == "true"]
            require(any(35.18 <= float(r["cameraLat"]) <= 37.54 for r in gap), f"{key}: no camera transition")
            require(max(float(r["lat"]) for r in rows) > 37.5698, f"{key}: lost turnaround")
            result["stages"][key] = {"samples": len(rows), "gapSamples": len(gap),
                "meters": meters_before, "sha256": hashlib.sha256(path.read_bytes()).hexdigest()}
    require(result["photoSha256"]["2D"] == result["photoSha256"]["3D"], "Media bytes differ")
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    args = parser.parse_args()
    verified = verify(args.folder)
    (args.folder / "parity.json").write_text(json.dumps(verified, indent=2), encoding="utf-8")
    print("Verified 8 x 1,001 samples, 4 media hashes, two cross-edition restores.")
