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

VERSION = "3.4.0"
ROOT = Path(__file__).resolve().parents[1]
DESTINATION = ROOT / "artifacts" / f"next-release-{VERSION}"
SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "AppData/Local/Android/Sdk")))
NOTES = """3.4.0
여정 재생과 MP4에서 사진을 가운데 크게 보여줍니다. 재생 중 사진을 누르면 전체 화면으로 볼 수 있습니다.
다섯 가지 지도 테마에 오프라인 지역 이름을 표시합니다.
사진전을 자동 상영하는 동안 화면이 켜져 있고 ‘창가의 여행’이 함께 재생됩니다. HTML에도 항상 음악이 들어갑니다.
기존 앱을 삭제하지 말고 그대로 업데이트하세요.
"""

def verify_environment(project, apk):
    """AAPT strips *.gz from assets and may inflate them. Check installed paths and bytes."""
    assets = project / "app/src/main/assets/environment"
    lengths = {"world.bin": 3600 * 1800, "zones.bin": 3600 * 1800 * 2,
               "normals.bin": 720 * 360 * 24}
    with zipfile.ZipFile(apk) as package:
        for name in ["places/regions.bin", "photo_exhibition.html"]:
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
