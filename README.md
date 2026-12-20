# DA 이모티콘 키보드 (Android v0.1 Beta)

카카오톡·문자 등 안드로이드 메신저에서 키보드 전환 한 번으로 전용 이모티콘을 바로 전송하는 경량 IME 앱입니다.

## 기본 탑재 테마 (v0.1 Beta)
- **애교&스킨쉽** 12종 (그림 전용, 모눈/배경 제거, 화이트 스티커 테두리 적용)
- **키스** 12종 (피부톤 조정본, 그림 전용)
- **최근** 탭 (전송한 이모티콘 최대 24개 자동 기록)

---

## 1. GitHub Actions로 APK 빌드하기
1. GitHub에 새 저장소(예: `da-emoticon`)를 만들고 이 ZIP의 압축을 풀어 모든 파일을 푸시합니다.
2. GitHub 저장소의 **Actions** 탭에서 `Build DA Emoticon APK` 워크플로우가 자동 실행됩니다.
3. 완료 후 하단 **Artifacts → `DA-emoticon-v0.1-beta-apk`**를 다운로드해 압축을 풀면 `DA-emoticon-v0.1-beta.apk` 파일이 나옵니다.
   - 태그(`v0.1.0`)를 푸시하면 **Releases** 탭에도 APK가 자동 등록됩니다.

## 2. 스마트폰 설치 및 카카오톡 사용법 (두 사람 공통)
1. `DA-emoticon-v0.1-beta.apk` 파일을 본인 폰과 상대방 폰에 설치합니다.
2. **DA** 앱을 실행하고 **1단계 → `안드로이드 키보드 목록에서 DA 켜기`**를 눌러 DA를 활성화합니다.
3. 앱 내 **2단계 테스트 입력창**에서 키보드를 DA로 전환해 이모티콘 전송을 먼저 확인합니다.
4. **카카오톡** 채팅방에서 키보드 하단/내비게이션 바의 **키보드 전환 아이콘(⌨️)**을 눌러 **DA**로 전환 → 이모티콘 탭 → 즉시 전송!
5. 글자를 다시 칠 때는 DA 키보드 좌측 상단의 **⌨️ 버튼**을 한 번 누르면 직전 키보드(삼성 키보드/Gboard)로 바로 돌아갑니다.

## 3. 추후 새 테마 업그레이드 (APK 재설치 불필요)
1. 새 3×4 이모티콘 시트를 준비해 아래 명령으로 자동 분할합니다:
   ```bash
   python scripts/slice_sheet.py --input chess.png --pack-id chess --title "체스 데이트" --out remote-packs
   ```
2. `remote-packs/` 폴더를 GitHub `main` 브랜치에 푸시합니다.
3. 두 사람 폰의 **DA 앱 → 3단계**에 아래 주소를 한 번만 입력해 두면, 이후에는 키보드 우측 상단의 **🔄 버튼** 한 번으로 새 탭과 이모티콘이 자동 추가됩니다:
   ```
   https://raw.githubusercontent.com/<GitHub아이디>/<저장소명>/main/remote-packs/manifest.json
   ```
