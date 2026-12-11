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
