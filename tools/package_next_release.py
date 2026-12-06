"""Package both signed New APKs locally; never publishes or includes signing credentials."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys

VERSION = "2.5.0"
ROOT = Path(__file__).resolve().parents[1]
DESTINATION = ROOT / "artifacts" / f"next-release-{VERSION}"
SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "AppData/Local/Android/Sdk")))
NOTES = """2.5.0
홈의 여행 서재에서 여러 여행의 장소, 날짜, 글과 파일명을 한 번에 검색하세요.
연도와 기록 종류로 좁혀 원하는 날의 사진책을 열거나, 최대 12장을 골라 한 편의 사진전으로 엮을 수 있습니다.
모음집 제목과 순서는 기기에 저장됩니다. 완성한 사진전은 오프라인 HTML로 저장하고 공유할 수 있습니다.
기록이 빈 구간은 카메라만 이동하며 이동 수단과 가상 경로를 숨깁니다. 날짜 표시는 여행지 시간대를 따릅니다.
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
