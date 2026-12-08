"""Package both signed New APKs locally; never publishes or includes signing credentials."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys

VERSION = "2.8.0"
ROOT = Path(__file__).resolve().parents[1]
DESTINATION = ROOT / "artifacts" / f"next-release-{VERSION}"
SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "AppData/Local/Android/Sdk")))
NOTES = """2.8.0
이동 거리와 방문 날짜를 고려해 여행 사진을 고릅니다. 긴 이동 구간에서도 여러 지점의 사진이 재생됩니다.
기기에서 사진의 구도와 인물 표정, 장면의 다양성을 분석합니다. 직접 고른 대표 사진은 유지합니다.
여행 일기에서 자동으로 고른 사진과 선택 이유를 확인할 수 있습니다.
"""

def main():
    for edition, project in [("2D", ROOT), ("3D", ROOT.parent / "Traveler3D")]:
        destination = DESTINATION / edition
        destination.mkdir(parents=True, exist_ok=True)
        source = project / "app/build/outputs/apk/release/app-release.apk"
        apk = destination / f"My-Travel-Diary-{edition}-New-{VERSION}.apk"
        notes = destination / "RELEASE_NOTES.txt"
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
