"""Package both signed APKs locally; never publishes or includes signing credentials."""
import gzip
import hashlib
import json
import zipfile
import os
from pathlib import Path
import shutil
import subprocess
import sys

VERSION = "6.0.0"
ROOT = Path(__file__).resolve().parents[1]
DESTINATION = ROOT / "artifacts" / f"next-release-{VERSION}"
SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "AppData/Local/Android/Sdk")))
NOTES = """6.0.0
기본 지도와 테마에 같은 해안선과 호수를 그립니다.
여행 일기에서 지도 설정 → 오프라인 지도를 열어 여행에 필요한 구역만 받아 두세요. 저장한 지도는 여정 재생과 영상 제작에 함께 쓰입니다.
확대와 축소 사이에 도로와 건물이 서서히 나타나고 재생 중에는 새 지도 조각을 불러오지 않습니다.
기존 앱을 삭제하지 말고 사용 중인 앱과 같은 종류의 APK로 업데이트하세요.
"""

def verify_environment(project, apk):
    """AAPT strips *.gz from assets and may inflate them. Check installed paths and bytes."""
    assets = project / "app/src/main/assets/environment"
    lengths = {"world.bin": 3600 * 1800, "zones.bin": 3600 * 1800 * 2,
               "normals.bin": 720 * 360 * 24}
    with zipfile.ZipFile(apk) as package:
        if package.getinfo("assets/environment/world.hshade").compress_type != zipfile.ZIP_STORED:
            raise ValueError("Relief data must support direct access")
        for name in ["world.gaz", "place_sources.txt", "places/regions.bin", "places/localities.bin", "places/countries.txt",
                     "environment/world.hshade", "environment/grain.bin", "photo_exhibition.html",
                     "charts/index.tsv", "charts/LICENSE.TXT", "charts/COPYINGv3", "charts/COPYING.LESSERv3"]:
            if package.read("assets/" + name) != (assets.parent / name).read_bytes():
                raise ValueError(f"{apk.name} contains a stale {name}")
        for name in [*lengths, "manifest.json"]:
            payload = package.read("assets/environment/" + name)
            if payload != (assets / name).read_bytes():
                raise ValueError(f"{apk.name} contains a stale {name}")
            if name in lengths:
                if len(gzip.decompress(payload)) != lengths[name]:
                    raise ValueError(f"{apk.name} has a malformed {name}")
            else:
                index = json.loads(payload)
                if index.get("schema") != 1 or not index.get("packs"):
                    raise ValueError(f"{apk.name} has no compatible regional index")


def main():
    import argparse
    parser = argparse.ArgumentParser(description="Verify signed release packages and generate update manifests.")
    parser.add_argument("--edition", choices=("2D", "3D"))
    args = parser.parse_args()
    for edition, project in [("2D", ROOT), ("3D", ROOT.parent / "Traveler3D")]:
        if args.edition and edition != args.edition:
            continue
        destination = DESTINATION / edition
        destination.mkdir(parents=True, exist_ok=True)
        source = project / "app/build/outputs/apk/release/app-release.apk"
        apk = destination / f"My-Travel-Diary-{edition}-{VERSION}.apk"
        notes = destination / "RELEASE_NOTES.txt"
        verify_environment(project, source)
        # Validate the exact source first, before replacing any deliverable.
        notes.write_text(NOTES, encoding="utf-8")
        subprocess.run([sys.executable, str(project / "tools/prepare_app_update.py"), str(source),
                        "--tag", f"v{VERSION}", "--notes", str(notes), "--sdk", str(SDK),
                        "--output", str(destination / "source-verification.json")], check=True)
        shutil.copy2(source, apk)
        subprocess.run([sys.executable, str(project / "tools/prepare_app_update.py"), str(apk),
                        "--tag", f"v{VERSION}", "--notes", str(notes), "--sdk", str(SDK),
                        "--output", str(destination / "update-next.json")], check=True)
        (destination / "source-verification.json").unlink()
        digest = hashlib.file_digest(apk.open("rb"), "sha256").hexdigest()
        (destination / "SHA256SUMS.txt").write_text(f"{digest}  {apk.name}\n", encoding="utf-8")
        print(f"{edition}: {apk} ({apk.stat().st_size:,} bytes)")

if __name__ == "__main__":
    main()
