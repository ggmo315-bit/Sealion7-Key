# 서비스 시뮬레이션 테스트 (Robolectric)

`RoboSmoke.java`는 실제 `ProximityService`·알림·버튼 코드를 기기 없이 JVM에서 실행합니다.
블루투스 신호는 가짜 값을 넣고, 근접 자동화는 "시험(알림만)" 모드로 돌려 네트워크 없이 확인합니다.

확인하는 것: 알림 레이아웃과 버튼 3개, 서비스 시작, 약한 신호만 들은 시작에서 잠금 안 함,
접근 감지, 이탈 감지, 30초 쿨다운, 신호 소실 잠금, 알림의 근접 자동화 끄기, 문 버튼의 "보내는 중" 표시,
버튼 명령이 서비스 안에서 실행되고 끝나는지.

확인하지 못하는 것: 실제 블루투스 수신, 절전 동작, 삼성/안드로이드 버전별 차이, 실제 차량 응답.

## 실행
- JDK 8 필요 (Robolectric 3.8은 최신 JDK에서 동작하지 않음)
- 의존성: `org.robolectric:robolectric:3.8`, `junit:junit:4.12`,
  `org.robolectric:android-all:8.1.0-robolectric-4611349` 와 그 전이 의존성을 한 폴더(`LIBS`)에 받음
- `build.sh`로 빌드한 뒤(`build/classes` 생성), 저장소 루트에서:

```
javac -encoding UTF-8 -cp "build/classes:LIBS/*" -d rt test/robo/*.java
java -Dfile.encoding=UTF-8 -Drobolectric.offline=true -Drobolectric.dependency.dir=LIBS \
  -cp "rt:build/classes:LIBS/*" org.junit.runner.JUnitCore com.gmkim.sealionremote.RoboSmoke com.gmkim.sealionremote.RoboUi
```
