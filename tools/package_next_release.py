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

VERSION = "3.3.0"
ROOT = Path(__file__).resolve().parents[1]
DESTINATION = ROOT / "artifacts" / f"next-release-{VERSION}"
SDK = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "AppData/Local/Android/Sdk")))
NOTES = """3.3.0
문명 대륙 테마를 추가했습니다. 숲과 도시를 다듬고 3D에서 나무와 건물이 지면에 눕는 문제를 수정했습니다.
여정 재생과 MP4 제작에 모두 적용됩니다. 상세 환경 자료는 Wi-Fi에서 자동으로 준비합니다.
오프라인에서도 기본 자료를 사용하며, 계절 표현은 여행지의 평년 기후를 바탕으로 합니다.
기존 앱을 삭제하지 말고 그대로 업데이트하세요.
"""

def verify_environment(project, apk):
    """AAPT strips *.gz from assets and may inflate them. Check installed paths and bytes."""
    assets = project / "app/src/main/assets/environment"
    lengths = {"world.bin": 3600 * 1800, "zones.bin": 3600 * 1800 * 2,
               "normals.bin": 720 * 360 * 24}
    with zipfile.ZipFile(apk) as package:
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
