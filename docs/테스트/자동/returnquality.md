# 자동 테스트 — returnquality

담당: D. 반품 접수와 검수를 확인한다. 공통 규칙은 [테스트 전략](../테스트-전략.md)을 따른다.

```powershell
.\gradlew.bat test --tests "com.foodlogistics.returnquality.*"
```

## 반품 접수·검수 (`returnquality/returnorder`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.returnquality.returnorder.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `ReturnLineTest` | 반품 라인의 수량은 1 이상 |
| `ReturnOrderServiceTest` | 접수 가능 조건과 수량 한도, 검수 판정, 조직 범위 |
| `ReturnOrderControllerTest` | 접수·목록·상세·검수 API의 상태 코드와 응답, 다른 담당 역할의 접수·검수 `403` |
