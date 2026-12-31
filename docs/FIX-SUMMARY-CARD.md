# 요약카드 저장 + 피날레 겹침 수정

사용자 스크린샷: 피날레(2026 나의 발자취, 8,343km, 33곳, 2개국, 418장)에서 '요약 카드를 내려받았어' 토스트는 뜨지만 다운로드 파일이 지원되지 않는 형식. 카카오톡 내부 브라우저로 추정 (blob URL 다운로드 시 파일명/확장자 소실). 피날레 UI 겹침: 상단 HUD와 타이틀, 하단 stage-bar 버튼과 피날레 버튼/통계 겹침.

## 수정 요구
1. 요약카드 반드시 PNG(.png, image/png)로 저장. 파일명 `나의-발자취-요약.png`.
   - 웹: canvas.toBlob('image/png'), Blob type 명시. 카카오톡 등 인앱 브라우저에서는 blob download가 확장자 없이 저장되므로, 미리보기 모달/새 탭으로 PNG 이미지를 보여주고 길게 눌러 저장 안내 + 가능하면 Web Share API(files) 사용. 일반 브라우저는 download 속성 유지.
   - 앱: 기존 AndroidBridge.saveImage → MediaStore Pictures, MIME image/png, 파일명 .png 보장 (네이티브에서도 확장자 강제).
2. 피날레 겹침 정리: 피날레 표시 중 HUD와 stage-bar 숨김(또는 z-index/배치), 버튼 가림 해소, 모바일 높이 대응(스크롤/축소).
3. 웹(index.html)과 앱 assets/index.html 동시 반영. 두 파일 동일하게 유지.
4. APK 재빌드: versionCode/versionName 올리고 android/tools/build-apk.sh 사용, 출력 ~/workspace/your_files/poto-oganaijeo/photo-organizer.apk 교체. 웹 HTML도 ~/workspace/your_files/poto-oganaijeo/poto-oganaijeo.html 에 복사.
5. 검증: JS 문법(node --check 추출 또는 동등), APK badging/apksigner/zipalign (빌드 스크립트 출력), PNG 저장 코드 경로 확인.
6. GitHub 푸시는 하지 마라 (부모 에이전트가 connector로 처리). 로컬 파일만 수정.

작업 디렉터리: ~/workspace/photo-organizer-repo (index.html, android/)
주의: index.html에는 거대한 base64 한 줄이 있으니 전체 파일을 읽지 말고 grep/sed/python으로 부분만 다뤄라.
