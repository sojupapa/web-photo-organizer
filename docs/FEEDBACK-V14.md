# 포토 오가나이저 v1.4 피드백 반영 (Claude Code 직접 개발·배포)

작업 디렉터리: ~/workspace/photo-organizer-repo (index.html = 웹, android/ = 앱, android/app/src/main/assets/index.html = 앱 내장 쇼)
배포 파일: ~/workspace/your_files/poto-oganaijeo/photo-organizer.apk , ~/workspace/your_files/poto-oganaijeo/poto-oganaijeo.html

사용자 피드백 (v1.3 실기기):
1. 전체 화면 보기가 안 됨
2. 요약카드 저장이 안 됨
3. 지명을 더 자세히: 서울 안에서도 마포·여의도·강남 수준, 외국도 마찬가지 상세 지명
4. 지도쇼 그래픽은 마음에 듦. APK 말고 웹사이트 버전도 이렇게 보이게 (웹 index.html에 v1.3 그래픽/동적줌/음원 동기화 — 이미 같은 파일이면 확인만)

구현 요구:
- 전체화면: 웹은 Fullscreen API(requestFullscreen, 실패 시 폴백 안내), 앱 WebView는 onShowCustomView/몰입 모드(WindowInsetsController hide system bars) + JS 브리지로 네이티브 전체화면 토글. 버튼이 실제로 동작하게.
- 요약카드 저장: 웹은 canvas→PNG 다운로드(a[download], 실패 시 새 탭). 앱은 JS 브리지로 base64 PNG를 받아 MediaStore Images(Pictures/포토오가나이저)에 저장 + 토스트, 공유 인텐트도 제공. 파일명 날짜 포함.
- 상세 지명: 역지오코딩 세분화. 오프라인 폴백 사전 내장: 서울 25개 구 중심좌표+주요 동네(여의도, 마포/홍대, 강남/역삼, 잠실, 성수, 이태원, 명동, 종로, 용산, 목동, 노원, 강서, 송파, 서초, 광진/건대, 영등포, 구로, 관악/서울대, 동대문, 중랑, 은평, 강북, 도봉, 동작, 금천, 강동, 중구, 서대문, 성북, 강북 등)와 과천/수도권 주요 도시, 해외 주요 도시 구역(이스탄불 술탄아흐메트/탁심/레벤트, 삿포로, 시드니, 오사카, 도쿄 신주쿠/시부야 등). 가장 가까운 지명을 거리 기준 선택, 표기 예: "서울 마포", "서울 여의도", "이스탄불 레벤트". 온라인이면 Nominatim reverse(zoom=14~16, ko) 캐싱(localStorage/메모리)으로 보강하되 실패 시 오프라인 사전. 과도한 호출 방지: 장소 클러스터당 1회, 캐시.
- 웹/앱 index.html 동일하게 유지 (한쪽 수정 후 복사 동기화).
- APK 재빌드: android/tools/build-apk.sh 사용, versionCode 5, versionName 1.4, 같은 debug 서명, ~/workspace/your_files/poto-oganaijeo/photo-organizer.apk 교체. 웹 HTML도 ~/workspace/your_files/poto-oganaijeo/poto-oganaijeo.html 동기화.
- 검증: node --check 수준의 JS 문법 검사(인라인 스크립트 추출), APK badging/apksigner/zipalign 확인. GitHub 푸시는 하지 마라(승인 카드 필요, 부모 에이전트가 처리).

완료 후 각 항목 수정 내용과 검증 결과를 한국어로 요약 출력.

## 추가 지시 (2026-12-31 09:13 KST)
- 사용자 확정: 고쳐서 앱과 웹사이트 둘 다 배포 완료까지.
- 아이폰 Safari 사진 선택 시 EXIF GPS 유지 여부는 확인된 사실만 안내에 반영. 미확인 단정 금지. (iOS 사진 선택기는 위치 메타데이터를 제거하는 경우가 있다는 수준으로, 기기/버전에 따라 다를 수 있음을 명시. 확실한 방법은 파일 앱 원본/ZIP/PC 폴더로 안내하되 보장 표현 금지.)
- 지형 세분화 + 서울 내 이동도 동네 단위 크게 확대해 다이나믹하게: 거리 구간별 줌 레벨(해외/국내/도시/동네), 마포→여의도→강남 이동 시 동네 스케일 팬/줌/틸트, 경로 곡선·마커 애니메이션 강화. 짧은 거리일수록 더 확대.
