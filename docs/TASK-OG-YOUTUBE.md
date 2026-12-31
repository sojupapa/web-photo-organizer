# 작업: OG 미리보기 + 유튜브 배경음악

포토 오가나이저(index.html 단일 파일, android/ 앱이 같은 HTML을 assets로 사용)를 개선하고 배포까지 완료하라.
기존 기능(카카오톡 안내 1순위, ZIP 하단, 무료 음원 선택, 내 음원 업로드, 동적 줌 쇼, 요약카드 PNG 등)은 깨뜨리지 마라.

## 1. 링크 공유 미리보기(OG)
- index.html <head>에 추가:
  - og:type=website, og:site_name=포토 오가나이저
  - og:title, og:description (한국어, 사진 발자취 지도 쇼 소개)
  - og:url=https://map.icecrews.com/
  - og:image=https://map.icecrews.com/og-image.png (절대 URL), og:image:width=1200, og:image:height=630
  - twitter:card=summary_large_image, twitter:title/description/image 동일
  - meta description도 추가
- og-image.png는 이미 repo 루트에 준비됨(사용자 제공 과천 아이스크루즈 맵 일러스트를 1200x630으로 가공, 517KB). 새로 만들거나 덮어쓰지 마라.
- android assets의 index.html에도 동일 반영(앱 안에서는 og 무해).

## 2. 유튜브 배경음악
- 음악 선택 UI에 "유튜브 주소로 배경음악" 입력란+적용 버튼 추가.
  - 예: https://youtu.be/W9kVFrYLpug?si=... , youtube.com/watch?v=..., /shorts/..., /live/..., music.youtube.com 등에서 영상 ID 파싱. 잘못된 주소면 한국어 오류 안내.
- YouTube IFrame Player API(https://www.youtube.com/iframe_api) 사용.
  - 유튜브 약관상 플레이어를 숨기지 마라: 작은 플레이어(예: 200x113 또는 반응형 최소 크기)를 음악 영역에 표시. display:none/0크기/화면 밖 배치 금지.
  - 재생/일시정지/볼륨 슬라이더 연동. 쇼 시작 시 함께 재생, 쇼 일시정지/종료 시 함께 멈춤(기존 배경음악 동기화 로직과 같은 방식).
  - 곡이 끝나면 반복 재생(loop) 또는 처음부터 다시 재생.
  - 기존 무료 음원/내 음원과 상호 전환: 유튜브 선택 시 기존 오디오 정지, 기존 음원 선택 시 유튜브 정지.
  - 마지막 유튜브 주소는 localStorage에 저장해 재방문 시 복원(자동재생은 사용자 제스처 후에만).
- 앱 WebView에서도 동작하게: android MainActivity의 WebView 설정 확인(JavaScript, DOM storage, 미디어 자동재생 정책 setMediaPlaybackRequiresUserGesture(false) 등 필요한 것만 최소 수정).

## 3. 배포
- 웹사이트: 이 repo는 sojupapa/web-photo-organizer, GitHub Pages + CNAME(map.icecrews.com). 푸시는 Muse 쪽에서 할 수 있으니, 너는 파일 변경을 완료하고 변경 파일 목록을 보고하라. (git push 직접 시도하지 마라 — 권한 카드 문제)
- APK: android/tools/build-apk.sh 로 재빌드. versionCode/versionName을 올려라(현재 v1.6/versionCode 7 → v1.7/versionCode 8). 빌드 산출물을 ~/workspace/your_files/poto-oganaijeo/photo-organizer.apk 로 교체하고, ~/workspace/your_files/poto-oganaijeo/poto-oganaijeo.html 도 최신 index.html로 교체하라.
- 검증: 인라인 JS 문법 검사(node --check 등), og 메타 존재 grep, og-image.png 크기/치수 확인, APK 서명·zipalign 확인, 유튜브 ID 파싱 단위 테스트(youtu.be/watch/shorts/잘못된 주소).

## 보고 형식
변경 파일, 검증 결과, APK 버전, 남은 수동 단계(푸시 등)를 한국어로 간결히 보고하라.
