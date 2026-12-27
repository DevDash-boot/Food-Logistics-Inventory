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
| `ReturnOrderConcurrencyTest` | 같은 원출고에 동시 접수해도 원출고 수량을 넘지 않음, 같은 반품을 동시에 검수해도 한 번만 기록됨 |

2026-12-18에 `JWT_SECRET`에 로컬 테스트 값을 지정하고 `.\gradlew.bat test --offline --tests "com.foodlogistics.returnquality.*"`를 실행했다. 총 28건이며 모두 통과했다. 실패·오류·건너뜀은 각 0건이다.

| 클래스 | 건수 |
|---|---|
| `ReturnLineTest` | 2 |
| `ReturnOrderServiceTest` | 17 |
| `ReturnOrderControllerTest` | 7 |
| `ReturnOrderConcurrencyTest` | 2 |

`ReturnOrderConcurrencyTest`는 [수동 테스트 D-추가-1·D-추가-2](../수동/D-반품-구독-감사.md)에서 찾은 동시 접수·동시 검수 버그의 수정(원출고·반품 행 잠금)을 자동으로 확인한다. 자동 테스트는 H2로 실행하므로 MySQL에서의 잠금 동작은 수동 테스트 결과를 따른다.
