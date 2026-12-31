# 포토 오가나이저 Android 앱 개발 문서 (Claude Code 인계용)

## 배경
- Galaxy(One UI 9 / Android 17)는 브라우저 파일 선택 시 EXIF GPS를 지워서 웹으로는 사진 위치를 못 읽음.
- 그래서 네이티브 Android 앱이 권한(READ_MEDIA_IMAGES + ACCESS_MEDIA_LOCATION)을 받아
  MediaStore.setRequireOriginal()로 원본 EXIF GPS·날짜를 직접 읽고,
  WebView 안의 기존 지도 쇼 HTML(assets/index.html)에 JS 브리지로 주입한다.
- 전용 프로젝트. 문원(munwon)·과천 아이스크루즈·모니터링 앱과 분리. repo: sojupapa/web-photo-organizer (android/ 하위).

## 현재 상태 (v1.8, versionCode 9)
- v1.8: 유튜브 작은 플레이어(120x68)와 정지 버튼 (맨 아래 변경 기록 참고). APK 재빌드와 실기기 확인은 아직 안 함.
- v1.7: 유튜브 배경음악, 링크 미리보기(OG), 앱 페이지 주소를 https로 변경 (맨 아래 변경 기록 참고). 실기기 확인은 아직 안 함.
- v1.6: 카카오톡 우선 안내, ZIP 카드 맨 아래로, CNAME 추가 (맨 아래 변경 기록 참고).
- v1.5: 요약 카드 PNG 저장, 피날레 겹침 수정 (맨 아래 변경 기록 참고). 실기기 확인은 아직 안 함.
- v1.4: 전체화면, 요약 카드 저장·공유, 상세 지명 (맨 아래 변경 기록 참고). 실기기 확인은 아직 안 함.
- v1.3: 3D 지도 쇼, 무료 음원 스트리밍 (아래 변경 기록 참고). 실기기 확인은 아직 안 함.
- v1.1: 설치·위치 읽기 성공 (사용자 실기기 확인).
- 사용자 피드백: "위치 정보는 들어오는데 파일 앱에서 선택하기나 갤러리 앱을 선택하기를 눌러도
  내가 원하는 폴더나 갤러리 사진첩을 선택을 다시 할 수 없네"
- v1.2 수정:
  1. 네이티브 앨범/폴더 선택: MediaStore BUCKET_ID/BUCKET_DISPLAY_NAME 기준 앨범 목록(사진 수 포함)
     AlertDialog → 기간 선택(전체/올해/최근 1년/최근 3개월) → 선택 범위만 다시 스캔.
     하단 버튼은 불러온 뒤에도 "앨범·기간 다시 선택"으로 남아 재선택 가능.
  2. WebView onShowFileChooser 구현 (ACTION_OPEN_DOCUMENT, 다중 선택, accept 타입 전달)
     → 웹 버튼(파일 앱/갤러리/ZIP)도 동작. 단 앱에서는 네이티브 불러오기가 기본(위치 포함).
  3. versionCode 3 / versionName 1.2, 같은 debug 서명.

## 구조
- app/src/main/java/com/sojupapa/photoorganizer/MainActivity.kt — 단일 Activity + WebView + Bridge
  - Bridge.loadPhotos()/pickAlbum() → 앨범 피커
  - scanPhotos(bucketId, sinceMs) — 4스레드 병렬 EXIF 읽기, 진행률 __nativeProgress, 완료 __nativeLoad(JSON)
  - 썸네일: https://appassets.androidplatform.net/thumb/{id} 인터셉트 → loadThumbnail
- app/src/main/assets/index.html — 지도 쇼 (네이티브 브리지 스크립트 하단 포함)
- app/src/main/AndroidManifest.xml — minSdk 26 / targetSdk 34 (uses-sdk 필수! 빠지면 최신 One UI 설치 차단)

## 빌드 (수동, Gradle 데몬이 프록시에 막힘)
`tools/build-apk.sh 출력.apk` 한 번으로 아래 과정과 검증까지 실행한다 (약 1분).
도구: ~/workspace/android-tools/ (JDK 17, SDK 34, kotlinc, exif/classes.jar, debug.keystore)
1. aapt2 compile --dir app/src/main/res -o res.zip
2. aapt2 link -o unsigned.apk -I android.jar --manifest AndroidManifest.xml -A assets
   --min-sdk-version 26 --target-sdk-version 34 res.zip
3. kotlinc -cp android.jar:exif/classes.jar -d classes MainActivity.kt
4. d8 --lib android.jar --output dex app.jar exif/classes.jar kotlin-stdlib.jar
5. zip unsigned.apk classes.dex → zipalign -f -p 4 → apksigner sign (debug.keystore, pass android)
산출물: ~/workspace/your_files/poto-oganaijeo/photo-organizer.apk
검증: aapt2 dump badging / apksigner verify / zipalign -c

## Claude Code에게 부탁
- MainActivity.kt 코드 리뷰: 앨범 피커·기간 필터·onShowFileChooser·스캔 로직의 버그/개선점.
  특히 DATE_TAKEN이 0인 사진의 기간 필터 누락, 대량 사진 메모리, 다이얼로그 회전/재생성,
  파일 선택 취소 콜백 처리, 권한 거부 후 재요청 흐름.
- 발견한 문제는 직접 수정하고, 수정 내역을 이 문서 하단 "변경 기록"에 남겨라.
- 빌드는 위 수동 파이프라인으로 검증하라 (스크립트 /tmp/build-apk.sh 참고 가능하면 재생성).

## 변경 기록
- v1.2 (2026-12-31): 앨범·기간 선택, onShowFileChooser, 재선택 버튼 유지.
- v1.2 코드 리뷰 수정 (2026-12-31, 버전 번호 변경 없음, **빌드·실기기 미검증**):
  - 기간 필터: DATE_TAKEN이 NULL/0인 사진이 빠지던 문제 수정. 후보에 포함한 뒤 EXIF 날짜, 없으면 DATE_MODIFIED로 판정.
  - EXIF 날짜: 여러 스레드가 SimpleDateFormat 하나를 공유해 날짜가 틀어질 수 있던 문제 수정. "0000:00:00" 날짜는 무시.
  - 파일 선택: ".zip" 등 확장자 accept를 MIME으로 변환, 폴더 모드에서도 여러 파일 선택 허용, 선택 화면 실행 실패 시 안내.
    (취소 콜백은 기존 코드가 정상이라 유지)
  - 권한: 버튼으로 요청해 허용하면 앨범 창을 바로 표시. 권한 창이 더 뜨지 않는 상태면 앱 설정으로 이동하는 창 표시.
  - 다이얼로그: 버튼 연타 시 중복 표시 방지, 종료된 Activity에 표시 방지, onDestroy에서 닫기.
  - 재생성: AndroidManifest.xml의 configChanges 확대 (폴드·멀티윈도우·다크 모드 전환 때 불러온 사진이 사라지지 않게).
  - 종료: onDestroy에서 WebView와 파일 콜백 정리 (누수·배경음악 잔류 방지).
  - "올해" 기간 시작의 밀리초를 0으로 맞춤.
  - 남은 항목 (미수정):
    - 스캔 결과를 JSON 하나로 전달하므로 수만 장이면 메모리 사용량이 큼. 필요하면 분할 전달로 변경.
    - (v1.4에서 수정) 요약 카드 저장: 캔버스 오염과 blob 다운로드 미처리.

## 추가 요구사항 (사용자 피드백 2026-12-31)
### 쇼 개선
사용자: "쇼가 너무 단조롭네. 처음에 외국을 갔다 오니 한국에서 움직일 때는 너무 짧은 거리만
움직이는 것처럼 보여서 왜곡이 되는 것 같아. 다시 한국에 돌아왔을 때는 좀 더 자세하고
디테일하게 한국 지도가 커져야 될 것 같고 지도도 좀 더 3D나 멋있게 나왔어야 될 것 같아요."
- 동적 줌: 해외 구간은 지구본/세계 뷰, 한국 복귀 시 한국 지도 크게 확대(도시 단위 디테일).
  거리 비례 카메라 고도, 부드러운 줌 인/아웃 전환.
- 3D 느낌: 글로브 투영 또는 기울인 3D 지도, 지형 음영, 네온 경로 입체감, 도착 파티클, 사진 카드 3D 등장.
- 단조로움 해소: 챕터 전환 타이포, 속도 변화, 경로 그리기 애니메이션, 마커 펄스, 누적 거리 카운트업 강조.
- 웹 쇼 HTML(assets/index.html 원본)과 앱 assets 동시 갱신.

### 무료 음원 자동 재생
사용자: "음악도 무료 소스를 통해 현재 인기 있는 무료 음원 내지는 스트리밍할 수 있는 무료 음원이 자동으로 넣어줄 순 없니"
- Pixabay Music / Free Music Archive / Bensound 등 라이선스 확인 가능한 무료 소스에서
  인기 여행·시네마틱 트랙 목록 내장(스트리밍 URL + 출처/라이선스 표기).
- 쇼 시작 시 자동 재생, 트랙 선택/다음 곡/볼륨, 오프라인 시 무음 폴백.
- 저작권 불명 음원 금지. 소스 검증 근거를 이 문서에 남길 것.

### 배포까지 Claude가 직접
- 개발 → 빌드 → repo(sojupapa/web-photo-organizer) 푸시 → APK 배포 파일
  (~/workspace/your_files/poto-oganaijeo/photo-organizer.apk) 준비까지 Claude Code가 수행.
- 웹 쇼는 repo 루트 index.html(GitHub Pages)도 갱신.

## 변경 기록 v1.3 (2026-12-30, versionCode 4)
위 "추가 요구사항" 반영.

### 쇼
- 엔진 교체: 메르카토르 평면 → 카메라 하나로 지구본(폭 약 104°)부터 도시(약 1°)까지 이어지는 3D 투영.
  바탕은 WebGL 셰이더(지형 음영·대기·조명), 경로·마커·글자는 2D 캔버스. WebGL이 없으면 2D만으로 같은 투영을 그린다.
- 카메라 고도는 이동 거리에 비례 (`targetCam`, `bumpFor`). 예: 서울→과천 15km는 폭 1.0°, 서울권→부산은 5.4°.
- 해외→한국: 지구본 → 한국 전체(6.4°) → 도시로 내려가는 `dive` 단계. 가까이서 해안선·시도 경계·강·도로·도시 이름 표시.
- 경로 아치와 빛의 커튼, 비행기 아이콘, 지면 고리·빛기둥·파티클, 마커에서 튀어나오는 사진 카드.
- 챕터: 월 외에 나라가 바뀔 때도 표시("일본", "다시, 한국"). 장거리는 묵직하게, 단거리는 빠르게. 사진이 많은 곳은 오래 머문다.
- 결산 숫자가 끝까지 오르지 않고 멈추던 기존 버그 수정.
- 느린 기기에서는 캔버스 해상도를 자동으로 낮춘다.

### 지도 자산 (`tools/bake_map.py`로 재생성)
- 지형: Terrain Tiles(AWS Open Data, terrarium). 원자료 SRTM·GMTED2010·ETOPO1. 페이지 하단에 표기.
- 시도 경계·강·도로: Natural Earth 10m (public domain). 해안선은 같은 고도 자료의 등고선이며 휴전선 부근은 근사로 자른다.

### 음원 검증 (2026-12-30 확인)
| 곡 | 작곡 | 라이선스 | 스트리밍 | 근거 페이지 |
|---|---|---|---|---|
| Wanderlust | Scott Buckley | CC BY 4.0 | upload.wikimedia.org (MP3) | commons.wikimedia.org/wiki/File:Scott_Buckley_-_Wanderlust.oga |
| Chasing Daylight | Scott Buckley | CC BY 4.0 | 〃 | …/File:Scott_Buckley_-_Chasing_Daylight.oga |
| Beyond These Walls | Scott Buckley | CC BY 4.0 | 〃 | …/File:Scott_Buckley_-_Beyond_These_Walls.oga |
| The Climb | Scott Buckley | CC BY 4.0 | 〃 | …/File:Scott_Buckley_-_The_Climb.oga |
| Carefree | Kevin MacLeod | CC BY 4.0 | incompetech.com (MP3) | ISRC USUAN1400037 |
| Life of Riley | Kevin MacLeod | CC BY 4.0 | 〃 | ISRC USUAN1400054 |
| Inspired | Kevin MacLeod | CC BY 4.0 | 〃 | ISRC USUAN1600022 |
| Beauty Flow | Kevin MacLeod | CC BY 4.0 | 〃 | ISRC USUAN1900008 |

- 라이선스 근거: Buckley는 Commons API의 LicenseShortName과 원작자 곡 페이지("released under CC-BY 4.0"),
  scottbuckley.com.au/library/using-this-music/ 를 대조. MacLeod는 incompetech.com/music/royalty-free/pieces.json 의
  곡별 `license` 필드와 FAQ를 대조. 표기는 음악 패널과 페이지 하단에 있다.
- 응답 근거: 8곡 모두 `curl -r 0-262143` → HTTP 206, ffprobe로 MP3 44.1kHz 확인.
- Buckley 곡은 원작자 서버의 대역폭이 제한적이라고 FAQ에 있어 Commons 파일을 쓴다.
- **곡별 인기 순위는 확인하지 못했다.** Last.fm은 자동 조회를 막고 ListenBrainz는 토큰이 필요했다.
  작곡가의 인지도(MacLeod는 Wikipedia·Chartmetric 등)와 곡 분위기로 골랐다.
- 제외: Pixabay(자동 접근 403으로 곡별 라이선스 확인 불가), Bensound·FMA(곡별 검증을 하지 않음).
- 동작: 쇼 시작 시 자동 재생. 브라우저가 막으면 첫 터치 때 시작. 끝나면 다음 곡. 연결 실패 시 무음으로 쇼를 계속하고 30초 뒤 또는 온라인 복귀 때 재시도.

### 앱
- INTERNET 권한 추가. 없으면 앱에서 스트리밍이 불가능하다. 사진은 여전히 업로드하지 않는다.
- 외부 링크는 브라우저로 열기, 앱이 뒤로 가면 쇼와 음악 일시정지.
- 앱 불러오기 버튼은 `AndroidBridge`가 있을 때만 만든다. 그래서 웹과 앱이 같은 index.html을 쓴다.

### 검증
- headless Chromium: 데모 12곳 전 구간 재생, ZIP(GPS), 브리지 모의 호출, 요약 카드, 장소 지정, 음악 패널·오프라인 폴백.
- 음악 재생은 curl로 받은 실제 파일을 실제 응답 헤더로 공급해 확인했다 (시험 브라우저는 외부망 차단).
- 실기기(Galaxy WebView)에서의 프레임 속도와 소리는 미확인.

### 배포 상태 (2026-12-30)
- APK와 웹 파일(your_files/poto-oganaijeo/)은 v1.3으로 교체 완료.
- repo 푸시는 완료 확인 안 됨: 커넥터의 `push-files`가 12분 동안 응답 없이 종료되었고, 이후 github.com·api.github.com 연결도 시간 초과.
  다시 푸시하기 전에 main의 HEAD가 `c9135b9`인지 확인할 것. 푸시할 파일은 ~/workspace/photo-organizer-repo/ 에 준비되어 있다.

## 변경 기록 v1.4 (2026-12-31, versionCode 5)
요구사항: docs/FEEDBACK-V14.md

- 전체화면: 웹은 Fullscreen API(webkit 접두사 포함), 거부·미지원이면 `.stage-shell.fs`로 창을 채우고 안내.
  앱은 `AndroidBridge.setFullscreen` → 시스템 바 숨김 + `.fs`. 뒤로 가기로 해제(`__nativeExitFullscreen`). `onShowCustomView`도 구현.
- 요약 카드: 앱은 `AndroidBridge.saveImage/shareImage(base64, 이름)` → MediaStore `Pictures/포토오가나이저`.
  API 28 이하는 WRITE_EXTERNAL_STORAGE를 저장할 때 요청. 썸네일 응답에 CORS 헤더를 붙여 캔버스 오염을 막고, 그래도 막히면 사진 없이 저장.
  저장한 카드는 "전체 사진" 스캔에서 뺀다.
- 상세 지명: `DISTRICTS_RAW`(오프라인 사전, 반경이 있으면 동네) → 없으면 Nominatim reverse(zoom 16).
  장소당 1회, 1.1초 간격, 2회 연속 실패 시 중단, localStorage `po.geo.v1`. 좌표는 소수 3자리로 줄여 보낸다. 데모는 조회하지 않는다.
- 묶음 반경 16km → 3km. 16km로는 마포·여의도·강남이 한 장소가 된다. 64곳을 넘으면 전처럼 반경을 넓히고, 사진이 가장 많은 동네 이름을 쓴다.
  짧은 이동이 보이도록 `targetCam`·`fitCam`의 최소 폭도 줄였다.
- 거리 구간별 줌: `ZOOM_KR`/`ZOOM_WORLD` 표를 `spanFor`가 보간한다. 짧은 이동은 옆으로 휘는 곡선·혜성 꼬리·도착 신호·비행 중 틸트.
- 서울 상세 지도: `SEOUL_ASSETS`(z12 고도 음영, 25개 구 경계, 한강·하천). `tools/bake_seoul.py`로 생성. 다른 지역은 기존 해상도 그대로다.
  도로·교량은 Overpass 서버가 모두 응답하지 않아 넣지 못했다.
- 아이폰 안내: "제거하는 경우가 있다, 기기·버전에 따라 다르다" 수준으로만 적었다. 실제 iPhone 확인 전에는 단정하지 말 것.
- 검증: 인라인 스크립트 `node --check`, jsdom 시나리오(웹·폴백·앱 브리지), headless-gl + Skia로 실제 셰이더·화면 렌더링, APK 서명·정렬.
  실제 브라우저와 실기기는 미확인.

## 변경 기록 v1.5 (2026-12-31, versionCode 6)
요구사항: docs/FIX-SUMMARY-CARD.md

- 요약 카드 파일명은 `나의-발자취-요약.png`로 고정. 일반 브라우저는 download, 인앱 브라우저(`IN_APP`, UA 판별)는
  `#cardView` 미리보기(data:image/png) + 길게 눌러 저장 + 가능하면 Web Share(files).
- 네이티브: 이름에 .png가 없으면 붙인다. 고정 이름이라 겹칠 수 있어, 이름 충돌로 실패하거나(API 29+) 파일이 이미 있으면(API 28 이하) 시각을 붙인다.
- 피날레: `setFinale()`이 `.stage-shell.fin`을 함께 켜서 HUD·stage-bar·음악 창을 감춘다. 모바일은 콜라주·통계를 줄이고 넘치면 스크롤.
- 검증: `node --check`, jsdom 시나리오(웹·카카오톡 UA·Web Share·앱 브리지), APK 서명·정렬. 실제 브라우저 화면과 실기기는 미확인.

## 변경 기록 v1.6 (2026-12-31, versionCode 7)
요구사항: docs/FEEDBACK-KAKAO-DOMAIN.md

- 사용자 실기기 확인: 카카오톡 내부 브라우저에서는 사진 위치가 읽힌다. 일반 브라우저(삼성 브라우저·Chrome)에서는 지워진다.
- 카드 순서: 카카오톡(`pickKakao`, `inAlbum` 재사용) → 사진첩 → 파일 앱 → 컴퓨터 폴더 → ZIP. 카드 위에 일반 브라우저 경고(`browserWarn`).
- 위치를 못 읽었을 때의 안내는 `GPS_TIP` 하나로 모았다. 카카오톡 → ZIP 순서이고, 이미 카카오톡 안(`IN_KAKAO`)이면 ZIP만 안내한다.
- repo 루트 `CNAME`: map.icecrews.com (GitHub Pages). DNS는 사용자가 추가한다.
- 검증: 카드 순서·id 중복·동기화만 grep/cmp로 확인. **`node --check`, APK 빌드, 배포 폴더 교체는 실행 권한이 없어 미완료.**

## 변경 기록 v1.7 (2026-12-31, versionCode 8)
요구사항: docs/TASK-OG-YOUTUBE.md

- OG/트위터 메타와 `og-image.png`(1200x630, repo 루트).
- 유튜브 배경음악: `parseYouTubeId`, `loadYouTubeApi`, `music` 안의 `yt*`. 기존 오디오와 같은 `music.sync()`를 따른다.
  - 플레이어는 숨기지 않는다. 음악 창을 닫아도 200x200으로 남고(`.music-panel.yt:not(.on)`), 피날레는 플레이어를 가리므로 그때 재생을 멈춘다.
  - iframe은 DOM에서 옮기면 다시 로드된다. 위치는 CSS로만 바꾼다.
  - 재생할 수 없는 영상이면 이유를 알리고 무료 음원으로 돌아간다. 저장 키: `po.yt`(주소), `po.src`(yt/free).
- 앱 페이지를 `file://` 대신 `https://appassets.androidplatform.net/index.html`로 연다(`PAGE_URL`, 인터셉트로 응답).
  file://은 Referer가 없어 유튜브가 오류 153으로 거부한다. 출처가 바뀌어 기존 앱의 localStorage(음량·지명 캐시)는 한 번 초기화된다.
- 썸네일 응답의 `Access-Control-Allow-Origin: *` 제거: 페이지와 출처가 같아 필요 없고, 외부 iframe이 사진을 읽지 못하게 한다.
- 검증: 문법 검사, jsdom 시나리오(가짜 YT 플레이어), APK 서명·정렬. 실제 유튜브 재생, 브라우저 화면, 실기기는 미확인.

## 변경 기록 v1.8 (2026-12-31, versionCode 9)
- 사용자 실기기 피드백: 음악 창을 닫아도 유튜브가 크게 남아 지도 쇼를 가린다.
- 주소 적용 또는 창 닫기 = 축소(120x68, 재생 유지), 작은 플레이어 탭 = 확대, ■ = 완전 정지(`music.stopYoutube`, iframe 제거, 음악 끔).
- 위치는 쇼 화면 우하단, 조작 막대 위. 막대의 줄 수가 달라지므로 실제 높이를 `--bar-h`로 잰다. 사진 카드는 `.stage-shell.yt-mini`일 때 비켜난다.
- **약관 주의**: 유튜브는 플레이어를 최소 200x200으로 요구하고 플레이어 위에 다른 요소를 겹치지 못하게 한다.
  120x68과 탭용 투명 버튼(`#ytExpand`)은 사용자 요청에 따른 것으로 이 기준에 못 미친다.
- 검증: 코드 재검토와 두 index.html 일치(cmp)만 확인. **인라인 JS 문법 검사, 동작 시험, APK 빌드는 실행 권한이 없어 미완료.**

## 유튜브 플레이어 숨김 (2026-12-31, 버전 번호는 아직 안 올림)
v1.7·v1.8의 "플레이어는 숨기지 않는다", 120x68 축소, `--bar-h`, `.yt-mini`, `#ytExpand`, `#ytMiniStop`은 모두 없앴다.
- 원인: 음악 창 머리글의 인라인 `display:flex`가 축소 상태의 `display:none`을 이겨 제목·정지·✕가 찌그러진 채 남았다. 이미 닫힌 상태라 ✕도 효과가 없었다.
- 주소 적용 또는 ✕ = 창 전체를 투명 1px로 잘라 숨김(`.music-panel.yt:not(.on)`, `inert`), 소리는 유지. 다시 열면 플레이어가 보인다. 정지 = iframe 제거, 음악 끔, 창 닫기.
- **약관 주의**: 플레이어를 숨기고 소리만 재생하는 것은 사용자 요청이며 유튜브 API 정책(최소 200x200, 소리만 분리 금지)에 어긋난다.
