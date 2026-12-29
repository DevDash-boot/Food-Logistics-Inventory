# 자동 테스트 — outbound

담당: C. 출고 요청, 출고처, FEFO 할당, 피킹·출고 검수, 출고 확정, LOT별 출고처 추적, LOT 리콜 보류를 확인한다. 공통 규칙은 [테스트 전략](../테스트-전략.md)을 따른다.

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.*"
```

## 출고 요청 (`outbound/outboundOrder`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.outboundOrder.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `OutboundOrderTest` | 출고 요청의 생성, 라인 추가, 상태 전이 규칙, 요청일·출고처 변경(보내지 않은 값 유지, 상태별 가능 여부), 취소 사유(`OTHER`의 메모 필수, 재취소 거부) |
| `OutboundRequestDatePolicyTest` | 신청 시각과 마감 시각에 따른 가장 이른 출고일 |
| `OutboundOrderServiceTest` | 등록·조회·수정·취소, 출고처 검사, 없는 상품·다른 조직 상품 `404`, 조직 범위. 요청일·출고처·수량·우선순위 변경(검증·재고 재판단·항목별 감사 로그, 같은 라인 중복과 다른 요청의 라인 거부), 출고 요청 복사(우선순위·수량 복사, 취소 원본, 사용 중지 출고처 거부, 원본 번호 감사 로그), 취소 사유(저장·감사 로그), 거래가 중지·삭제된 상품의 등록·복사 거부 |
| `OutboundOrderStockCheckTest` | 부족 수량 계산, 상태를 바꾸지 않는 조회 |
| `OutboundOrderUpdateRollbackTest` | 요청일·수량·우선순위를 한 번에 바꾸다 실패하면 앞의 변경과 감사 로그도 남지 않음 |
| `OutboundOrderControllerTest` | 출고 요청 API의 정상 흐름과 응답 형식, 요청일 변경·복사·사유 취소·진행 이력(시각순, 요청별 분리, 없는 요청·다른 조직 `404`)의 상태 코드, `ORG_ADMIN` 허용과 다른 담당 역할의 `403` |
| `OutboundOrderApiContractTest` | 출고 요청 API의 `400`·`404`·`405`·`409`·`415` |
| `OutboundOrderPagingTest` | 출고 요청 목록의 페이징·정렬 검증 |
| `OutboundOrderAllocatableIdsRepositoryTest` | 일괄 할당 대상 조회의 정렬(출고 날짜·우선순위·출고일시·번호), 요청하지 않은·취소·할당된 요청과 다른 조직 제외, 대기 요청 포함 |
| `OutboundOrderSummaryApiTest` | 상태별 건수와 0건 상태, 오늘 출고 예정의 날짜 경계, 출고 완료·취소 제외, 납기 초과 건수(목록 `OVERDUE`와 일치), 조직 범위, 다른 담당 역할 조회 허용, 미인증 `401` |
| `OutboundOrderDueFilterApiTest` | 목록의 납기 조건 `OVERDUE`·`TODAY`·`SOON`의 경계 시각, 출고 완료·취소 제외, `from`·`to`와 겹치는 구간, 상태·우선순위 조건과의 조합, 우선순위 정렬·페이징의 총 건수, 조직 범위, 없는 값 `400` |

`FakeShippableStockPort`는 테스트용 가짜 재고 구현이고, `ShippableStockTestConfig`가 모든 상품의 출고 가능 수량을 100으로 주입한다. 실제 재고로 구한 출고 가능 수량은 `allocation` 패키지의 `InventoryShippableStockAdapterIntegrationTest`가 확인한다.

## 출고처 (`outbound/customer`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.customer.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `CustomerControllerTest` | 출고처 등록·검색, 길이 경계, 중복 코드, 조직 범위, 이름·주소 수정, 사용 중지·재사용과 같은 상태 `409`, 네 가지 변경의 감사 로그와 요약 길이 제한, 없는 출고처·다른 조직 `404`, `ORG_ADMIN` 허용과 다른 담당 역할의 `403`, 미인증 `401` |
| `CustomerTest` | 출고처 엔터티의 수정(코드 불변, 이름 필수)과 사용 중지·재사용 규칙 |
| `CustomerPagingTest` | 출고처 목록의 페이징·정렬 검증 |

## FEFO 할당 (`outbound/allocation`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.allocation.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `FefoAllocatorTest` | 유통기한 순 분할, 만료·잔여 일수 경계, 부족분 계산, 할당 근거(순번·잔여 일수), 출고 가능 판정과 출고 가능 수량 |
| `AllocationServiceTest` | 할당·해제의 수량 정합성, 부분 할당, 재호출, 감사 로그, 할당 근거 표시, 할당 미리 보기(저장 없음, 실제 할당과 같은 결과) |
| `PartialAllocationApiTest` | 재고 일부만 잡고 오래 기다리는 요청의 기준 시간, 오래된 순, 합계, 전부 할당·해제·다른 조직 제외, 역할 `403`, 기준 오류 `400` |
| `PartialAllocationReleaseSchedulerTest` | 오래된 부분 할당의 자동 해제: 나눠 잡고 멈춘 두 요청 중 하나를 전부 할당, 계속 부족하면 재고만 반환, 48시간 전·전부 할당·다시 할당한 요청은 유지, 한 건 실패해도 나머지 처리 |
| `AllocationServiceConcurrencyTest` | Fake 재고로 동시 출고의 중복·초과 할당 방지, 중간 오류 원복 |
| `AllocationRealStockConcurrencyTest` | 실제 재고(비관적 잠금)로 같은 재고의 동시 할당, 같은 요청의 동시 재호출, 상품별 잠금 순서의 데드락 없음 |
| `AllocationMysqlConcurrencyTest` | 위 실재고 동시 할당 시나리오를 MySQL의 갭 잠금·격리 수준에서 확인. `mysql` 태그라 `./gradlew mysqlMigrationTest`로 실행 |
| `InventoryAllocationStockAdapterIntegrationTest` | 실제 재고 어댑터의 LOT 번호·유통기한 조회(다른 조직 제외), 할당·해제 수량 이동, 거래 이력(`ALLOCATION`·`RELEASE`), 조직 격리, 트랜잭션 계약, 잠금 없는 후보 조회 |
| `InventoryShippableStockAdapterIntegrationTest` | 실제 재고로 구한 출고 가능 수량(잔여 일수 경계, 기준 0, 요청일 기준, 할당분·리콜 LOT 제외)과 실제 할당 가능 수량의 일치 |
| `AllocationBatchServiceTest` | 일괄 할당의 처리 순서(출고 날짜·우선순위), 부족 시 뒤 요청 대기, 건너뜀·실패 분류, 한 건 실패 시 앞 건 유지, 중복 id |
| `AllocationInventoryForeignKeyTest` | 없는 재고를 가리키는 할당을 DB 외래키가 막음 |
| `OutboundOrderAllocationGuardTest` | 할당이 남은 요청의 수정·취소 차단 |
| `AllocationApiContractTest` | 할당·해제·조회·미리 보기·일괄 할당 API의 상태 코드와 응답(재고 부족으로 대기 중일 때의 LOT 번호 포함), 입력 검증 `400`, 다른 담당 역할의 `403` |

`FakeAllocationStockPort`, `AllocationTestConfig`, `AllocationFixture`는 테스트용 보조 코드다. 재고를 Fake로 바꾼 테스트는 `@DisableForeignKeys`(`common` 테스트 패키지)를 붙여 H2 외래키 검사를 끄고 가짜 재고 id를 쓴다. 가짜 재고를 쓰는 테스트 클래스를 새로 만들면 이 애너테이션을 붙인다. 재고 수량 이동(출고 확정의 `ship` 포함) 자체의 단위 테스트는 `inventory` 패키지의 `InventoryBalanceAllocationTest`, `InventoryTransactionAllocationTest`가 확인한다.

## 출고 우선순위 (`outbound/outboundOrder`)

| 클래스 | 확인하는 것 |
|---|---|
| `OutboundOrderPriorityFilterApiTest` | 우선순위 필터와 정렬, 상태 조건·페이징 조합, 조직 분리, 없는 값과 허용하지 않은 정렬 `400` |
| `OutboundOrderPrioritySortRepositoryTest` | 상→중→하와 역순 정렬, 같은 우선순위는 납기·요청 번호순, 필터·페이징의 총 건수 |

## 피킹·출고 검수 (`outbound/picking`, `outbound/shippingInspection`)

검수 API는 피킹에 이어지는 흐름이라 `picking` 패키지의 테스트에서 함께 확인한다.

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.picking.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `PickingFlowApiTest` | 응답의 위치 코드·LOT 번호, 요청 진행 이력에 할당·피킹·검수가 함께 나옴, 할당에서 작업 생성(같은 위치면 유통기한이 빠른 LOT 먼저), 시작·완료·검수와 재피킹, 부족 수량 사유, 순서 위반 `409`, 입력값 `400`, 다른 담당 역할 `403`, 다른 조직 `404`, 재고 수량 불변, 검수 시각 기록, 검수 불합격 사유 통계(공백 합산·건수순·기간 경계·다른 조직 제외·권한), 검수 불합격 보류와 해제(보류 중 시작·할당 해제 `409`, 합격에 보류 `400`, 역할 `403`), 목록 정렬(출고 날짜가 우선순위보다 먼저, 같은 날짜면 시각이 늦어도 긴급 먼저) |
| `PickingServiceConcurrencyTest` | 같은 작업을 동시에 시작해도 한 번만 성공 |
| `PickingDailyProductivityApiTest`, `PickingDailyProductivityServiceTest` | 일자별 추이(빈 날 채우기), 작업자 지정·전체 집계, 역할 `403`, 기간 누락·역전·초과와 날짜 형식 `400` |
| `PickingDelayApiTest`, `PickingDelayQueryTest`, `PickingDelayServiceTest` | 방치된 진행 중 작업(기본 60분)과 평균보다 오래 걸린 작업(기본 2배) 감지, 기준값 오류 `400`, 역할 `403` |
| `PickingReassignApiTest`, `PickingReassignServiceTest`, `PickingTaskReassignTest` | 관리자의 담당자 재배정(시작 시각 유지), 직원 `403`, 없는 사용자·작업 `404`, 같은 담당자 `400`, 진행 중이 아니면 `409`, 담당자 후보 조회(이름순, 역할이 둘이어도 한 번, 다른 담당 역할 제외, 직원 `403`) |
| `PickingShortReasonApiTest`, `PickingShortReasonQueryTest`, `PickingShortReasonServiceTest` | 부족 사유별 통계와 기간 조건, 역할 `403`, 날짜 오류 `400` |
| `PickingShortStockApiTest` | 덜 담은 재고를 한 줄로 합침, 피킹 뒤 실사 완료 시 제외와 실사 취소 시 재표시, 피킹 전 실사·진행 중 실사는 미반영, 남은 수량 없음·다른 조직 제외, 역할 `403` |
| `PickingWaveApiTest` | 같은 재고 라인 합치기와 위치순 정렬, 묶기 규칙 위반(1건, 중복, 없는 작업, 시작한 작업, 이미 묶인 작업), 조직 분리, 역할 `403`, 묶음 완료의 작업별 수량 반영, 개별 시작·완료 `409`, 빼기·할당 해제·재피킹 때 묶음 정리, 담당자 일괄 변경 |
| `PickingWaveConcurrencyTest` | 같은 작업을 동시에 묶어도 한 번만 성공, 묶음 완료가 중간에 실패하면 전부 되돌림 |

## 당일 마감 시각 (`outbound/outboundSetting`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.outboundSetting.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `OutboundSettingApiTest` | 기본값, 저장·변경 후 조회, 조직 분리, `ORG_ADMIN` 외 `403`, 값 누락·형식 오류 `400` |
| `OutboundSameDayTargetApiTest` | 마감 직전·정각 경계, 다른 날 출고 제외, 마감을 늦춘 조직의 당일 출고 허용, 시각 변경 뒤 기존 표시 유지와 복사 재판정, 피킹 목록의 당일 대상 우선 정렬 |
| `OutboundSettingServiceTest` | 처음 저장 충돌을 `409 INVALID_STATE`로 변환 |

## 출고 확정 (`outbound/shipment`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.shipment.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `ShipmentServiceTest` | 확정 시 `SHIPPED` 전환과 차감 요청 수량, 부족 피킹의 할당·실출고 수량 구분, 검수 전·불합격·재확정 `409`, 해제한 할당의 확정 거부와 재할당 후 확정, 확정 시점 LOT 재검사 경계(기준과 같음·하루 모자람·요청일 지남), 기준 미달 요청의 해제·재할당·재검수·확정(이전 합격 무효, 기준을 만족하면 해제 거부), 0개 피킹 LOT는 판정에서 제외, 다른 담당 역할 `403`, 다른 조직 `404` |
| `ShipmentTransactionTest` | 차감 중 오류의 상태 롤백, 같은 요청을 동시에 확정하면 한 번만 성공 |
| `OutboundPerformanceApiTest` (`outbound/outboundOrder`) | 기간별 출고 실적의 일자별·출고처별 건수와 실출고 수량, 출고 없는 날 0, 확정 전·기간 밖·다른 조직 제외, 92일 경계, 잘못된 요청 `400`, 비로그인 `401` |
| `ShipmentDetailApiTest` | 실제 재고로 확정한 뒤 재조회하면 LOT 번호·위치·할당·실출고 수량과 확정 시각·확정자가 나옴. 다른 담당 역할도 조회, 확정 전 `409`, 다른 조직·없는 요청 `404`, 비로그인 `401` |
| `ShipmentRealStockRollbackTest` | 실제 재고로 두 번째 재고의 차감이 실패하면 첫 번째 재고의 차감·거래 이력, 요청·할당 상태가 모두 원복됨. 정상 확정 뒤 실제 LOT로 출고처·실출고 수량 추적 |
| `ShipmentRealStockTest` | 실제 재고 어댑터의 출고 확정(할당 차감, `SHIPMENT`·`RELEASE` 거래 이력과 합계 정합성), 덜 나간 수량의 가용 복귀, 0개 출고, 초과 출고 거부, 실제 LOT 유통기한·출고 기준 일수 조회, 다른 조직 `NOT_FOUND` |
| `StockConsistencyFlowTest` | 만료 LOT가 섞여도 정상 LOT에만 할당·차감하고 만료 LOT 수량은 그대로, 할당·해제를 반복해도 LOT별 가용+할당이 처음 재고와 같음 |
| `ShipmentMovementMysqlConcurrencyTest` | 같은 재고·보관 위치를 두고 재고 이동 완료·적치·반품 재입고가 각각 출고 확정과 겹쳐도(양쪽 선행) 둘 다 성공하고, 재고 수량·위치 사용량·거래 이력이 맞음. MySQL 전용(`mysql` 태그)이라 `./gradlew mysqlMigrationTest`로 실행 |

`FakeShipmentStockPort`는 차감 호출을 기록하고 LOT 유통기한·실패를 조절하는 가짜 재고이고, `ShipmentTestConfig`가 실제 재고 어댑터 대신 주입한다. 수량 차감과 거래 이력은 `ShipmentRealStockTest`가 확인한다.

## LOT별 출고처 추적 (`outbound/lotTrace`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.lotTrace.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `LotTraceApiTest` | 확정된 출고의 출고처·수량·출고일, LOT별 분리와 같은 LOT의 위치별 합산, 여러 출고 요청, 부족 피킹의 실제 수량, 0개 피킹·미확정·해제 후 취소 제외, 내역 없음 빈 배열, 다른 담당 역할 조회 허용, 없는 LOT·다른 조직 `404`, 잘못된 `lotId` `400`, 미인증 `401` |

## LOT 리콜 보류 (`outbound/lotRecall`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.lotRecall.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `LotRecallApiTest` | 등록 시 이미 나간 출고처 응답, 중복 등록과 재해제 `409`, 해제 후 재등록, 사유 길이 경계, 할당 후보 제외와 재고 대기, 할당 후 리콜된 요청의 확정 차단·해제·재할당, 검수 불합격 뒤 재피킹 대기·보류 중 리콜의 할당 해제, 묶음 시작 때 리콜 작업·LOT 안내, 여러 LOT 중 일부 리콜, 0개 피킹 LOT 제외, 리콜 해제 후 확정, 리콜 LOT가 할당된 작업의 피킹 시작 차단, 피킹 중 리콜된 LOT를 담은 완료 차단과 0개 입력 완료, 관리자 외 등록·해제 `403`, 다른 조직 `404`, 미인증 `401`, 감사 로그 |
| `LotRecallConcurrencyTest` | 같은 LOT를 동시에 등록해도 리콜은 하나만 생김, 동시에 해제해도 감사 로그는 하나, 리콜 등록 중의 출고 확정 검사는 기다렸다가 막음 |
| `PickingWaveServiceTest` | 잠그는 사이 묶음에서 빠진 작업은 시작하지 않음 |
| `OutboundInputLengthTest` (`outbound`) | 검수 사유·부족 사유 255자 경계 |
| `KeywordEscapeRepositoryTest` (`outbound`) | 출고처·게시글 검색의 `%`, `_`, `!`를 글자 그대로 찾음 |
| `SubscriptionBlockPathTest` (`common/config`) | 만료 조직의 묶음 피킹·리콜·마감 설정 변경 `403` |

## 공통(검색 조건) (`outbound`)

| 클래스 | 확인하는 것 |
|---|---|
| `QueryParamTypeMismatchTest` | 타입이 틀린 검색 조건의 `400 INVALID_REQUEST` |

## 아직 확인하지 못하는 것

- 할당·해제, 출고 가능 수량, 출고 확정의 재고 차감·잔량 복귀·`SHIPMENT` 거래 이력은 실제 재고로 확인한다. 다만 검수부터 확정까지 이어지는 서비스 흐름 전체를 실제 재고로 돌리는 자동 테스트는 없고, 수동 테스트(C-D8)로 확인했다. 가용 수량을 격리로 옮기는 처리는 아직 코드에 없어 격리 LOT 제외는 수량 컬럼이 분리돼 있다는 것까지만 확인한다.
- H2를 사용하므로 MySQL의 잠금 동작(`FOR UPDATE`, 잠금 대기 시간 힌트)은 확인하지 못한다. MySQL에서 동시 할당을 다시 확인해야 한다.
- 피킹 완료 요청은 라인 ID와 수량만 받아 다른 위치·LOT를 보낼 입력이 없으므로 위치·LOT 대조 테스트는 두지 않는다.
- 리콜 LOT로 완료가 거부될 때 입력한 수량이 되돌려지는지는 테스트가 한 트랜잭션에서 돌아 확인하지 못한다.
- React 화면에는 자동 테스트가 없다. lint와 빌드만 확인한다.
- Flyway를 끄고 실행하므로 `shipped_at` 컬럼, `lot_recall_tb` 테이블, 출고 라인의 상품 외래키를 추가하는 마이그레이션은 검사하지 않는다.
