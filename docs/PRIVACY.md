# Privacy and data handling / 개인정보 안내

> Current source update / 현재 소스 변경: optional app-owned media copies and photo-inclusive ZIP backups are now supported. Statements below about backups without photos refer to the legacy JSON format and previously published APKs. Copies and ZIPs contain original media and metadata; ZIPs are not encrypted. 휴지통에서는 보관본을 유지하며 여행을 영구 삭제하거나 앱을 제거하면 앱 내부 보관본도 삭제됩니다. [Details / 상세 안내](PORTABLE_MEMORIES.md)

## 한국어

- 타임라인 파일, 사진 분석, 여행 재생과 영상 생성은 기기에서 처리합니다. 타임라인 파일이나 사진 원본을 업로드하는 서비스는 없습니다.
- **Internet street detail은 기본적으로 꺼져 있습니다.** 지도 설정에서 켜면 현재 화면에 필요한 OpenStreetMap 타일을 Wi-Fi 또는 모바일 데이터로 요청합니다. 공급자는 IP 주소와 요청 지역을 나타내는 타일 좌표를 받습니다. 전체 여행의 도로 타일을 일괄 다운로드하지 않습니다.
- 지도 캐시는 최대 96 MiB이며 공급자의 캐시 만료 규칙을 따릅니다. 캐시가 없으면 내장 지도가 표시됩니다. 영상에는 제작 시작 시점에 저장된 도로 타일을 사용합니다.
- 기기에 내장된 ML Kit로 장면과 얼굴을 분석합니다. 앱은 사진별 얼굴 수와 표정 등을 반영한 종합 점수를 기기에 저장합니다. 얼굴 좌표를 저장하거나 인물의 신원을 식별하지 않습니다. SDK는 기기·앱·성능·사용 진단 정보를 전송할 수 있습니다. 이는 사진 원본 업로드와 다릅니다. [Google의 데이터 공개 안내](https://developers.google.com/ml-kit/android-data-disclosure)를 참고하세요.
- 사진 선택 결과는 앱 내부에 저장하지만 원본 사진을 복사하지 않습니다. 갤러리 원본 삭제나 접근 권한 변경으로 사진이 보이지 않을 수 있습니다. 이미 저장한 MP4는 독립된 파일입니다.
- 여행 백업에는 위치 기록과 사진 연결 정보가 포함되며 원본 사진은 포함되지 않습니다. 앱 삭제 전 백업과 원본을 따로 보관하세요. 복원은 기존 여행을 덮어쓰지 않고 새 여행을 만듭니다.
- 영상의 장소 이름 일반화 옵션은 경로, 지도 글자, 사진 속 주소·얼굴 등을 가리지 않습니다. 공유 전 영상을 확인하세요. 공유 대상은 Android 공유 화면에서 직접 선택합니다.

## English

Timeline import, photo analysis, playback and video creation run on your device. The app has no service for uploading Timeline files or original photos.

**Internet street detail is off by default.** Enabling it requests visible-area tiles from OpenStreetMap over Wi-Fi or mobile data. The provider receives your IP address and tile coordinates revealing the requested area. The app does not bulk-download street tiles for a whole trip. The 96 MiB cache follows provider expiry rules; missing detail falls back to the bundled map. Export uses the street tiles cached at the start of rendering.

Bundled ML Kit models analyze scenes and faces locally. The app stores a face count and an aggregate portrait score for each analyzed photo on the device. It does not save facial coordinates or identify people. The SDK may send device, app, performance and usage diagnostics, separate from photo contents; see [Google's disclosure](https://developers.google.com/ml-kit/android-data-disclosure).

Saved photo choices are not copies of original images. Gallery deletion or permission changes can make photos unavailable. Saved MP4 videos are independent files. Journey backups contain location records and photo references, not originals. Keep backups and originals before uninstalling. Restore creates a new trip rather than overwriting an existing one.

Generalizing place names does not hide routes, map labels or information inside images. Review exports before sharing. You choose recipients in the Android sharesheet.

Map attribution and policy: [OpenStreetMap copyright](https://www.openstreetmap.org/copyright) · [Tile usage policy](https://operations.osmfoundation.org/policies/tiles/).

## 앱 내 업데이트 (New 2.1.0)

앱 실행 또는 백그라운드에서 다시 열 때 기본으로 공식 GitHub의 공개 배포 정보를 확인하며, 업데이트 창에서 자동 확인을 끌 수 있습니다. GitHub에는 HTTP 연결에 필요한 IP 주소 등의 일반 연결 정보가 전달됩니다. 여행 기록·위치·사진·개인 식별자는 요청에 첨부하지 않습니다. APK는 사용자가 다운로드를 누르거나 선택형 Wi-Fi 자동 받기를 켰을 때 받아 앱의 캐시에 보관하며, 설치는 Android 확인 화면에서 승인해야 합니다. [동작과 배포 조건](IN_APP_UPDATES.md)

## 테마용 환경 지도 · Regional scenery

다섯 가지 지도 테마를 사용하면 재생이나 영상 제작을 준비할 때 [GitHub 지도 저장소](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps)에서 파일 목록과 필요한 지역 자료를 받을 수 있습니다. 기본 설정은 데이터 요금이 없는 Wi-Fi입니다. GitHub와 파일 제공 서버는 IP 주소와 요청한 구역 번호를 받습니다. 각 구역은 위도와 경도 각각 10도 범위입니다. 사진, 타임라인 파일, 정확한 GPS 좌표는 이 요청에 포함하지 않습니다.

지도 설정에서 **받지 않음**을 선택하거나 오프라인 모드를 사용하면 저장된 자료만 사용합니다. 환경 자료는 앱 내부에 최대 64 MiB까지 저장합니다. **상세 자료 삭제**는 자동 다운로드를 끄고 이 캐시를 지우며 여행 기록과 사진은 유지합니다.

The five illustrated themes can fetch an index and regional files from GitHub Releases when preparing playback or video export. By default, these requests use unmetered Wi-Fi. GitHub and its file hosts receive the IP address and identifiers for the requested 10° by 10° regions. These requests contain no photos, Timeline files or exact GPS coordinates.

Select **받지 않음** or use offline mode to rely on bundled and cached data. The private scenery cache holds up to 64 MiB. **상세 자료 삭제** clears it and disables automatic scenery downloads. It leaves trips and photos intact.

## 사진 속 명소와 일기 초안 · Landmarks and diary drafts

**명소 인식 → 받기**를 누르거나 **전체 여행 재분석 → 시작** 후 필요한 모델을 자동으로 받을 때 Kaggle과 파일 제공 서버가 IP 주소와 지역별 모델 요청을 받습니다. 사진과 GPS 좌표는 요청에 포함하지 않습니다. 내려받은 모델은 앱 내부에 저장하며 같은 창에서 삭제할 수 있습니다. 명소 인식과 일기 초안 생성은 기기에서 처리합니다. **위키백과에서 지명 검색**을 누르면 브라우저가 해당 지명으로 위키백과에 검색을 요청합니다.

When you download a model manually or start a library scan that downloads missing models, Kaggle and its file hosts receive your IP address and the requested region model. The request contains no photos or GPS coordinates. You can delete downloaded models from the same dialog. Landmark inference and diary drafts run on the device. Choosing the Wikipedia lookup opens a search for that place name in your browser.


## 테마 상세 지도와 사진 재구성 · 5.0.0

**테마 상세 지도**는 기본적으로 꺼져 있습니다. 켜면 [OpenFreeMap](https://openfreemap.org/)에 IP 주소와 화면에 보이는 지도 구역의 타일 좌표가 전달됩니다. 앱은 도로·물길·건물 등 지도 자료를 최대 64MiB까지 별도로 저장합니다. 오프라인 재생과 영상 제작에는 저장된 자료만 사용합니다.

**전체 재구성**은 접근을 허용한 갤러리에서 여행 기간에 촬영한 사진을 찾아 기기에서 분석합니다. 변경안을 확인하고 적용해야 여행에 반영됩니다. **일반 재분석**은 이미 등록한 사진만 처리합니다.

The optional theme detail layer is off by default. When enabled, OpenFreeMap receives your IP address and the tile coordinates of the visible area. The app caches up to 64 MiB of vector data. Offline playback and exports use cached data only. Full reconstruction scans accessible gallery photos from the trip dates on your device and waits for confirmation before applying changes. Standard reanalysis uses only photos already in the trip.

[OpenFreeMap](https://openfreemap.org/) · © [OpenMapTiles](https://openmaptiles.org/) · © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright)

## 5.5.0 · 위치 보호, 회고와 분할 백업

여행 회고는 기기에서 계산한 여행 통계와 사진의 주제 분류를 사용합니다. 회고 작성에 외부 생성형 AI 서비스를 호출하지 않습니다. 회고 파일과 포스터는 직접 선택한 위치에 저장됩니다.

공개 전 위치 보호에서는 선택한 반경 안의 사진과 GPS를 확인할 수 없는 사진을 제외합니다. 사진 자체에 보이는 사람, 주소, 간판은 가리지 않습니다. 직전 재분석과 재구성을 되돌릴 정보는 앱 내부에 저장합니다. 분할 백업은 원본과 여행 기록을 암호화하지 않고 선택한 폴더에 저장합니다. 폴더를 공유하면 위치와 사진이 공개될 수 있습니다.

Travel retrospectives use the trip index and existing on-device photo classifications. No external generative service receives the draft. The protected photo editor excludes photos in the chosen areas and those without confirmed GPS. Faces and text in photographs remain visible. The app retains a local revision for undo. Folder backups include unencrypted originals and travel records. Keep the entire folder private.
