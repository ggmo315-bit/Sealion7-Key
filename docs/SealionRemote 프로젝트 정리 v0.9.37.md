# 씨라이언7 리모컨(SealionRemote) 프로젝트 상세 정리 (v0.9.37)

- 작성일: 2026-12-30
- 기준 버전: **v0.9.37** (versionCode 55)
- 패키지: `com.gmkim.sealionremote`
- 앱 이름: 씨라이언7 리모컨 (비공식 앱)
- 소스 로컬 경로: `~/repos/SealionRemote`
- GitHub 저장소: <https://github.com/ggmo315-bit/Sealion7-Key> (공개, `main` 브랜치)
- 배포 APK: 저장소 루트의 `Sealion7-Key.apk`
- 업데이트 확인 파일: `https://raw.githubusercontent.com/ggmo315-bit/Sealion7-Key/main/version.json`

---

## 1. 프로젝트 개요

BYD 씨라이언7(Sealion 7)의 비공식 안드로이드 리모컨 앱입니다. BYD 공식 앱의 기능을 참고해 만든 개인용 앱으로, BYD 계정(이메일·비밀번호·제어 PIN 6자리)으로 BYD 해외 클라우드 API에 직접 로그인해서 차량 상태를 조회하고 원격 제어 명령을 보냅니다.

- 순수 Java + `android.*` API만 사용 (Gradle/AndroidX 없음)
- `aapt2` / `d8` / `apksigner` 기반 `build.sh`로 빌드
- minSdk 26 (Android 8.0), targetSdk 28
- 기존 iPhone 앱(링크락)의 기능·설정 설명과 pyBYD(jkaberg/pyBYD) 프로토콜을 참고해 재구현
- 사용자가 실기기에서 로그인·상태 조회·제어·근접 자동화·업데이트까지 실제 사용 중

### 주요 기능 한눈에 보기

| 기능 | 설명 |
|---|---|
| 로그인/자동 로그인 | 이메일·비밀번호·제어 PIN. 비밀번호·PIN 암호화 저장, 자동 로그인, 자동 재시도 |
| 상태 카드 | 잠금, 배터리 %, 주행가능거리, 실내온도, 상세 상태(문·창문·공조·시트·충전 등) |
| 3×5 타일 그리드 | 15개 버튼. 길게 눌러 기능 변경·삭제·이동·매크로 구성·공조 설정 |
| 멀티기능(매크로) 버튼 | 출차 준비, 하차 마무리, 닫고 잠금, 모두 닫기 — 구성 편집 가능 |
| 근접 자동화 | BLE 신호 세기로 접근 시 잠금 해제(+공조), 이탈 시 잠금(+공조 끄기). 시험(알림만) 모드 |
| 백그라운드 서비스 | 상시 알림(상태·알림 건수), 주기적 상태 갱신, 배터리/문·창문 경고 |
| 알림 | 알림 통합 표시, 옛날 원격시동기 소리, 알림 지우기 |
| 화면 모드 3종 | **표준 / 심플 / 현기** — 헤더 모드 버튼으로 순환. 현기 모드는 다크 스타일 + 홈·제어·상태 탭 |
| 홈 화면 위젯 | 1×1 위젯 5종(출차 준비·잠금 해제·잠금·공조 켜기·공조 끄기). 아이콘 아래 작은 글씨 |
| 설정 카테고리 | 차량 제어 / 화면·사용 / 알림·소리 / 근접 자동화 / 계정·앱 5개 페이지 |
| 상태 새로고침 | 아래로 당겨 새로고침, 앱 복귀 시 자동 갱신, 백그라운드 최신 상태 공유 |
| 세션 자동 복구 | 화면·백그라운드 상태 확인 실패 시 새로 로그인해 1회 재시도 |
| 자동 업데이트 | GitHub version.json 확인 → 고유 blob APK 다운로드·검증 → 설치 화면 |

---

## 2. 지금까지의 버전 이력 요약

| 버전 | versionCode | 핵심 내용 |
|---|---|---|
| v0.1.0 | 1 | 최초 프로토타입. pyBYD 프로토콜 Java 포팅, 로그인·상태·제어 기본 |
| v0.2.0 | 2 | 설정 화면, 공조 온도·지속시간·순환/외기, 국가 6종(KR/EU/AU/SA/UZ/NO), 매크로(출차 준비/하차 마무리), 최근 동작 로그, 데모 모드, 위치 |
| v0.3.0 | 3 | 시트 열선/통풍(VENTILATIONHEATING), 핸들 열선, 충전 상세, 배터리 낮음 경고, 잠글 때 창문/트렁크 자동 닫기 |
| v0.4.0 | 4 | 근접 자동화(BLE RSSI), 포그라운드 서비스, 상시 알림, 상태 경고, 스누즈, BLE 기기 선택 |
| v0.5.0 | 5 | 백그라운드 실행 표시/탭 토글, 부팅·업데이트 후 서비스 재시작(BootReceiver), 배터리 최적화 예외 |
| v0.6.0 | 6 | 첫 화면 GUI 아이콘·타일화(Material Icons 18종), 상태 카드 4셀, 설정은 톱니 아이콘 |
| v0.7.0 | 7 | 근접 시험(알림만) 모드 — 실제 차량 명령 없이 감지만 알림 |
| v0.8.0 | 8 | 3인 교차 리뷰 10개 항목 전부 수정 (안전성 대폭 강화, 상세는 6장) |
| v0.8.1 | 9 | BLE 기기 선택 반응 개선(즉시 안내·5초·위치 권한만·신호순 정렬) |
| v0.8.2 | 10 | 근접 무반응 원인 수정(초기 UNKNOWN 상태), 근접 진단 표시 |
| v0.8.3 | 11 | 대시보드 타일 3×5 고정 크기, 기능 부제, 길게 눌러 기능 변경/삭제, 매크로 버튼 추가 |
| v0.8.4 | 12 | 자동 로그인 중 로그인 화면 깜빡임 제거(로딩 화면) |
| v0.8.5 | 13 | 창문 환기(OPENWINDOW) 미지원 차량 감지·안내, 매크로 구성 편집(체크박스) |
| v0.8.6 | 14 | 알림 통합(별도 알림 → 상시 알림에 "알림 N건"), 원격시동기 소리, 심플 모드 |
| v0.8.7/0.8.8 | 15/16 | 심플 모드: 버튼 상단·차량 상태 하단 작은 박스, 빈 줄 자동 접기, "+ 버튼 추가" |
| v0.8.9 | 17 | 자동 업데이트 기능(version.json 확인, APK 다운로드·설치), GitHub 게시 |
| v0.9.0 | 18 | 길게 눌러 "이동(자리 바꾸기)" 메뉴, 헤더 설정 옆 "심플" 토글 버튼 |
| v0.9.1 | 19 | 업데이트 후 로그인 유지 강화(Keystore 폴백, 자동 재시도, 로그인 값 미리 채움) |
| v0.9.2 | 20 | 버튼 눌림/활성 색상·짧은 소리, 공조 버튼 온도 표시, 공조 끄기 "STOP" 라벨 |
| v0.9.3 | 21 | 공조 버튼 온도를 버튼 안에 작게 배치, 공조 버튼 길게 눌러 공조 설정 창 |
| v0.9.4 | 22 | 상태 확인 실패 안내 개선, 매뉴얼·정리 문서용 화면 정리 |
| v0.9.5 | 23 | 기능별 알림음(잠금·해제·공조·시트·창문·트렁크·비상등·차 찾기) 추가 |
| v0.9.6 | 24 | 알림음 재생 경로 안정화 |
| v0.9.7 | 25 | MediaPlayer.create 대신 AudioAttributes 명시로 소리 재생 오류 수정 |
| v0.9.8 | 26 | 소리 테스트 버튼 추가 |
| v0.9.9 | 27 | 알림음 음량 10~100% 설정(기본 40%) |
| v0.9.10 | 28 | 제어 준비 1008(세션) 복구·재전송 방지 보강 |
| v0.9.11 | 29 | 앱 아이콘을 앞모습 씨라이언7 아이콘으로 변경 |
| v0.9.12 | 30 | 앱 아이콘을 뒷모습(리어) 씨라이언7 아이콘으로 변경 |
| v0.9.13 | 31 | 홈 화면 위젯 5종 추가(출차 준비·잠금 해제·잠금·공조 켜기·공조 끄기) — 처음엔 아이콘만 |
| v0.9.14 | 32 | 위젯 1칸·작은 글씨 라벨, 앱 아이콘 확대 및 홈 아이콘 아래 이름 제거 |
| v0.9.15 | 33 | 화면 회전 시 로그인 화면·종료 문제 수정(configChanges로 재생성 방지) |
| v0.9.16 | 34 | 설정 화면을 5개 카테고리 목록+하위 페이지 구조로 분류 |
| v0.9.17 | 35 | 근접 자동 출차 시 핸들 열선 켜기 옵션 추가 → 같은 날 v0.9.18에서 취소 |
| v0.9.18 | 36 | v0.9.17 핸들 열선 자동 변경 되돌림(0.9.16 기능으로 복귀) |
| v0.9.19 | 37 | 백그라운드 상태 확인 실패 시 세션 버리고 자동 재로그인 1회 재시도 |
| v0.9.20 | 38 | 화면 상태 확인도 실패 시 새로 로그인 후 재확인 (충전 전용 아님) |
| v0.9.21 | 39 | 아래로 당겨 새로고침, 앱 복귀 시 자동 갱신, 백그라운드 최신 상태 공유 |
| v0.9.22 | 40 | 3모드(표준·심플·현기) 및 현기 다크 스타일 추가 |
| v0.9.23 | 41 | 현기 모드에 홈·제어·상태 탭 추가 |
| v0.9.24 | 42 | 현기 모드 재구성 — 홈 빠른 제어, 제어 전체 기능 4열, 상태 항목 카드 |
| v0.9.25 | 43 | 현기 모드 전환 시 화면 요소 중복 부착으로 종료되던 오류 수정 |
| v0.9.26 | 44 | 현기 홈의 백그라운드·공조온도를 제어 탭으로 이동, 상태 소비량 한자/중복 단위 수정 |
| v0.9.27 | 45 | 현기 상태 탭에서 충전/주차브레이크/ABS 시스템 카드 제거 |
| v0.9.28 | 46 | 업데이트 실패 수정 — blob 고유 주소 다운로드·APK 검증·설치 URI grant 보강 |
| v0.9.29 | 47 | 상태 새로고침 감시 타이머(30초)와 "상태 업데이트 완료" 문구 |
| v0.9.30 | 48 | 앱 업데이트 후 알람으로 백그라운드 서비스 재시작 |
| v0.9.31 | 49 | 업데이트 후 상태 알림 재시작 강화(포그라운드 서비스 알람 + 안내 알림) |
| v0.9.32 | 50 | 코드 전체 검증으로 찾은 안전·안정성 버그 수정(6.1절), **서명 키 변경** |
| v0.9.33 | 51 | 근접 자동 잠금 안정화(절전 중 신호 소실 감지, wake lock, 잠금 재시도), 상시 알림에 명령 버튼 5개 |
| v0.9.34 | 52 | 알림 버튼 이름 두 줄 표시, 알림에 근접 자동화 실제 상태 표시, 시작 조건 보완(중간 신호 20초) |
| v0.9.35 | 53 | 접근 감지를 빠르게(상승 시 평활 계수 0.5), 감지 신호·소요 시간 기록 |
| v0.9.36 | 54 | 앱을 열 때 신호 없는 근접 스캔을 다시 시작 |
| v0.9.37 | 55 | 알림 버튼에 잠금·공조 상태를 색으로 표시 |

### 주요 사용자 요청과 반영 내용 (시간순)

- 앱 제작 요청 → pyBYD 기반 Java 앱 v0.1.0
- 공식 앱(링크락) 기능 설명·설정 스크린샷 전달 → 설정/매크로/시트/근접 자동화 추가
- 로그인 3002(비밀번호 불일치) → 공식 앱에서 비밀번호 확인 후 로그인 성공
- "클로드·코덱스·제미나이 교차 검증" → 3명 코드 리뷰 → v0.8.0
- "내 차 블루투스 선택 반응이 느려" → v0.8.1
- "근접 자동화가 안 됨" → 원인(초기 UNKNOWN 상태) 수정·진단 표시 → v0.8.2
- "버튼이 작고 기능을 모르겠다, 3×5로, 길게 눌러 삭제·변경" → v0.8.3
- "로그인 화면이 잠깐 나온다" → v0.8.4
- "창문 환기 버튼이 안 된다, 멀티기능 버튼을 선택형으로" → v0.8.5
- "알림이 따로 온다, 알림 숫자 표시, 원격시동기 소리, 심플 모드" → v0.8.6
- "더 심플하게, 버튼 위·상태 아래 작은 창" → v0.8.7/0.8.8
- "자동 업데이트(내 GitHub)" → v0.8.9 + GitHub 게시
- "버튼 이동 메뉴, 설정 옆 심플 버튼" → v0.9.0
- "업데이트 때마다 로그인 다시 하라는 문제" → v0.9.1
- "시동/STOP 버튼, 버튼 눌림 표시·소리, 공조 버튼 온도" → v0.9.2
- "공조 온도가 버튼 밖으로 넘침, 길게 눌러 공조 설정" → v0.9.3
- "기능별 소리, 음량, 소리 테스트, 1008 오류" → v0.9.5~0.9.10
- "앱 아이콘을 씨라이언7로 / 뒷모습으로" → v0.9.11~0.9.12
- "위젯 5종 추가, 글씨 작게, 한 칸 크기로" → v0.9.13~0.9.14
- "가로모드로 돌리면 로그인 화면 후 종료" → v0.9.15
- "설정 메뉴를 카테고리별로 분류" → v0.9.16
- "자동 출차 때 핸들 열선도 단수 설정" (차량은 on/off만 지원) → v0.9.17 시도 후 사용자 요청으로 v0.9.18 취소
- "충전 중 상태확인 실패, 앱 다시 열면 됨 / 상태바엔 뜨는데 앱엔 안 나옴, 당겨서 새로고침" → v0.9.19~0.9.21
- "다크모드 참고 GUI(기아 커넥티드), 표준·심플·현기 모드 버튼 / 현기 홈·제어·상태 탭" → v0.9.22~v0.9.24
- "현기모드 오류·종료, 빨간 부분(시스템 카드) 제거, 소비량 한자 수정" → v0.9.25~v0.9.27
- "업데이트가 잘 안 됨" → v0.9.28
- "내용 확인하고 오류가 없는지 검증하고 수정" → 코드 전체 검증 후 v0.9.32 (기존 서명 키 분실로 새 키로 서명)

---

## 3. 프로젝트 구조

```
SealionRemote/
├── AndroidManifest.xml        # 패키지, 권한, 서비스/리시버/프로바이더/액티비티
├── build.sh                   # aapt2 + d8 + apksigner 빌드 스크립트
├── assets/bangcle_tables.bin  # Bangcle 화이트박스 AES 테이블 (약 827KB)
├── keys/sealionremote.keystore# APK 서명 키 (저장소에는 올리지 않음)
├── res/
│   ├── drawable/ic_*.xml      # Material Icons 벡터 18종(+ ic_settings 등)
│   ├── raw/*.ogg              # 알림음·기능별 소리
│   ├── layout/widget_button.xml # 위젯 레이아웃(아이콘+작은 글씨)
│   ├── xml/widget_info.xml    # 위젯 크기(40dp=1칸)·초기 레이아웃
│   ├── mipmap-*/ic_launcher*.png # 앱 아이콘(씨라이언7 뒷모습)
│   └── values/strings.xml, widget_strings.xml
├── src/com/gmkim/sealionremote/
│   ├── MainActivity.java      # 로그인·대시보드·설정·타일·다이얼로그 UI (약 3,600줄)
│   ├── BydApi.java            # BYD 클라우드 API 클라이언트 (약 960줄)
│   ├── Prefs.java             # SharedPreferences 래퍼(설정·계정·타일·매크로 저장)
│   ├── SecureStore.java       # Android Keystore AES-GCM 암호화 + 실패 시 대체 저장
│   ├── ProximityService.java  # 포그라운드 서비스: 상태 갱신/경고/BLE 근접 자동화
│   ├── ProximityLogic.java    # 근접 상태 기계(순수 Java, 테스트 가능)
│   ├── CommandSequence.java   # 명령 체인 실행기(단계별 결과, 실패해도 계속)
│   ├── Notifier.java          # 알림 채널·빌더, 알림음 재생
│   ├── Updater.java           # GitHub version.json 확인·APK 다운로드·설치 인텐트
│   ├── ApkProvider.java       # 다운로드 APK를 설치 화면에 제공하는 ContentProvider
│   ├── BootReceiver.java      # 부팅/앱 업데이트 후 서비스 재시작
│   ├── RestartReceiver.java   # 업데이트 후 알람으로 서비스 재시작
│   ├── PinGuard.java          # 제어 PIN 검증 공통 처리(PIN 오류 시 화면·위젯·서비스 모두 10분 중지)
│   ├── BaseActionWidgetProvider.java # 위젯 공통(큰 아이콘+작은 라벨, 탭 시 백그라운드 실행)
│   ├── WidgetDepart/Unlock/Lock/AirOn/AirOff.java # 1×1 위젯 5종
│   ├── WidgetExecutor.java    # 위젯 명령 실행(로그인·명령 체인·알림)
│   ├── PullRefreshScrollView.java # 아래로 당겨 새로고침 제스처
│   ├── Crypto.java            # md5/sha1Mixed/checkcode/AES-128-CBC/PIN 해시
│   ├── Bangcle.java           # Bangcle white-box AES 봉투 코덱
│   ├── Json.java              # 순서 보존 JSON 파서/인코더
│   └── Country.java           # 국가별 서버/로케일 프리셋(KR/EU/AU/SA/UZ/NO)
├── test/
│   ├── gen_vectors.py         # pyBYD 대비 암호화 벡터 생성
│   ├── TestCrypto.java        # 암호화·서명 벡터 검증
│   ├── fake_server.py         # 로컬 가짜 BYD 서버(암호화 봉투 재현, FAIL_COMMANDS/POLL_EXPIRED_ONCE)
│   ├── TestApi.java           # 로그인→차량→상태→GPS→PIN→명령 전체 흐름
│   ├── TestSequence.java      # 명령 체인/재전송 금지/GPS 중첩/제어 상태 파싱 검증
│   └── TestProximity.java     # 근접 상태 기계 시나리오 검증
├── manual/                    # 사용 매뉴얼(HTML/PNG), v0.9.28 생성 스크립트, 리뷰 문서
├── preview/                   # 버전별 화면 미리보기 HTML·PNG
└── build/                     # 빌드 산출물 (저장소 제외)
```

---

## 4. 빌드·테스트 방법

### 4.1 APK 빌드

```bash
cd ~/repos/SealionRemote
./build.sh
# 산출물: build/SealionRemote.apk
```

- 필요한 것: Android build-tools(`aapt2`, `d8`, `zipalign`, `apksigner`), `android-30.jar`, JDK(Java 8 대상)
- 기본 경로: `/tmp/opencode/android/build-tools`, `/tmp/opencode/android/platforms/android-30.jar`
  (환경변수 `BT`, `ANDROID_JAR`로 변경 가능)
- 서명 키: `keys/sealionremote.keystore` (pass `remote`) — 없으면 자동 생성. **자동 생성된 새 키로 만든 APK는 기존 앱 위에 설치되지 않으므로** 배포용은 반드시 보관 중인 키를 넣고 빌드
- `libs/` 폴더는 선택 사항(v0.9.32에서 폴더가 없으면 빌드가 메시지 없이 중단되던 문제 수정)
- 앱 버전은 `AndroidManifest.xml`의 `android:versionCode` / `android:versionName`을 올려서 관리

### 4.2 JVM 테스트 (가짜 서버)

Android 클래스에 의존하지 않는 순수 Java 클래스(Bangcle/Crypto/Json/BydApi/ProximityLogic/CommandSequence)와 UI 없는 로직을 일반 JVM에서 테스트합니다.

```bash
mkdir -p /tmp/opencode/testclasses
javac -encoding UTF-8 --release 8 -nowarn -d /tmp/opencode/testclasses \
  src/com/gmkim/sealionremote/Bangcle.java \
  src/com/gmkim/sealionremote/Crypto.java \
  src/com/gmkim/sealionremote/Json.java \
  src/com/gmkim/sealionremote/Country.java \
  src/com/gmkim/sealionremote/BydApi.java \
  src/com/gmkim/sealionremote/ProximityLogic.java \
  src/com/gmkim/sealionremote/CommandSequence.java \
  test/TestApi.java test/TestCrypto.java test/TestProximity.java test/TestSequence.java

java -cp /tmp/opencode/testclasses com.gmkim.sealionremote.TestCrypto
java -cp /tmp/opencode/testclasses com.gmkim.sealionremote.TestProximity

FAIL_COMMANDS=CLOSEWINDOW POLL_EXPIRED_ONCE=1 python3 test/fake_server.py 18999 &
sleep 1
java -cp /tmp/opencode/testclasses com.gmkim.sealionremote.TestApi
java -cp /tmp/opencode/testclasses com.gmkim.sealionremote.TestSequence
```

테스트가 확인하는 것:

- `TestCrypto` — pyBYD와 같은 암호화·서명·checkcode 벡터
- `TestApi` — 로그인 → 차량 목록 → 실시간 상태 → GPS(중첩 `data` 파싱) → 제어 PIN 검증 → 제어 명령
- `TestSequence` — 앞 단계(CLOSEWINDOW) 실패해도 LOCKDOOR가 정확히 1회 전송됨, 결과 조회 중 세션 오류(1002)에도 OPENDOOR가 재전송되지 않음, `controlStatus` 파싱 일관성, 결과 조회 중 연결이 끊기면 "결과 미확인"이고 재전송 없음, 거절된 비밀번호(3002)는 수동 재시도 전까지 서버로 다시 보내지 않음
- `TestProximity` — 서비스 시작 직후(미확인 상태) 첫 강한 신호로 잠금 해제하지 않음, 첫 이탈은 잠금, 접근 시 해제, 30초 쿨다운, 신호 소실 시 잠금, 블루투스 꺼짐/리셋은 이탈 아님, 유예·스누즈, 신호 소실 뒤 약한 신호 한 번으로 해제하지 않음, 중간 신호 20초 뒤 접근 대기, 무작위 이동 300회에서 안전 규칙 유지

---

## 5. BYD API 프로토콜 요약 (구현 내용)

> pyBYD(jkaberg/pyBYD)의 동작을 Java로 포팅한 내용입니다.

### 5.1 서버·국가

- 국가별 `Country` 프리셋: KR, EU, AU, SA, UZ, NO
- 한국: `dilinkappoversea-kr.byd.auto` 계열 엔드포인트
- 로그인 요청에 `appName`을 보내지 않음(1033 오류 회피, pyBYD #125와 동일)

### 5.2 암호화·서명

- `Bangcle.java`: 요청/응답 본문을 Bangcle white-box AES 봉투로 감싸는 코덱. 테이블 `assets/bangcle_tables.bin`
- `Crypto.java`: MD5, sha1Mixed, checkcode, AES-128-CBC, 제어 PIN 해시(MD5 hex)
- `Json.java`: 키 삽입 순서를 유지하는 JSON 인코더/파서 (checkcode가 문자열 바이트 순서에 의존)
- 비밀번호·PIN 저장: `SecureStore` Android Keystore AES-GCM (v0.9.1부터 Keystore 실패 시 앱 전용 대체 저장·128비트 키 폴백)

### 5.3 인증 흐름

1. `pwdLogin` — 이메일·비밀번호로 로그인, 토큰·세션 획득
2. `getAllListByUserId` — 차량 목록(VIN, energyType, vehicleFunLearnInfo 등)
3. 실시간 상태: `/vehicleInfo/vehicle/vehicleRealTimeRequest` → `requestSerial` → `/vehicleInfo/vehicle/vehicleRealTimeResult` 폴링
4. GPS: `/control/getGpsInfo` → `/control/getGpsInfoResult` 폴링 (응답의 중첩 `data` 객체를 펼쳐 사용)
5. 제어 PIN 검증: `verifyControlPassword`
6. 제어: `/control/remoteControl` (commandType + controlParamsMap) → `requestSerial` → `/control/remoteControlResult` 폴링

### 5.4 세션·오류 처리

- 세션 만료 코드(1002 등) 나 `1030` 토큰 갱신 코드 시 재로그인 후 재시도
- `1008`: 세션 만료/혼잡 가능 → **읽기성 요청만** 60초에 1회 제한으로 재로그인 후 재시도. 제어 트리거(`/control/remoteControl`)는 1008에서 재전송하지 않음
- 결과 폴링 중 세션 오류가 나면 명령을 다시 보내지 않고 `unknown`("결과 미확인")으로 반환
- 결과 폴링 중 연결 오류(IOException)는 실패가 아님: 계속 조회하다 3회 연속이면 `unknown`으로 반환(v0.9.32, 이전에는 "실패"로 표시)
- 로그인 3002로 거절된 이메일·비밀번호는 기억해 두고 `BydApi.clearRejectedLogin()`(로그인 버튼) 전까지 서버로 보내지 않음(v0.9.32)
- `userType`(소유자/게스트) 거절 시 반대 역할로 1회 재시도. 두 번째도 거절이면 첫 오류를 유지하고 캐시하지 않음(성공 시에만 역할 캐시)
- 제어 결과 판정은 `controlStatus()` 하나로 통일: `controlState`(0 대기, 1 성공, 그 외 실패·`res` 1 대기, 2/4 성공, 그 외 실패, `result`만 있으면 "미확인")

### 5.5 원격 제어 명령(구현된 것)

| 용도 | commandType |
|---|---|
| 문 잠금 | `LOCKDOOR` |
| 문 잠금 해제 | `OPENDOOR` |
| 공조(시동 준비) 켜기 | `OPENAIR` |
| 공조 끄기(STOP) | `CLOSEAIR` |
| 비상등 | `FLASHLIGHTNOWHISTLE` |
| 차 찾기 | `FINDCAR` |
| 창문 닫기 | `CLOSEWINDOW` |
| 창문 환기(지원 차량만) | `OPENWINDOW` |
| 트렁크 열기/닫기 | `OPENTRUNK` / `CLOSETRUNK` |
| 시트 열선/통풍·핸들 열선 | `VENTILATIONHEATING` (좌석별 파라미터) |

- 공조 파라미터: `mainSettingTemp`/`copilotSettingTemp`(온도-14 스케일), `cycleMode`(1 외기, 2 실내 순환), `timeSpan`(1~5 = 10~30분), `remoteMode=4`, `airAccuracy=1`, `airConditioningMode=1`
- 시트 파라미터: `chairType` 1(운전석)/2(조수석)/5(핸들), 열선 값 1(강)/2(약)/3(끔), 통풍 값 1(강)/2(약)/3(끔), 모든 좌석 값을 함께 전송
- **핸들 열선**: pyBYD와 동일하게 `VENTILATIONHEATING` + `chairType="5"` + `steeringWheelHeatState`(1 켜짐 / 3 꺼짐)으로 통일
- **알려진 제약**: BYD API에는 엔진 시동/정지(장치 전원)를 별도로 보내는 명령이 없음. 공식 앱의 START/STOP은 공조 가동/정지(`OPENAIR`/`CLOSEAIR`)에 해당.

### 5.6 자주 본 오류 코드

| 코드 | 의미/표시 |
|---|---|
| 3002 | 이메일 또는 비밀번호 불일치 (5회 실패 시 계정 잠금 위험 → 공식 앱에서 확인) |
| 1033 | BYD 서버 일시 거절 |
| 1001 | 지원하지 않거나 권한 없음 |
| 1008 | 서버 혼잡/세션 만료 |
| 6002 | 차량이 깨어나지 않음 |
| 6024 | 이전 명령 처리 중 |
| 5005 / 5006 / 5011 | 제어 PIN 불일치 |

---

## 6. 코드 리뷰(v0.7.0)와 수정 사항

Claude·Gemini·GPT 3명이 v0.7.0을 독립 리뷰하고 서로 교차 확인했습니다. 결론은 "실차 근접 자동화 사용 전 수정 필요"였고, v0.8.0에서 10개 항목을 전부 반영했습니다. 리뷰 문서는 `manual/REVIEW_BRIEF.md`, `manual/review_결과_종합.md`에 있습니다.

1. **세션 격리**: 로그아웃·데모·계정 변경 시 `ProximityService.invalidateSession()`으로 세션·대기 명령 무효화, 서비스 정지. `authEpoch`로 늦게 끝난 로그인 결과가 데모/다른 로그인을 덮지 못하게 함
2. **근접 자동화 안전성**(`ProximityLogic`):
   - 선택한 기기 주소로 BLE `ScanFilter` 적용(화면 꺼짐 시 필터 없는 스캔이 중단되는 문제 해결)
   - 신호 소실 워치독(기본 25초, 설정 가능) — 블루투스 꺼짐/스캔 실패는 이탈로 보지 않음
   - 시작 상태는 `UNKNOWN` — 멀리 있다는 확인(FAR) 후의 접근만 잠금 해제. 서비스 재시작 직후 첫 신호로 해제하지 않음
   - 첫 이탈(UNKNOWN → 약한 신호)은 잠금 실행(안전), 잠금 후 30초간 해제 금지(쿨다운)
   - 접근/이탈 확인 시간, 유예 시간, 자동 잠금 쉬기(스누즈) 지원
3. **명령 체인**(`CommandSequence`): 창문·트렁크 닫기가 실패해도 `LOCKDOOR`를 반드시 시도, 단계별 결과 표시("창문 닫기 실패(...) · 잠금 완료")
4. **부분/실패 응답 표시**: 4개 잠금 값이 모두 잠김(2)일 때만 "잠김", 창문 5개·문 6개가 명시적으로 닫힘일 때만 "모두 닫힘", 아니면 "미확인/일부 미확인". 상태 조회 실패 시 "미확인" 표시
5. **대기 명령 재확인**: 전송 직전 설정(켜짐/시험 모드)과 이벤트 경과 시간(15초) 재확인 (v0.9.32: 잠금은 120초까지 대기, 6.1절)
6. **강도 설정 간격**: 열림 강도가 잠김 강도보다 6 dB 이상 높도록 설정 제한, 위반 시 자동화 중지 안내
7. **BLE 복구**: 기기 선택 후 스캔 재시작, `onScanFailed` 재시도, 블루투스 상태 변경 리시버
8. **BydApi 정리**: userType 거절 코드 반전·성공 시만 캐시, GPS `data` 중첩 병합, 1008 제한 재로그인, 폴링 세션 오류 시 명령 재전송 금지, `controlStatus` 통일, 핸들 열선 통일, energyType 기본 "0"
9. **생명주기**: `onDestroy` 정리, 다이얼로그 표시 전 `isFinishing/isDestroyed` 확인, `startForeground()`를 먼저 호출
10. **저장/알림**: 자격 암호화 실패 시 빈 값 저장 금지, 알림 ID 충돌 제거, 소리/무음 채널 분리, 잘못된 PIN 반복 제출 방지, 다차량 VIN 선택

### 6.1 v0.9.32 코드 전체 검증과 수정 사항

v0.9.31 소스 전체를 읽고 빌드·JVM 테스트로 확인한 뒤 수정했습니다(PR #1). 실기기·실차 검증은 하지 않았습니다.

1. **위젯 리시버 비공개**: 위젯 5종이 `exported="true"`라 다른 앱이 잠금 해제 위젯을 호출할 수 있었음 → `exported="false"`
2. **근접 평균 초기화**(`ProximityLogic.onWatchdog`): 신호 소실 시 EMA 평균을 버림. 이전에는 예전 강한 평균이 남아 약한 신호 한 번에 해제될 수 있었음
3. **자동 잠금 대기**(`ProximityService`): 대기 한도를 해제 15초 / 잠금 120초로 분리. 잠금을 보내지 못하면 알림. 대기 중 스누즈가 켜졌으면 잠그지 않음
4. **빈 매크로**(`Prefs.macroActions`): 기능을 모두 해제한 매크로가 기본 구성(잠금 해제 포함)을 실행하던 문제 수정. 위젯의 기본 구성 대체도 제거
5. **거절된 비밀번호 재전송 방지**(`BydApi.login`): 3002 뒤 백그라운드 새로고침이 같은 비밀번호를 반복 전송하지 않음
6. **PIN 보호 통합**(`PinGuard`): PIN 오류 기록·10분 중지를 화면뿐 아니라 위젯·백그라운드 서비스에도 적용
7. **결과 미확인 구분**(`BydApi.command`): 결과 조회 중 연결 오류를 "실패"가 아닌 "결과 미확인"으로 처리
8. **메인 스레드 네트워크**: `onResume`의 상태 새로고침을 실행기 스레드로 이동
9. **상태 시각**: 공유 스냅샷은 5분 이내 것만 사용(`ProximityService.recentStatus()`), 화면의 기준 시각은 실제로 읽은 시각. 로그아웃·데모 전환 시 스냅샷 삭제
10. **결과 문구 유지**: 명령 뒤 자동 새로고침이 결과 줄을 "상태 업데이트 완료"로 덮어쓰지 않음
11. **자동 로그인 재시도**: 화면이 닫힌 뒤에는 재시도하지 않음(종료된 실행기에 작업을 넣던 문제)
12. **기타**: 현기 모드 타일 색이 상태 갱신 때 표준 색으로 바뀌던 문제, `Updater`의 `version_code` 대체 키, 버튼 변경 안내의 내부 ID 표시, `build.sh`의 `libs/` 처리

교차 확인에서 정정된 것: 스캔 콜백 스레드 경합설은 반박(콜백은 메인 스레드), 서버시각 보정설 반박, `startForeground` 미호출 크래시는 사실이지만 드문 경로, `isControlReady`의 `result` 불일치는 위험도 낮음 등.

### 6.2 v0.9.33~0.9.36 근접 자동화 보완

근접 자동화 코드를 다시 검토하고 사용자의 실사용 보고에 따라 수정했습니다(PR #5~#8). 빌드와 JVM 테스트로 확인했고, 실기기·실차 검증은 하지 않았습니다.

1. **절전 중 신호 소실 검사**(v0.9.33): 5초 `Handler` 타이머는 deep sleep 중 멈추므로, 차 옆 상태에서는 깨우기 알람으로 검사를 실행
2. **wake lock**(v0.9.33): 근접 명령을 보내고 결과를 읽는 동안 CPU 유지
3. **잠금 재시도**(v0.9.33): 연결 실패 시 최대 2회 재시도
4. **스레드 경합**(v0.9.33): `ProximityLogic` 메서드 동기화(메인 스레드의 초기화와 스캔 스레드)
5. **알림 버튼**(v0.9.33·0.9.34): 상시 알림에 명령 버튼 5개
6. **상태 표시**(v0.9.34): 알림이 설정값이 아니라 상태 기계의 실제 상태를 표시
7. **시작 조건**(v0.9.34): 차 전파 범위를 벗어나지 않는 곳에서는 미확인 상태가 풀리지 않던 문제 → 열림 강도 아래 20초 유지로도 접근 대기
8. **접근 감지 속도**(v0.9.35): 신호 상승 시 평활 계수 0.5
9. **신호 없는 스캔 재시작**(v0.9.36): 서비스가 스캔 중이라고 기록하면 앱을 열어도 다시 시작하지 않던 문제

확인하지 못한 것: 백그라운드에서 시작한 스캔이 신호를 받지 못하는 정확한 원인, 화면 꺼짐 상태의 수신 간격, 서버 경유 명령의 소요 시간.

---

## 7. 현재 기능 상세

### 7.1 로그인·계정
- 이메일·비밀번호·제어 PIN(6자리) 로그인. 자동 로그인 시 로딩 화면만 보이고, 실패하면 저장된 값으로 로그인 필드를 미리 채움
- 자동 로그인 실패 시 2.5초 간격으로 1회 자동 재시도
- PIN 오류 시 저장 계정은 유지하고 10분간 자동 로그인만 중지(수동 로그인은 가능). v0.9.32부터 위젯·백그라운드 서비스도 같은 10분 동안 PIN을 보내지 않음(`PinGuard`)
- 3002로 거절된 비밀번호는 로그인 버튼을 누르기 전까지 자동으로 재전송하지 않음(v0.9.32)
- 다차량 계정이면 차량 선택 다이얼로그
- 자격 증명: `SecureStore`(Android Keystore AES-GCM)로 암호화 저장. Keystore 실패 시 앱 전용 대체 저장(b64)으로 폴백
- 계정 국가 설정(KR/EU/AU/SA/UZ/NO), 로그아웃 시 저장 정보·자동 기능 정리

### 7.2 대시보드 (표준 모드)
- 상단: 제목, 모드 버튼(표준→심플→현기 순환), 설정(톱니) 버튼
- 백그라운드 상태 표시줄(탭하면 켜기/끄기)
- 상태 카드: 잠금·배터리·주행가능거리·실내온도 (값 크게), 상세 텍스트, 알림 건수
- "모든 자동 기능 정지", 공조 온도 ±행, 3×5 타일 그리드, 최근 동작 결과
- 타일(기본 15개): 출차 준비, 하차 마무리, 닫고 잠금 / 잠금, 잠금 해제, 비상등 / 공조 켜기(온도 표시), 공조 끄기(STOP), 차 찾기 / 창문 닫기, 트렁크 열기, 트렁크 닫기 / 운전석 시트, 조수석 시트, 핸들 열선
- 타일을 **길게 누르면** 메뉴: (공조 타일) 공조 설정 / (매크로) 구성 편집 / 기능 변경 / 이동(자리 바꾸기, 15자리 중 선택·점유 시 교환) / 삭제
- 빈 자리에는 "+ 버튼 추가"가 나오고, 한 줄을 모두 비우면 그 줄이 사라져 아래 상태 창이 올라옴
- 타일을 누르면 누르는 동안 흐려지고, 잠금/해제/공조/시트/핸들 열선은 활성 상태일 때 밝은 색+흰 테두리로 표시(누를 때 기능별 소리, 결과는 완료음·실패음)
- 공조 설정 다이얼로그(타일 길게 누르기): 공조 온도(−/+ 15~31°C), 지속 시간(10/15/20/25/30분), 공기(실내 순환/외기)

### 7.3 멀티기능(매크로) 타일
- 기본 구성
  - 출차 준비: 잠금 해제 → 공조 켜기
  - 하차 마무리: 창문 닫기 → 공조 끄기 → 잠금
  - 닫고 잠금: 창문 닫기 → 트렁크 닫기 → 잠금
  - 모두 닫기: 창문 닫기 → 트렁크 닫기
- 길게 눌러 "구성 편집"에서 체크박스로 선택: 잠금 해제, 공조 켜기(시동 준비), 운전석/조수석 시트 열선(강/약), 핸들 열선 켜기, 창문 환기, 트렁크 열기, 비상등, 차 찾기, 창문 닫기, 트렁크 닫기, 공조 끄기, 문 잠금
- 선택한 순서와 무관하게 안전한 순서(해제 → 공조 → 시트/핸들 → 창문/트렁크 → 공조 끄기 → 잠금)로 실행
- 체크를 모두 해제하고 저장하면 아무것도 실행하지 않음(v0.9.32). 기본 구성은 "버튼 배치 초기화"로 복원

### 7.4 공조·시트
- 공조: 온도 15~31°C, 지속 시간 10~30분, 순환/외기
- 운전석/조수석 시트: 열선 강·약, 끄기, 통풍 약·강 (`VENTILATIONHEATING`)
- 핸들 열선: 켜기/끄기 (`VENTILATIONHEATING`, chairType 5)
- "잠글 때 창문 닫기", "잠그기 전 트렁크 닫기" 옵션

### 7.5 근접 자동화(BLE)
- 사용자가 고른 차량 BLE 기기의 신호 세기(RSSI)로 접근/이탈 판단. 평활화(EMA 0.35, 신호가 강해질 때는 0.5 — v0.9.35)
- 기본값: 열림 강도 −75 dBm, 잠김 강도 −88 dBm(간격 6 dB 이상 필수), 이탈 확인 1초, 접근 후 잠금 유예 10초, 신호 끊김 판정 25초
- 접근 시: 문 잠금 해제(+원하면 공조 켜기), 이탈 시: 문 잠금(+원하면 공조 끄기)
- "근접 시험(알림만)" 모드: 실제 명령 없이 감지 내용만 알림/기록
- "잠깐 자동 잠금 쉬기": 10/30/60분 스누즈
- 자동 잠금은 앞선 요청이 길어져도 120초까지 기다렸다 전송하고, 넘기면 "근접 자동 잠금을 보내지 못했어요" 알림(v0.9.32). 자동 해제는 15초가 지나면 보내지 않음
- 신호 소실로 판정하면 신호 평균을 초기화해, 돌아온 약한 신호 한 번으로 해제하지 않음(v0.9.32)
- 설정 화면에 근접 진단 표시: 현재 상태, 마지막 신호 세기/시각, 기준값, 스캔 상태, 위치 서비스·배터리 최적화 안내
- 최근 동작 로그에 스캔 시작·첫 신호·자동 잠금/해제 결과 기록. v0.9.35부터 감지 순간의 신호 세기("근접: 접근 감지 -72 dBm")와 해제 소요 시간("감지 후 N초, 전송 대기 N초")도 기록
- 시작 직후(미확인 상태)에는 해제하지 않음. 약한 신호 확인(잠금 1회 전송), 25초 무신호, 또는 열림 강도 아래 신호 20초 유지(`UNKNOWN_ARM_MS`, v0.9.34, 잠금 미전송) 중 하나로 접근 대기 상태가 됨
- 차 옆 상태에서는 `AlarmManager` 깨우기 알람(`ACTION_WATCHDOG`)으로 절전 중에도 신호 소실 검사 실행, 명령 전송 중에는 partial wake lock 유지(v0.9.33)
- 연결 실패(`IOException`)로 보내지 못한 자동 잠금은 8초 간격으로 최대 2회 재시도. 설정 변경·새 이벤트·스누즈·120초 초과 시 중단(v0.9.33)
- 15초 초과로 버린 자동 해제도 알림으로 알림(v0.9.33)
- 앱에서 서비스를 시작할 때(`EXTRA_FROM_APP`) 30초 넘게 신호가 없는 스캔은 다시 시작. 접근 대기 상태는 유지(`keepFarAfterRestart`), 차 옆 상태는 건드리지 않음(v0.9.36)
- 스캔 시작 전 위치 권한 확인, 없으면 스캔하지 않고 상태에 표시(v0.9.34)

### 7.6 백그라운드 서비스·알림
- 포그라운드 서비스: 자동 상태 확인 주기(0/30/60/300초), 상시 알림에 상태 요약(잠김, 배터리, 주행거리, 시각)
- 상시 알림 둘째 줄에 근접 자동화의 실제 상태(`proxState`)와 최근 30초 내 신호 세기 표시(v0.9.34): 기기 선택 필요 / 위치 권한 필요 / 블루투스 꺼짐 / 스캔 중(차 신호 없음) / 준비 중 / 떨어져 있음 / 차 옆
- 상시 알림을 펼치면 명령 버튼 5개(출차·잠금 해제·잠금·공조 켜기·공조 끄기) 표시(v0.9.33, `res/layout/notif_status.xml`, `Notifier.statusButtons`). 위젯 리시버와 같은 경로(`WidgetExecutor`)로 실행. 폰이 잠긴 상태에서는 출차·잠금 해제 거부(`KeyguardManager.isKeyguardLocked`). 버튼 글자는 두 줄, dp 단위(v0.9.34)
- 알림 버튼 상태 색(v0.9.37, `Notifier.mark`): `ProximityService.recentStatus()`(5분 이내)로 잠금(4문 모두 2)/잠금 해제(하나라도 1), 공조 켜기(`airRunState` 1)/끄기(2)에 해당하는 버튼을 `notif_btn_on` 배경으로 강조. 명령 결과 알림(`announceCommand`)과 근접 자동 잠금·해제 성공 뒤 4초 후 상태 재조회
- 경고: 배터리 낮음(기본 20%, 0이면 끔), 문·창문 열림(중복 알림 방지)
- 알림은 별도 카드로 띄우지 않고 상시 상태 알림에 "알림 N건"과 마지막 내용을 합쳐 표시, "알림 지우기" 액션 버튼 제공(앱 상태 줄에도 alarmCount 표시)
- 알림음: 옛날 원격시동기 느낌의 합성음(`res/raw/remote_start.ogg`), 알림음 설정이 켜져 있고 무음 모드가 아닐 때만 재생
- 부팅/앱 업데이트 후 `BootReceiver`가 조건에 맞으면 서비스 재시작. 업데이트 직후에는 알람으로 한 번 더 시작을 시도하고 안내 알림 표시(v0.9.30·0.9.31)

### 7.7 화면 모드 3종 — 표준 / 심플 / 현기
- `Prefs.ui_mode` (0=표준, 1=심플, 2=현기), 헤더 모드 버튼으로 순환. 기존 `simple_mode`는 심플 여부로 호환
- **표준**: 기존 남색 다크 대시보드 — 상태 카드, 백그라운드 표시줄, 자동 정지, 공조 온도 줄, 3×5 타일, 결과
- **심플**: 검은 배경, 큰 아이콘·글씨, 부제 숨김, 버튼 먼저·상태 카드는 아래 작은 상자
- **현기**: 기아 커넥티드 참고 다크 테마 — 배경 #090A0C, 카드 #17191E, 타일 #1B1D23, 포인트 #6EA8FF, 둥근 카드/타일, 헤더 "내 씨라이언 7"
  - 상단 탭 **홈 / 제어 / 상태**
  - **홈**: 상태 카드(4셀: 잠금·배터리·주행가능·실내온도), "빠른 제어" 타일(사용자 배치 3×5, 길게 눌러 편집), 결과
  - **제어**: 백그라운드 표시줄, 공조 온도 줄, 전체 기능 4열 그리드(`hyundaiAllGrid`, tileDefs 전 기능), 모든 자동 기능 정지, 결과
  - **상태**: `buildHyundaiStatusPanel` — 타이어 4곳 공기압(psi 변환), 후드/도어/윈도우/트렁크 상태, 총 주행거리, 최근 50km·누적 평균 전력 소비량(kWh/100km로 정규화), 차량 전체·도난 방지·주행·시동 상태 카드. 주지 않는 값은 미확인/—
  - 모드 전환 시 `statusBox.removeAllViews()`로 카드 뷰를 먼저 떼어내 중복 부모 오류 방지(v0.9.25)
- **상태 새로고침**: `PullRefreshScrollView`로 맨 위에서 아래로 90dp 이상 당기면 `refreshStatus()`, `onResume` 시 자동 `refreshStatusNow()`(v0.9.32부터 실행기 스레드에서 실행), 화면 조회가 비정상/오프라인이면 5분 이내의 공유 스냅샷(`ProximityService.recentStatus()`) 사용. 30초 안에 응답이 없으면 "응답이 늦어요" 표시(v0.9.29)

### 7.8 자동 업데이트
- 설정 → "업데이트 (GitHub)" 버튼: `version.json`을 읽어 현재 versionCode와 비교
- 상위 버전이면 "새 버전 vX — 다운로드·설치" 안내 → APK 다운로드 → `ApkProvider` content URI로 설치 화면 열기
- v0.9.28: version.json의 `apkSha`(git blob sha)로 GitHub git blobs API에서 받아 raw.githubusercontent 캐시(5분)에 옛 APK가 남는 문제 해결. 실패 시 raw/github raw URL 재시도. 받은 APK는 `PackageManager.getPackageArchiveInfo`로 패키지명·versionCode 검증. 설치 인텐트에 `ClipData` URI grant 추가
- version.json 예시: `versionCode`, `versionName`, `apk`, `apkSha`, `minSdk`, `notes`
- "알 수 없는 앱 설치" 권한이 없으면 설정 화면으로 안내
- **v0.9.32에서 서명 키가 바뀜**: v0.9.31 이하에서는 앱 안 업데이트로 받은 APK가 설치 단계에서 실패하므로, 기존 앱 삭제 후 새로 설치해야 함
- 저장소가 공개여야 동작(raw.githubusercontent.com 접근). 현재 공개로 설정됨
- 새 버전 배포 순서:
  1. `AndroidManifest.xml`의 `versionCode`/`versionName` 올리고 `./build.sh`
  2. 저장소 루트에 `Sealion7-Key.apk`로 복사
  3. `version.json`의 `versionCode`/`versionName`/`notes`/`apkSha`(`git hash-object Sealion7-Key.apk`) 갱신
  4. 소스와 함께 커밋·푸시(`main`)
- GitHub 저장소: <https://github.com/ggmo315-bit/Sealion7-Key>

### 7.9 데모 모드
- 차 없이 둘러보기: 실제 계정·서비스·명령 없이 화면 동작만 시뮬레이션(백그라운드 자동 기능은 꺼짐)

### 7.10 홈 화면 위젯 5종
- `WidgetDepart`, `WidgetUnlock`, `WidgetLock`, `WidgetAirOn`, `WidgetAirOff`가 `BaseActionWidgetProvider` 상속
- 레이아웃: 1칸(min 40dp), 아이콘+작은 글씨(9sp). 탭 시 `WidgetExecutor.run()`이 백그라운드에서 새 BydApi 로그인·명령 체인 실행, 결과는 `ProximityService.announceCommand`(알림/소리)와 토스트
- 출차 준비 위젯은 Prefs.macroActions("depart") 구성(기본 잠금 해제+공조 켜기)을 그대로 실행하고, 구성을 비워 두었으면 실행하지 않음. 잠금 위젯은 설정의 잠글 때 창문/트렁크 옵션 반영
- 위젯 리시버는 `exported="false"`(v0.9.32): 홈 화면의 탭과 시스템 갱신만 받고 다른 앱의 호출은 받지 않음
- 위젯 탭은 앱 UI와 별개 프로세스 컴포넌트로 동작하며 로그인 정보·제어 PIN이 저장되어 있어야 함

### 7.11 세션 자동 복구·상태 동기화
- 백그라운드: `ProximityService.doStatusRefresh()` 실패 시 api/session 비우고 1회 재로그인 후 재시도, 2차 실패는 최근 동작에 이유 기록 + "상태 확인 실패" 표시(v0.9.19)
- 화면: `MainActivity.refreshStatusNowRetry()` 실패 시 새 BydApi 로그인·차량 재선택 후 1회 재확인(v0.9.20). 성공 스냅샷은 `ProximityService.lastStatus`에도 저장되어 화면 조회가 offline이면 화면이 공유 스냅샷 사용(v0.9.21). v0.9.32부터 5분 넘은 스냅샷은 쓰지 않고, 표시 시각은 스냅샷을 읽은 시각

---

## 8. 설정 항목과 저장 키

`Prefs.java`의 SharedPreferences 파일 `sealionremote`에 저장합니다. 민감 값(비밀번호·PIN)은 `SecureStore` 암호화 문자열로 저장합니다.

### 8.1 주요 설정
| 항목 | 키(기본값) |
|---|---|
| 이메일/비밀번호/PIN | `email`, `pw`, `pin` (암호화) |
| 자동 상태 확인 | `auto_refresh` (0=끔. 백그라운드 서비스는 끔일 때 60초) |
| 공조 온도 | `climate_temp` (22) |
| 공조 지속시간 | `climate_dur` 코드 1~5 (20분) |
| 공조 공기 | `climate_cycle` (2=실내 순환) |
| 명령 전 확인 | `confirm_actions` (false) |
| 계정 국가 | `country` (KR) |
| 잠글 때 창문 닫기 / 잠그기 전 트렁크 닫기 | `lock_close_win`, `lock_close_trunk` |
| 배터리 낮음 임계 | `low_batt_threshold` (20%) |
| 근접 자동화 | `prox_enabled`, `prox_name`, `prox_addr`, `prox_open_rssi`(-75), `prox_lock_rssi`(-88), `prox_grace_sec`(10), `prox_confirm_ms`(1000), `prox_lost_sec`(25), `prox_snooze_until`, `prox_air_on`, `prox_air_off`, `prox_dry_run` |
| 알림 | `notif_bg`, `notif_alerts`, `notif_cmd`, `notif_sound`, `alert_batt_on`, `alert_door_on` |
| 화면 모드 | `ui_mode` (0 표준/1 심플/2 현기), `simple_mode`(호환) |
| 간편/배치 | `tile_layout`(15칸 `\|` 구분), `macro_depart`/`macro_finish`/`macro_closelock`/`macro_closeall`, `selected_vin` |
| PIN 보호 | `pin_fail_count`, `pin_fail_first`, `pin_block_until` |
| 기록 | `action_log`(최근 동작), `last_lock`, `last_unlock` |

### 8.2 권한(Manifest)
- INTERNET, ACCESS_NETWORK_STATE
- BLUETOOTH, BLUETOOTH_ADMIN, ACCESS_FINE_LOCATION (BLE 스캔)
- FOREGROUND_SERVICE, POST_NOTIFICATIONS, WAKE_LOCK(v0.9.33, 근접 명령 전송 중 절전 방지)
- RECEIVE_BOOT_COMPLETED, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
- REQUEST_INSTALL_PACKAGES (자동 업데이트 설치)

---

## 9. 알려진 제약·주의사항

1. **비공식 앱**: BYD 공식 앱이 아니며, BYD 서버/정책이 바뀌면 동작이 달라질 수 있음. 계정·차량 제어는 본인 책임.
2. **실차 근접 자동화**: v0.8.0 이후 안전장치를 넣었지만, 실제 사용 전 "근접 시험(알림만)"으로 신호 세기·동작을 확인하기를 권장. 서비스 시작 직후에는 차가 멀리 있다는 확인이 필요함(첫 신호로 바로 해제하지 않음).
3. **창문 환기(`OPENWINDOW`)**: 차량이 원격 환기를 지원하지 않으면(`vehicleFunLearnInfo.openWindowLearnInfo`가 1이 아님) 실패함. 지원하지 않는 차량에서는 즉시 안내하고, 기본 배치에서 창문 닫기로 대체됨.
4. **시동/STOP**: 엔진 시동/정지 명령은 API에 없음. 공식 앱의 START/STOP은 공조 켜기/끄기(`OPENAIR`/`CLOSEAIR`)에 해당하며, 우리 앱에서는 공조 켜기/공조 끄기 타일이 그 역할을 함.
5. **로그인 3002**: 이메일·비밀번호 불일치. 5회 실패 시 계정이 잠길 수 있어 공식 앱에서 비밀번호를 먼저 확인해야 함. 앱은 로그인 성공 시에만 계정을 저장하고, PIN 오류 시 자동 로그인을 잠시 멈춤.
6. **알림 권한/배터리 최적화**: 화면 꺼짐에서 근접 자동화·상시 알림이 안정적으로 동작하려면 알림 권한, 위치 권한, 위치 서비스 켜짐, 배터리 최적화 예외가 필요할 수 있음(설정에 진단 표시 있음).
7. **공개 저장소 필요**: 자동 업데이트는 공개 GitHub raw 주소를 사용. 저장소가 비공개가 되면 업데이트 확인이 404로 실패함.
8. **저장소에 키 파일 없음**: APK 서명 키(`keys/`)는 GitHub에 올리지 않음. 새 버전은 같은 키로 서명해야 기존 앱 위에 업데이트 설치가 됨. v0.9.31까지 쓰던 키는 분실되어 **v0.9.32부터 새 키**(인증서 SHA-256 `57b805be…dfa55d51`)로 서명함. 이 키 파일은 따로 보관해야 하며, 다시 잃으면 또 삭제 후 재설치가 필요함.
9. **targetSdk 28 / Android 최신 버전**: 최신 Android에서 백그라운드 실행·설치 권한 정책이 다를 수 있음.

---

## 10. 트러블슈팅 정리

| 증상 | 원인/해결 |
|---|---|
| 로그인 3002 | 비밀번호 불일치. 공식 BYD 앱에서 비밀번호 확인/재설정 후 재시도(5회 제한 주의) |
| 로그인 화면이 업데이트 후에 뜸 | v0.9.1에서 Keystore 실패 시 대체 저장, 자동 로그인 재시도, 필드 미리 채움으로 보강. PIN 오류 시 계정 유지 |
| 내 차 블루투스 선택이 느림 | v0.8.1에서 즉시 검색 안내·5초 제한·위치 권한만 요청·신호순 정렬 |
| 근접 자동화 무반응 | v0.8.2에서 초기 상태 로직 수정. 설정의 근접 진단(스캔 상태/마지막 신호/기준값/위치 서비스/배터리 최적화) 확인 |
| 창문 환기 실패 | 차량 미지원 가능. 차량 기능 정보로 미지원 감지 후 안내, 기본 배치에서 창문 닫기로 대체 |
| 업데이트 버튼에서 최신 버전 안 됨 | `version.json`의 versionCode가 설치된 앱보다 커야 함. 저장소가 공개인지 확인 |
| 알림이 안 울림 | 알림 권한, 알림음 설정, 무음 모드, 채널 중요도 확인 |
| 상태가 '미확인'으로 표시 | 응답에 일부 값이 없거나 조회 실패. 새로고침하거나 잠시 후 재시도. v0.9.21부터 아래로 당겨 새로고침·복귀 자동 갱신·백그라운드 최신 상태 공유 |
| 앱 상태만 0%/오프라인(상태바는 정상) | v0.9.21에서 백그라운드 최신 스냅샷 공유로 수정 |
| 오래 켜 두면 상태 확인 실패(충전과 무관) | 서버 세션 만료. v0.9.19·0.9.20에서 자동 재로그인 재시도, 최근 동작에 실패 이유 기록 |
| 가로 회전 시 로그인 화면·종료 | v0.9.15에서 MainActivity configChanges 추가로 재생성 방지 |
| 현기 모드 전환 시 종료 | v0.9.25에서 상태 카드 뷰 재부착 순서 수정 |
| 앱 업데이트가 안 됨/예전 버전 설치 | raw.githubusercontent 5분 캐시. v0.9.28에서 git blob 고유 주소 다운로드·APK 검증·URI grant로 수정. 그 이전 버전은 새 APK 수동 설치 1회 |
| 상태 소비량이 한자(度/百公里)로 나옴 | v0.9.26에서 숫자만 파싱해 kWh/100km로 정규화 |
| v0.9.32 설치가 안 됨(앱이 설치되지 않음) | 서명 키 변경. v0.9.31 이하 앱을 삭제한 뒤 새로 설치(로그인·설정·위젯 다시 입력) |
| 명령이 "결과 미확인"으로 나옴 | 명령은 전송됐지만 결과 조회 중 연결이 끊김(v0.9.32). 새로고침으로 차량 상태 확인 후 필요하면 다시 전송 |
| 위젯·근접 자동화가 "제어 PIN 오류로 n분간 멈췄어요" | PIN 오류 후 10분 보호(v0.9.32). 앱을 열어 PIN을 확인하고 로그인 |
| "근접 자동 잠금을 보내지 못했어요" 알림 | 앞선 요청이 2분 넘게 걸려 잠금을 보내지 못함(v0.9.32). 차 문 잠금을 직접 확인 |

---

## 11. 참고 자료·문서 위치

- 사용 매뉴얼(v0.9.32 기준): 저장소 `docs/씨라이언7 리모컨 앱 사용 매뉴얼 v0.9.32.html`, 생성 스크립트 `docs/build_manual_v093.py`(v0.9.32 내용), 화면 미리보기 `manual/hyundai_preview.png`
- 프로젝트 정리(v0.9.32): `docs/SealionRemote 프로젝트 정리 v0.9.32.md`
- 리뷰 브리프: `manual/REVIEW_BRIEF.md`, 리뷰 종합: `manual/review_결과_종합.md`
- 버전별 화면 미리보기: `preview/앱 화면 미리보기 v*.png`, `preview/simple_mode_v0.8.7.html`
- 내부 작업 노트: `~/agent-state/notes/sealionremote.md` (변경 이력 상세)
- pyBYD 참고 소스: `/tmp/pyBYD/src/pybyd` (프로토콜·명령·게이팅의 근거)
