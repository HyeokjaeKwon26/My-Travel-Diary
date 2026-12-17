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

VERSION = "4.5.1"
ROOT = Path(__file__).resolve().parents[1]
DESTINATION = ROOT / "artifacts" / f"next-release-{VERSION}"
SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "AppData/Local/Android/Sdk")))
NOTES = """4.5.1
여행 서재에서 전체 여행 재분석의 시작을 누르세요.
필요한 대륙별 명소 모델만 자동으로 받고 사진은 휴대폰에서 분석합니다.
중단하거나 연결이 끊겨도 완료한 여행은 유지됩니다.
기존 앱을 지우지 말고 업데이트하세요.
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
                     "environment/world.hshade", "environment/grain.bin", "photo_exhibition.html"]:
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
    for edition, project in [("2D", ROOT), ("3D", ROOT.parent / "Traveler3D")]:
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
