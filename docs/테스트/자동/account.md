# 자동 테스트 — account

담당: A. 가입·로그인과 사용자 관리를 확인한다. 공통 규칙은 [테스트 전략](../테스트-전략.md)을 따른다.

```powershell
.\gradlew.bat test --tests "com.foodlogistics.account.*"
```

## 가입·로그인·사용자 (`account/user`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.account.user.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `AccountAuthenticationTest` | 가입, 비밀번호 규칙과 경계값, 로그인 성공·실패, 토큰 인증 |
| `UserManagementTest` | 직원 생성, 길이 경계, 중복 ID, 권한과 미인증 거부 |
| `AccountLifecycleTest` | 복수 역할 검색, 빈 페이지의 전체 건수, 정렬 제한, 조직 격리, 관리자 보호, 역할 변경·검증, 비활성화와 전체 세션 폐기, 토큰 만료·동시 재발급·반복 로그아웃 |

## 2026-12-24 실행 결과

`feat/66-account-roles`에서 Java 21, H2, MockMvc로 계정 패키지를 확인했다. 로컬 테스트용 `JWT_SECRET`을 설정한 뒤 다음 명령을 실행했다.

```powershell
.\gradlew.bat test --offline --tests "com.foodlogistics.account.*"
```

가입·인증 18건, 직원 관리 9건, 계정 상태·토큰 9건으로 총 36건이 통과했다. 실패·오류·건너뜀은 각각 0건이다. MySQL의 마이그레이션과 실제 동시 HTTP 요청 결과는 [A 수동 테스트](../수동/A-입고-사용자.md#계정과-역할-관리-66)에 기록했다.

로그인과 재발급을 각각 비활성화와 동시에 요청한다. 토큰 발급이 먼저 끝나도 계정을 다시 활성화한 뒤에는 기존 토큰과 동시 요청으로 받은 토큰을 모두 거부해야 한다.

MN-4·MN-5 회귀 검증에는 특수문자가 포함된 8자·72자 비밀번호, 짧거나 긴 비밀번호 거부, 가입 필드 255자 허용과 초과 거부, 로그인 성공 시 실패 횟수 초기화, 5회 연속 실패 후 차단을 포함한다. 잠금 만료는 고정 시각에서 899초와 900초를 비교했다.
