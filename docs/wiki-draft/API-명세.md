# WMS API 명세 초안

## 공통 규칙

- Base path: `/api`
- JSON 요청·응답 사용
- 목록 API는 `page`, `size`, `sort`를 지원한다.
- 성공 응답은 HTTP 상태 코드와 자원 정보를 반환한다.
- 검증 실패는 `400`, 권한 부족은 `403`, 대상 없음은 `404`, 상태·재고 충돌은 `409`를 사용한다.
- 모든 재고 변경 API는 처리자와 참조 이력을 남긴다.

## 기준 응답 형식

```json
{
  "data": {},
  "message": "성공",
  "timestamp": "2026-12-01T09:00:00+09:00"
}
```

## 기준 엔드포인트

### 사용자·권한

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/users/me` | 현재 사용자와 역할 조회 |
| GET | `/api/users` | 관리자용 사용자 목록 |
| PATCH | `/api/users/{id}/roles` | 사용자 역할 변경 |

소셜 로그인과 이메일 인증은 제공하지 않는다. 내부 인증 방식은 팀 결정에 따라 최소한으로 구현한다.

### 기준정보

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/suppliers` | 거래처 등록 |
| GET | `/api/suppliers` | 거래처 검색 |
| POST | `/api/products` | 상품 등록 |
| GET | `/api/products` | 상품 검색·목록 |
| GET | `/api/products/{id}` | 상품 상세 |
| PATCH | `/api/products/{id}` | 상품 수정·사용 중지 |
| POST | `/api/warehouses` | 물류센터 등록 |
| GET | `/api/warehouses/{id}/locations` | 보관 위치 목록 |
| POST | `/api/warehouses/{id}/locations` | 보관 위치 등록 |

### 입고·검수

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/inbound-orders` | 입고 요청 등록 |
| GET | `/api/inbound-orders` | 입고 요청 목록·상태 검색 |
| GET | `/api/inbound-orders/{id}` | 입고 요청 상세 |
| POST | `/api/inbound-orders/{id}/inspection` | 입고 검수 결과 등록 |
| POST | `/api/inbound-orders/{id}/confirm` | 입고 확정 및 LOT 생성 |
| POST | `/api/inbound-orders/{id}/reject` | 불합격 격리·반송 처리 |

### 적치

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/putaway-tasks` | 적치 작업 목록 |
| GET | `/api/putaway-tasks/{id}` | 적치 작업 상세 |
| POST | `/api/putaway-tasks/{id}/start` | 적치 시작 |
| POST | `/api/putaway-tasks/{id}/complete` | 적치 완료 및 위치 재고 반영 |
| POST | `/api/putaway-tasks/{id}/hold` | 적치 보류 |

### 재고·실사

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/inventory` | 상품·LOT·위치별 재고 조회 |
| GET | `/api/inventory/expiring` | 유통기한 임박 재고 조회 |
| GET | `/api/inventory/lots/{lotNumber}` | LOT 상세 재고 조회 |
| POST | `/api/inventory/transfers` | 재고 위치 이동 |
| GET | `/api/inventory/movements` | 재고 이동 이력 조회 |
| POST | `/api/inventory/movements` | 위치 이동 요청 |
| POST | `/api/inventory/movements/{id}/complete` | 위치 이동 완료 |
| POST | `/api/inventory/movements/{id}/cancel` | 위치 이동 취소 |
| POST | `/api/stocktakes` | 재고실사 생성 |
| POST | `/api/stocktakes/{id}/complete` | 실사 완료 및 차이 계산 |
| POST | `/api/inventory/adjustments` | 재고 조정 |
| GET | `/api/inventory/transactions` | 재고 거래 이력 조회 |

### 출고·FEFO·피킹

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/outbound-orders` | 출고 요청 등록 |
| GET | `/api/outbound-orders` | 출고 요청 목록 |
| GET | `/api/outbound-orders/{id}` | 출고 요청 상세 |
| POST | `/api/outbound-orders/{id}/allocate` | FEFO 재고 할당 |
| GET | `/api/outbound-orders/{id}/allocations` | LOT 할당 결과 조회 |
| GET | `/api/picking-tasks` | 피킹 작업 목록 |
| POST | `/api/picking-tasks/{id}/complete` | 피킹 완료 |
| POST | `/api/outbound-orders/{id}/inspection` | 출고 검수 |
| POST | `/api/outbound-orders/{id}/confirm` | 출고 확정 및 재고 차감 |

### 반품·품질

| Method | Path | 설명 |
|---|---|---|
| POST | `/api/returns` | 반품 접수 |
| GET | `/api/returns` | 반품 목록 |
| GET | `/api/returns/{id}` | 반품 상세 |
| POST | `/api/returns/{id}/inspection` | 반품 검수 |
| POST | `/api/returns/{id}/restock` | 재판매 가능 상품 재입고 |
| POST | `/api/returns/{id}/quarantine` | 품질 보류·격리 |
| POST | `/api/returns/{id}/dispose` | 폐기 처리 |

### 운영·감사

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/dashboard/summary` | 입고·출고·재고·임박 상품 요약 |
| GET | `/api/audit-logs` | 상태·수량 변경 감사 로그 |
| GET | `/api/health` | 애플리케이션 상태 확인 |

## 동시성 기준

- `POST /api/outbound-orders/{id}/allocate`는 LOT 가용 수량을 잠근 뒤 할당한다.
- `POST /api/outbound-orders/{id}/confirm`은 중복 확정을 거부한다.
- 출고·입고·적치·조정이 실패하면 상태와 수량 변경이 함께 롤백되어야 한다.
