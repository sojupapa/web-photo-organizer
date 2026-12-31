# 포토 오가나이저 수정 지시 (2026-12-31)

사용자 지시: "이제 카카오톡 브라우저에서 위치를 인식해서 올릴 수가 있으니까 ZIP 파일 안내를 밑으로 내려주고 삼성 브라우저나 Galaxy 안드로이드폰에서는 잘 안 될 수도 있는 안내를 덧붙여. 모든 걸 바꿔서 배포하되 클로드에 시켜서 map.icecrews.com 에 연결시켜"

배경: 사용자가 실기기 확인 — 카카오톡 링크로 열어 카카오톡 내부 브라우저에서 사진을 올리면 위치 정보가 인식됨. 일반 브라우저(삼성 브라우저/Chrome 등 Galaxy)에서는 EXIF GPS가 지워져 안 됨.

## 수정 사항 (index.html, 앱 assets 동일본도 동기화)

1. 사진 고르기 카드 순서 재배치:
   - 1순위(맨 위, hot 강조): "카카오톡에서 열어 사진 선택" 카드 신설/개편.
     안내: 이 페이지 링크를 카카오톡으로 보내(나에게 보내기 등) 카카오톡 안에서 열고 사진을 고르면 위치가 그대로 인식돼요. Galaxy 추천 배지.
     이 카드 버튼은 기존 사진 선택(사진첩/파일) 동작과 연결 (pickAlbum 또는 pickFileApp 재사용 가능, id 중복 주의).
   - 그 다음: 사진첩에서 선택 / 파일 앱으로 선택 (기존 유지하되 문구 조정)
   - ZIP 압축 파일로 가져오기 카드는 맨 아래로 이동. 배지 "Galaxy 가장 확실" 제거하고 "안 될 때 확실한 방법" 정도로. 단계 안내 유지.
   - 컴퓨터 폴더 카드는 ZIP 위 또는 아래 적당한 위치.
2. 삼성 브라우저/Galaxy 일반 브라우저 경고 안내 추가:
   - 사진 고르기 패널 상단 또는 카드 문구에 명시: "삼성 브라우저·Chrome 등 Galaxy 일반 브라우저에서는 사진 위치가 지워져 안 읽힐 수 있어요. 카카오톡 안에서 열거나 앱/ZIP을 쓰세요."
   - galaxyGuide details도 카카오톡 방법을 1순위 해결법으로, ZIP은 그 다음으로 순서 변경. 제목/본문 갱신.
   - 위치 못 읽었을 때 나오는 안내 문구(JS pickResult 등, 'ZIP으로 골라보세요' 류)도 카카오톡 안내를 먼저 제시하게 수정.
3. 기존 기능(쇼 그래픽, 동적 줌, 음원, 요약카드 PNG, 전체화면) 깨뜨리지 말 것. JS 문법 검사.
4. map.icecrews.com 연결 준비: repo 루트에 CNAME 파일 생성, 내용 `map.icecrews.com` 한 줄. (GitHub Pages 커스텀 도메인용. DNS는 사용자가 가비아에서 CNAME map -> sojupapa.github.io 추가 예정. www.icecrews.com은 절대 건드리지 않음.)
5. 앱: android assets의 index.html 동기화, versionCode/versionName 올려 APK 재빌드 (android/tools/build-apk.sh 사용, 기존 서명 유지). APK를 ~/workspace/your_files/poto-oganaijeo/photo-organizer.apk 로 교체.
6. 웹 복사본 ~/workspace/your_files/poto-oganaijeo/poto-oganaijeo.html 도 동일하게 교체.

배포(웹 푸시)는 호출자가 GitHub 커넥터로 수행한다. 너는 파일 수정+빌드+검증까지.
검증: node --check로 인라인 스크립트 검사, 카드 순서 grep 확인, APK badging/apksigner/zipalign 확인. 결과 요약 출력.
