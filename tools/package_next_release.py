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

VERSION = "4.0.0"
ROOT = Path(__file__).resolve().parents[1]
DESTINATION = ROOT / "artifacts" / f"next-release-{VERSION}"
SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "AppData/Local/Android/Sdk")))
NOTES = """4.0.0
세계 지도와 지구본에서 여행을 둘러보고 연도별 통계를 확인하세요.
사진만으로 여행을 만들고, 내 취향과 지난 여행에 맞춘 추억을 만나 보세요.
고른 사진으로 지도와 위치 정보 없는 화보 PDF와 음악 영상을 만들 수 있습니다.
기존 앱 위에 설치하세요.
"""

def verify_environment(project, apk):
    """AAPT strips *.gz from assets and may inflate them. Check installed paths and bytes."""
    assets = project / "app/src/main/assets/environment"
    lengths = {"world.bin": 3600 * 1800, "zones.bin": 3600 * 1800 * 2,
               "normals.bin": 720 * 360 * 24}
    with zipfile.ZipFile(apk) as package:
        if package.getinfo("assets/environment/world.hshade").compress_type != zipfile.ZIP_STORED:
            raise ValueError("Relief data must support direct access")
        for name in ["places/regions.bin", "places/localities.bin", "places/countries.txt",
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
