# Sealion7-Key (씨라이언7 리모컨)

BYD 씨라이언7(Sealion 7) 비공식 안드로이드 리모컨 앱입니다. BYD 클라우드 API(해외/한국 엔드포인트)를 사용합니다.

## 최신 버전
- 현재 배포: **v0.9.33** (versionCode 51)
- **v0.9.31 이하에서 올라올 때**: v0.9.32부터 서명 키가 바뀌어 업데이트 설치가 되지 않습니다. 기존 앱을 삭제한 뒤 APK를 새로 설치해 주세요(로그인·설정은 다시 입력).
- 앱 설치 파일: [Sealion7-Key.apk](Sealion7-Key.apk)
- 앱 내 **설정 → 업데이트 (GitHub)** 버튼이 이 저장소의 `version.json`을 읽어 상위 버전일 때 APK를 내려받아 설치합니다.

## 문서
- [프로젝트 상세 정리 (v0.9.32)](docs/SealionRemote%20프로젝트%20정리%20v0.9.32.md)
- [사용 매뉴얼 (v0.9.32, HTML)](docs/씨라이언7%20리모컨%20앱%20사용%20매뉴얼%20v0.9.32.html)
- 매뉴얼 생성 스크립트: `docs/gen_screens_v093.py`, `docs/build_manual_v093.py`, 화면 이미지 `docs/093_*.png`

## 빌드
```
./build.sh
```
Android build-tools(aapt2, d8, apksigner)와 android-30 platform jar가 필요합니다.

## 구조
- `src/` 안드로이드 앱 소스(Java)
- `res/`, `assets/` 리소스
- `test/` 가짜 서버 기반 API/시퀀스/근접 로직 테스트
- `version.json` 앱 업데이트 확인용 버전 정보

## 새 버전 배포 방법
1. AndroidManifest.xml의 versionCode/versionName을 올리고 `./build.sh`로 APK 빌드
2. APK를 `Sealion7-Key.apk`로 이 저장소에 복사
3. `version.json`의 `versionCode`/`versionName`을 올려 커밋·푸시

## 주의
- 공식 BYD 앱이 아닌 개인용 비공식 앱이며, BYD 서버 정책 변경 시 동작이 달라질 수 있습니다.
- 실제 차량 제어는 본인 책임으로 사용하세요. 근접 자동화는 먼저 "근접 시험(알림만)"으로 검증하기를 권장합니다.

## 문서
- [프로젝트 상세 정리 v0.9.32](docs/SealionRemote%20프로젝트%20정리%20v0.9.32.md)
- [사용 매뉴얼 v0.9.32](docs/씨라이언7%20리모컨%20앱%20사용%20매뉴얼%20v0.9.32.html)
