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
| `OutboundOrderTest` | 출고 요청의 생성, 라인 추가, 상태 전이 규칙 |
| `OutboundRequestDatePolicyTest` | 신청 시각에 따른 가장 이른 출고일 |
| `OutboundOrderServiceTest` | 등록·조회·수정·취소, 출고처 검사, 없는 상품·다른 조직 상품 `404`, 조직 범위 |
| `OutboundOrderStockCheckTest` | 부족 수량 계산, 상태를 바꾸지 않는 조회 |
| `OutboundOrderControllerTest` | 출고 요청 API의 정상 흐름과 응답 형식, `ORG_ADMIN` 허용과 다른 담당 역할의 `403` |
| `OutboundOrderApiContractTest` | 출고 요청 API의 `400`·`404`·`405`·`409`·`415` |
| `OutboundOrderPagingTest` | 출고 요청 목록의 페이징·정렬 검증 |
| `OutboundOrderSummaryApiTest` | 상태별 건수와 0건 상태, 오늘 출고 예정의 날짜 경계, 출고 완료·취소 제외, 조직 범위, 다른 담당 역할 조회 허용, 미인증 `401` |

`FakeShippableStockPort`는 테스트용 가짜 재고 구현이다.

## 출고처 (`outbound/customer`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.customer.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `CustomerControllerTest` | 출고처 등록·검색, 길이 경계, 중복 코드, 조직 범위, `ORG_ADMIN` 허용과 다른 담당 역할의 `403` |
| `CustomerPagingTest` | 출고처 목록의 페이징·정렬 검증 |

## FEFO 할당 (`outbound/allocation`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.allocation.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `FefoAllocatorTest` | 유통기한 순 분할, 만료·잔여 일수 경계, 부족분 계산 |
| `AllocationServiceTest` | 할당·해제의 수량 정합성, 부분 할당, 재호출, 감사 로그 |
| `AllocationServiceConcurrencyTest` | 동시 출고의 중복·초과 할당 방지, 중간 오류 원복 |
| `OutboundOrderAllocationGuardTest` | 할당이 남은 요청의 수정·취소 차단 |
| `AllocationApiContractTest` | 할당·해제·조회 API의 상태 코드와 응답, 다른 담당 역할의 할당·해제 `403` |

`FakeAllocationStockPort`와 `AllocationTestConfig`는 테스트용 보조 코드다.

## 피킹·출고 검수 (`outbound/picking`, `outbound/shippingInspection`)

검수 API는 피킹에 이어지는 흐름이라 `picking` 패키지의 테스트에서 함께 확인한다.

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.picking.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `PickingFlowApiTest` | 할당에서 작업 생성, 시작·완료·검수와 재피킹, 부족 수량 사유, 순서 위반 `409`, 입력값 `400`, 다른 담당 역할 `403`, 다른 조직 `404`, 재고 수량 불변 |
| `PickingServiceConcurrencyTest` | 같은 작업을 동시에 시작해도 한 번만 성공 |

## 출고 확정 (`outbound/shipment`)

```powershell
.\gradlew.bat test --tests "com.foodlogistics.outbound.shipment.*"
```

| 클래스 | 확인하는 것 |
|---|---|
| `ShipmentServiceTest` | 확정 시 `SHIPPED` 전환과 차감 요청 수량, 부족 피킹의 할당·실출고 수량 구분, 검수 전·불합격·재확정 `409`, 해제한 할당의 확정 거부와 재할당 후 확정, 확정 시점 LOT 재검사 경계(기준과 같음·하루 모자람·요청일 지남), 기준 미달 요청의 해제·재할당·재검수·확정(이전 합격 무효, 기준을 만족하면 해제 거부), 0개 피킹 LOT는 판정에서 제외, 다른 담당 역할 `403`, 다른 조직 `404` |
| `ShipmentTransactionTest` | 차감 중 오류의 상태 롤백, 같은 요청을 동시에 확정하면 한 번만 성공 |
| `StockConsistencyFlowTest` | 만료 LOT가 섞여도 정상 LOT에만 할당·차감하고 만료 LOT 수량은 그대로, 할당·해제를 반복해도 LOT별 가용+할당이 처음 재고와 같음 |
| `TemporaryShipmentStockPortTest` | 할당용과 확정용 임시 재고가 같은 잔량에 같은 유통기한·출고 기준을 답함 |

`FakeShipmentStockPort`는 차감 호출을 기록하고 LOT 유통기한·실패를 조절하는 가짜 재고이고, `ShipmentTestConfig`가 임시 구현 대신 주입한다. 수량 차감과 거래 이력은 확인하지 않는다.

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
| `LotRecallApiTest` | 등록 시 이미 나간 출고처 응답, 중복 등록과 재해제 `409`, 해제 후 재등록, 사유 길이 경계, 할당 후보 제외와 재고 대기, 할당 후 리콜된 요청의 확정 차단·해제·재할당, 여러 LOT 중 일부 리콜, 0개 피킹 LOT 제외, 리콜 해제 후 확정, 관리자 외 등록·해제 `403`, 다른 조직 `404`, 미인증 `401`, 감사 로그 |

## 공통(검색 조건) (`outbound`)

| 클래스 | 확인하는 것 |
|---|---|
| `QueryParamTypeMismatchTest` | 타입이 틀린 검색 조건의 `400 INVALID_REQUEST` |

## 아직 확인하지 못하는 것

- 재고는 가짜 구현이나 임시 구현을 쓴다. 실제 재고 반영(출고 확정의 차감·잔량 복귀 포함), 격리 LOT 제외, 거래 이력은 B의 재고 연동 뒤에 확인한다.
- H2를 사용하므로 MySQL의 잠금 동작은 확인하지 못한다.
- 피킹의 위치·LOT 대조는 재고(#5) 연동 뒤에 확인한다.
- Flyway를 끄고 실행하므로 `shipped_at` 컬럼, `lot_recall_tb` 테이블, 출고 라인의 상품 외래키를 추가하는 마이그레이션은 검사하지 않는다.
