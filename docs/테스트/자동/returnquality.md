# 자동 테스트 — returnquality

담당: D. 반품 접수·검수·재입고·격리·폐기와 만료 재고 폐기 신청을 확인한다. 공통 규칙은 [테스트 전략](../테스트-전략.md)을 따른다.

```powershell
.\gradlew.bat test --tests "com.foodlogistics.returnquality.*"
```

2026-12-29에 `fix/code-review-majors` 브랜치(`7e6aff4`)에서 실행했다. H2 62건과 MySQL 8.4 5건, 총 67건이며 모두 통과했다. 실패·오류·건너뜀은 각 0건이다.

| 분류 | 건수 | 클래스별 건수 |
|---|---|---|
| 반품 접수·검수·처리 | 45 | `ReturnOrderServiceTest` 33, `ReturnOrderControllerTest` 8, `ReturnLineTest` 2, `ReturnOrderConcurrencyTest` 2 |
| 만료 재고 폐기 | 17 | `InventoryDisposalRequestServiceTest` 9, `InventoryDisposalSchedulerTest` 4, `InventoryDisposalRequestRepositoryTest` 3, `InventoryDisposalConcurrencyTest` 1 |
| MySQL | 5 | `InventoryDisposalRequestMysqlTest` 3, `ReturnOrderMysqlConcurrencyTest` 2 |

## 반품 접수·검수·처리 (`returnquality/returnorder`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.returnquality.returnorder.*"
```

| 클래스 | 확인하는 것 | 결과 |
|---|---|---|
| `ReturnLineTest` | 반품 라인의 수량은 1 이상 | 2건 통과 |
| `ReturnOrderServiceTest` | 접수 가능 조건(출고 완료, 같은 조직, 원출고의 상품·실제 출고 수량)과 남은 수량 한도, 검수 판정 저장과 재검수 거부, 재입고·격리·폐기의 나눠 처리와 누적 수량 한도, LOT별 한도, 만료 LOT 재입고 거부, 같은 요청 키 중복 거부, 성공·실패 시 감사 로그 | 33건 통과 |
| `ReturnOrderControllerTest` | 접수·목록·상세·검수 API의 상태 코드와 응답, 다른 조직 반품 `404`, 다른 담당 역할의 접수·검수 `403`, 품질 담당의 폐기 거부 | 8건 통과 |
| `ReturnOrderConcurrencyTest` | 같은 원출고에 동시 접수해도 원출고 수량을 넘지 않음, 동시에 재입고해도 반품 수량을 넘지 않음 | 2건 통과 |

## 만료 재고 폐기 (`returnquality/disposal`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.returnquality.disposal.*"
```

| 클래스 | 확인하는 것 | 결과 |
|---|---|---|
| `InventoryDisposalRequestServiceTest` | 승인 시 가용 재고가 격리 재고로 이동, 부분·전량 폐기, 미승인 폐기 거부, 반려 시 재고·거래 이력 유지, 같은 재고의 중복 신청 거부, 자동 신청은 승인 전까지 재고 유지, 승인·반려·폐기 감사 로그 | 9건 통과 |
| `InventoryDisposalSchedulerTest` | 만료 재고의 자동 폐기 신청, 같은 요청 키 건너뜀, 한 건이 실패해도 다음 건 처리, 만료 재고가 없으면 신청 없음 | 4건 통과 |
| `InventoryDisposalRequestRepositoryTest` | 만료되고 가용 수량이 있으며 진행 중인 신청이 없는 재고만 조회, 요청 키는 조직 안에서만 유일 | 3건 통과 |
| `InventoryDisposalConcurrencyTest` | 동시 폐기 신청은 하나만 생성 | 1건 통과 |

## MySQL에서 확인

H2와 잠금·제약 동작이 다를 수 있어 MySQL 8.4 임시 컨테이너에서 따로 실행한다. `SPRING_DATASOURCE_URL`·`SPRING_DATASOURCE_USERNAME`·`SPRING_DATASOURCE_PASSWORD`를 지정해야 한다.

```powershell
.\gradlew.bat mysqlMigrationTest --tests "*InventoryDisposalRequestMysqlTest" --tests "*ReturnOrderMysqlConcurrencyTest"
```

| 클래스 | 확인하는 것 | 결과 |
|---|---|---|
| `InventoryDisposalRequestMysqlTest` | 폐기 대상 재고 조회와 요청 키의 조직별 유일 제약 | 3건 통과 |
| `ReturnOrderMysqlConcurrencyTest` | 동시 접수·동시 재입고의 수량 한도 | 2건 통과 |

## 아직 확인하지 못하는 것

- 같은 반품의 동시 검수. 자동 테스트가 없어 [수동 테스트](../수동/D-반품-구독-감사.md) D-추가-2로 확인했다
- 거래처 반송의 감사 로그(`RETURNED_TO_SUPPLIER`)는 이 폴더에 테스트가 없다. 입고 테스트 `InboundQuarantineTest`에서 확인한다
- 만료 재고 자동 폐기 신청의 실제 새벽 2시 실행
