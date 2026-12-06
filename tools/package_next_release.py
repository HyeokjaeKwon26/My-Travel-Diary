"""Package both signed New APKs locally; never publishes or includes signing credentials."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys

VERSION = "2.6.1"
ROOT = Path(__file__).resolve().parents[1]
DESTINATION = ROOT / "artifacts" / f"next-release-{VERSION}"
SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "AppData/Local/Android/Sdk")))
NOTES = """2.6.1
여행을 만들거나 기존 일기를 열어 방문 지역과 계절, 이동 기록에 맞는 한국어·영어 제목을 고를 수 있습니다.
부제는 여행 기록을 바탕으로 자동 생성되며 직접 쓰거나 숨길 수 있습니다.
선택한 제목과 부제가 사진책과 영상의 시작·마지막 장면에 반영됩니다.
영상에서 시간대에 따라 지도 색이 바뀌고 지나온 길이 금빛으로 표시됩니다. 자동차가 경로선에서 벗어나던 문제도 고쳤습니다.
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
