# Swagger 사용법 — 로그인부터 파트별 API 호출까지

- **목적**: Swagger UI만으로 우리 API를 직접 호출해 보는 순서를 안내한다.
- **대상**: 팀원 전체 (처음 써 보는 사람 포함)
- **최신 확인일**: 2026-12-16

엔드포인트 전체 규격은 [API 명세](../설계/API-명세.md), 앱 실행 환경은 [로컬 개발 환경](로컬-개발-환경.md)을 본다.

## 한눈에 보는 순서

1. `local` 프로필로 앱 실행
2. `http://localhost:8080/swagger-ui.html` 접속
3. `5-사용자` 그룹에서 **조직 가입** → **로그인**
4. 로그인 응답 헤더의 토큰을 **Authorize**에 입력
5. 그룹을 바꿔 가며 파트별 API 호출

## 1. 앱 실행과 접속

Swagger는 **`local` 프로필에서만** 열린다. `docker`·운영·기본 프로필에서는 꺼져 있다.

1. MySQL을 띄운다.

   ```powershell
   docker compose up -d mysql
   ```

2. IntelliJ에서 프로필 `local`, 환경 변수 `JWT_SECRET`을 설정하고 앱을 실행한다. 설정 방법은 [로컬 개발 환경](로컬-개발-환경.md)의 "처음 한 번만"에 있다.
3. 브라우저에서 연다.

   ```text
   http://localhost:8080/swagger-ui.html
   ```

## 2. Swagger 화면 읽는 법

오른쪽 위 **Select a definition**에서 그룹을 고르면 그 파트의 API만 보인다.

| 그룹 | 내용 | 담당 |
|---|---|---|
| `1-입고` | 입고 요청·검수·확정, 격리·반송, 적치 | A |
| `2-재고` | 거래처, 창고, 보관 위치, 카테고리, 상품 | B |
| `3-출고` | 출고처, 출고 요청, 할당, 피킹, 출고 검수, 출고 확정 | C |
| `4-반품` | 반품 접수, 반품 검수 | D |
| `5-사용자` | 조직 가입, 로그인, 내 정보, 직원 생성 | A |
| `6-구독` | 요금제, 구독, 결제 내역 | D |
| `7-게시판` | 공지사항, 인수인계, 댓글 | C |

API 하나를 호출하는 방법은 항상 같다.

1. API 줄을 클릭해 펼친다.
2. 오른쪽의 **Try it out**을 누른다.
3. 경로 변수(`id` 등)와 Request body를 채운다.
4. 파란 **Execute**를 누른다.
5. 아래 **Server response**에서 Code, Response body, Response headers를 본다.

## 3. 로그인하기

### 3-1. 조직 가입 (처음 한 번)

`5-사용자` → `POST /api/organizations`

```json
{
  "loginId": "admin1",
  "password": "test1234",
  "name": "관리자",
  "organizationName": "테스트물류"
}
```

- `201`이면 성공이다. 가입한 계정은 자동으로 **조직 관리자(`ORG_ADMIN`)** 가 되고, 이 문서의 모든 API를 호출할 수 있다.
- 비밀번호는 **영문·숫자만, 4자 이상**이다. 특수문자를 넣으면 `400`이다.
- `409 이미 존재하는 ID입니다`가 나오면 이미 만든 계정이다. 3-2로 넘어간다.

### 3-2. 로그인

`5-사용자` → `POST /api/auth/login`

```json
{
  "loginId": "admin1",
  "password": "test1234"
}
```

**토큰은 Response body가 아니라 Response headers에 있다.**

```text
authorization: Bearer eyJ0eXAiOiJKV1QiLCJhbGciOi...
```

`Bearer ` 뒤의 **`eyJ`부터 끝까지** 복사한다.

### 3-3. Authorize에 토큰 넣기

1. 화면 오른쪽 위 **Authorize** (자물쇠)를 누른다.
2. `Value` 칸에 복사한 토큰을 붙여 넣는다. **`Bearer`는 쓰지 않는다.** Swagger가 알아서 붙인다.
3. **Authorize** → **Close**.

### 3-4. 확인

`5-사용자` → `GET /api/users/me`를 실행해 `200`과 내 정보가 나오면 로그인된 것이다.

- 토큰은 **30분** 동안 유효하다. `401`이 나오기 시작하면 3-2부터 다시 한다.
- 새 토큰으로 바꿀 때는 Authorize → **Logout** → 새 토큰 입력 순서로 한다.
- 페이지를 새로고침하면 토큰이 지워진다. 다시 넣는다.

### 3-5. 직원 계정 만들기 (권한 테스트용, 선택)

관리자로 로그인한 상태에서 `5-사용자` → `POST /api/users`

```json
{
  "loginId": "outbound1",
  "password": "test1234",
  "name": "출고직원",
  "roleCodes": ["OUTBOUND_STAFF"]
}
```

만든 계정으로 3-2 ~ 3-3을 반복하면 그 직원 권한으로 호출된다. 직원은 **같은 조직**의 데이터를 본다.

| 권한 | 등록·수정·삭제 가능 범위 |
|---|---|
| `ORG_ADMIN` | 전부. 직원 생성, 공지 작성, 구독, 감사 로그는 관리자만 가능 |
| `INBOUND_STAFF` | 입고 요청·검수·확정, 반송, 적치 |
| `INVENTORY_STAFF` | 거래처, 창고, 보관 위치, 카테고리, 상품, 적치 |
| `OUTBOUND_STAFF` | 출고처, 출고 요청, 할당, 피킹, 출고 검수·확정 |
| `QUALITY_STAFF` | 반품 접수, 반품 검수 |

대부분의 조회(GET)와 인수인계는 로그인만 하면 된다.

## 4. 파트별 사용법

파트끼리 데이터가 이어진다. 처음이라면 아래 순서를 권한다.

```text
2-재고 (거래처·상품 등록) ─┬─→ 1-입고 (입고 요청 → 검수 → 확정 → 적치)
                          └─→ 3-출고 (출고처 → 요청 → 할당 → 피킹 → 검수 → 확정) ─→ 4-반품
```

**예시 JSON의 ID는 새 DB 기준으로 전부 `1`이다.** 내 DB에서는 다를 수 있으므로 항상 앞 단계 응답에 나온 ID로 바꿔 넣는다.

### 4-1. 재고·창고 (B) — `2-재고`

입고와 출고에 거래처와 상품 ID가 필요해서 가장 먼저 한다.

**① 거래처 등록** `POST /api/suppliers`

```json
{
  "code": "SUP-001",
  "name": "한강식품"
}
```

**② 창고 등록** `POST /api/warehouses`

```json
{
  "code": "WH-001",
  "name": "1센터"
}
```

**③ 보관 위치 등록** `POST /api/warehouses/{id}/locations` — `id`는 ②의 창고 ID

```json
{
  "code": "A-01-01",
  "storageType": "AMBIENT",
  "capacity": 1000
}
```

`storageType`: `AMBIENT`(상온), `CHILLED`(냉장), `FROZEN`(냉동)

**④ 상세 카테고리 등록** `POST /api/product-categories`

```json
{
  "categoryGroup": "PROCESSED_FOOD",
  "name": "라면"
}
```

`categoryGroup`: `AGRICULTURE`(농산물), `LIVESTOCK`(축산물), `SEAFOOD`(수산물), `DAIRY`(유제품), `PROCESSED_FOOD`(가공식품), `UNCATEGORIZED`(미분류)

**⑤ 상품 등록** `POST /api/products`

```json
{
  "sku": "RAMEN-001",
  "name": "봉지라면",
  "storageType": "AMBIENT",
  "categoryGroup": "PROCESSED_FOOD",
  "categoryId": 1
}
```

**⑥ 상품 활성화** `PATCH /api/products/{id}` — `id`는 ⑤의 상품 ID

```json
{
  "status": "ACTIVE"
}
```

**상품은 `INACTIVE` 상태로 등록된다.** 이 단계를 건너뛰면 4-2의 입고 요청이 `409 INVALID_STATE`로 막힌다.

**그 밖의 API**

| 하고 싶은 것 | API | 참고 |
|---|---|---|
| 상품 목록 | `GET /api/products` | `page`는 0부터, `sort`는 `ID`·`SKU`·`NAME` |
| 상품 상세 | `GET /api/products/{id}` | |
| 상품 수정 | `PATCH /api/products/{id}` | 예: `{"name": "봉지라면 5입"}` |
| 거래처 목록 | `GET /api/suppliers` | `sort`는 `ID`·`CODE`·`NAME` |
| 거래처 수정 | `PATCH /api/suppliers/{id}` | 예: `{"status": "INACTIVE"}` |
| 창고 목록·수정 | `GET /api/warehouses`, `PATCH /api/warehouses/{id}` | |
| 위치 목록 | `GET /api/warehouses/{id}/locations` | |
| 위치 수정·삭제 | `PATCH`·`DELETE /api/storage-locations/{id}` | **쿼리 파라미터 `warehouseId`도 필요하다** |
| 카테고리 목록 | `GET /api/product-categories` | **`categoryGroup` 선택이 필수다** |
| 삭제 | 각 `DELETE` | 성공하면 본문 없이 `204` |

### 4-2. 입고 (A) — `1-입고`

4-1의 ① 거래처와, ⑥까지 마쳐 `ACTIVE`가 된 상품이 있어야 한다. 적치 시에는 상품과 보관 유형이 같고 여유 용량이 있는 활성 위치를 준비한다. 2026-12-22에 `1-입고`의 적치 경로 5개와 로컬 호출 결과를 확인했다.

**① 입고 요청 등록** `POST /api/inbound-orders`

```json
{
  "supplierId": 1,
  "expectedDate": "2026-12-23",
  "inboundLines": [
    {
      "productId": 1,
      "expectedQuantity": 100
    }
  ]
}
```

- `expectedDate`는 **오늘 또는 그 이후**여야 한다. 지난 날짜면 `400`이니 날짜를 바꾼다.
- 응답의 `inboundOrderId`와 `lines[].inboundLineId`를 적어 둔다.

**② 입고 검수** `POST /api/inbound-orders/{id}/inspection` — `id`는 `inboundOrderId`

```json
{
  "inspectionLines": [
    {
      "inboundLineId": 1,
      "lots": [{
        "receivedQuantity": 100,
        "manufactureDate": "2026-12-01T09:00:00",
        "expirationDate": "2027-06-01T09:00:00",
        "temperature": 20,
        "passQuantity": 100,
        "failQuantity": 0
      }]
    }
  ]
}
```

- 그 입고의 **모든 라인을 한 번에** 보내야 한다.
- `passQuantity + failQuantity`는 `receivedQuantity`와 같아야 한다.
- 불합격 수량이 있으면 `reason`(사유)을 적는다. 온도 이탈이나 소비기한 만료로 전량 불합격한 경우에는 기본 사유가 자동 입력된다.
- 냉장 상품은 `temperature` 0~10, 냉동 상품은 -18 이하여야 합격시킬 수 있다.

| 보낸 값 | 결과 상태 |
|---|---|
| 모든 라인 `failQuantity: 0` | `PASSED` |
| 모든 라인 `passQuantity: 0` | `FAILED` |
| 그 외 | `PARTIAL_PASSED` |

**③ 입고 확정** — `POST /api/inbound-orders/{id}/confirm`을 본문 없이 호출한다. 검수 때 생성한 LOT 중 합격 수량이 있는 LOT에만 적치 작업이 생긴다.

**④ 적치** — `GET /api/putaway-tasks`의 `orderId`에 입고 번호를 입력한다. 이후 경로의 `{id}`에는 응답에서 확인한 `taskId`를 사용한다.

1. `POST /api/putaway-tasks/{id}/start`로 시작한다.
2. `GET /api/putaway-tasks/{id}`에서 `remainingQuantity`를 확인한다.
3. `POST /api/putaway-tasks/{id}/complete`에 아래 예시를 보낸다. 위치 ID를 실제 값으로 바꾼다.

```json
{"storageLocationId":1,"quantity":40,"remainingQuantity":100}
```

4. 상세 조회에서 잔량 60개와 처리 이력을 확인하고, 나머지를 적치할 때는 `quantity`와 `remainingQuantity` 모두 60을 보낸다.
5. `GET /api/inventory/lots/{lotNumber}`에서 적치한 위치별 가용 수량을 확인한다. 보류·재개 절차는 [적치 API](../설계/API-명세.md#적치)를 참고한다.

### 4-3. 출고 (C) — `3-출고`

4-1의 ⑤ 상품이 있어야 하고, **할당은 실제 재고(입고 → 검수 → 적치로 만든 LOT 재고)로 동작한다.** 재고가 없는 상품의 출고 요청은 `WAITING_STOCK`이 되는 것이 정상이다. 출고 확정의 재고 차감만 아직 임시 구현이다. 할당 전에 `GET /api/outbound-orders/{id}/allocation-preview`로 어느 LOT에서 몇 개가 잡힐지 미리 볼 수 있고, `POST /api/outbound-orders/allocate-batch`로 여러 요청을 우선순위 순으로 한 번에 할당할 수 있다.

상태는 이렇게 흐른다.

```text
REQUESTED ─할당→ ALLOCATED ─피킹 시작→ PICKING ─피킹 완료→ INSPECTING ─검수 합격 후 확정→ SHIPPED
```

**① 출고처 등록** `POST /api/customers`

```json
{
  "code": "CUS-001",
  "name": "강남마트",
  "address": "서울시 강남구"
}
```

**② 출고 요청 등록** `POST /api/outbound-orders`

```json
{
  "requestedDate": "2026-12-18T10:00:00",
  "customerId": 1,
  "lines": [
    {
      "productId": 1,
      "requestedQuantity": 10
    }
  ]
}
```

`requestedDate`는 오늘부터 며칠 안의 날짜로 넣는다. 할당할 때 이 날짜 기준으로 LOT의 유통기한을 판정한다. 응답의 출고 요청 ID가 아래 `{id}`다.

**③ 재고 확인 (선택)** `GET /api/outbound-orders/{id}/stock-check`

**④ FEFO 할당** `POST /api/outbound-orders/{id}/allocate` — body 없음

- 전부 할당되면 `ALLOCATED`가 되고 **피킹 작업이 자동으로 생긴다.**
- 100개를 넘게 요청했다면 `WAITING_STOCK`이 되고 피킹 작업은 생기지 않는다.
- 결과는 `GET /api/outbound-orders/{id}/allocations`로 다시 볼 수 있다.

**⑤ 피킹 작업 ID 찾기** `GET /api/picking-tasks`

- `outboundOrderId`에 출고 요청 ID를 넣는다.
- `sort` 칸에 `string`이 들어 있으면 지우거나 `id`로 바꾼다.
- 응답에서 **피킹 작업 ID**와 **피킹 라인 ID**를 적어 둔다.

**⑥ 피킹 시작** `POST /api/picking-tasks/{id}/start` — `id`는 **피킹 작업 ID**, body 없음

- 리콜 중인 LOT가 할당되어 있으면 `409`다. 할당을 해제하고 다시 할당한다.
- 진행 중인 작업의 담당자는 관리자가 `GET /api/picking-tasks/assignees`에서 `id`를 골라 `PATCH /api/picking-tasks/{id}/assignee`에 `{"assigneeId": 7}`로 바꾼다.

**⑦ 피킹 완료** `POST /api/picking-tasks/{id}/complete`

```json
{
  "lines": [
    {
      "pickingLineId": 1,
      "quantity": 10
    }
  ]
}
```

할당 수량보다 적게 피킹하면 그 라인에 `"shortReason": "파손"`처럼 사유를 넣는다. 피킹 중 리콜된 LOT는 `quantity`를 0으로 하고 사유를 넣는다.

**⑧ 출고 검수** `POST /api/outbound-orders/{id}/inspection` — 여기부터 `id`는 다시 **출고 요청 ID**

```json
{
  "result": "PASSED"
}
```

`{"result": "FAILED", "reason": "포장 불량"}`으로 보내면 `PICKING`으로 되돌아가 ⑦부터 다시 한다.

**⑨ 출고 확정** `POST /api/outbound-orders/{id}/confirm` — body 없음

`SHIPPED`가 되면 끝이다. 같은 요청을 한 번 더 보내면 `409`다(출고 확정은 한 번만).

**그 밖의 API**

| 하고 싶은 것 | API | 참고 |
|---|---|---|
| 출고처 목록 | `GET /api/customers` | `sort`는 `id`·`name`·`code` |
| 출고 요청 목록 | `GET /api/outbound-orders` | `sort`는 `id`·`requestedDate`·`priority`, `from`·`to`는 `2026-12-01` 형식. `dueFilter`로 납기 초과(`OVERDUE`)·오늘(`TODAY`)·임박(`SOON`)만 볼 수 있다 |
| 출고 요청 상세 | `GET /api/outbound-orders/{id}` | 라인 ID 확인 |
| 요청 수량 수정 | `PATCH /api/outbound-orders/{id}/lines/{lineId}` | `{"requestedQuantity": 20}`. `REQUESTED`·`WAITING_STOCK`에서만 |
| 요청일·출고처 변경 | `PATCH /api/outbound-orders/{id}` | `{"requestedDate": "2026-12-28T09:00:00", "customerId": 2}`. 둘 다 선택이지만 하나는 보내야 한다. `REQUESTED`·`WAITING_STOCK`에서만 |
| 출고 요청 복사 | `POST /api/outbound-orders/{id}/copy` | 본문은 선택(`{"requestedDate": "..."}`). 같은 출고처·상품·수량으로 새 요청을 만든다 |
| 출고 요청 진행 이력 | `GET /api/outbound-orders/{id}/history` | 등록·할당·피킹·검수·확정·취소를 시각순으로 본다 |
| 출고 요청 취소 | `POST /api/outbound-orders/{id}/cancel` | `REQUESTED`·`WAITING_STOCK`에서만. 본문은 선택이고 `{"reason": "CUSTOMER_REQUEST", "memo": "..."}`로 사유를 남긴다. `OTHER`는 메모 필수 |
| 출고처 수정 | `PATCH /api/customers/{id}` | `{"name": "새 출고처", "address": "부산"}`. 코드는 바꿀 수 없다 |
| 출고처 사용 중지·재사용 | `POST /api/customers/{id}/deactivate`, `POST /api/customers/{id}/activate` | 중지하면 새 출고 요청에만 쓸 수 없다 |
| 할당 해제 | `POST /api/outbound-orders/{id}/release` | 피킹을 시작하기 전. 해제하면 `REQUESTED` |

### 4-4. 반품 (D) — `4-반품`

4-3을 ⑨까지 끝내서 **`SHIPPED`인 출고 요청**이 있어야 한다.

**① 반품 접수** `POST /api/returns`

```json
{
  "outboundOrderId": 1,
  "reason": "포장 파손",
  "lines": [
    {
      "productId": 1,
      "quantity": 2
    }
  ]
}
```

원출고에 있는 상품만, 원출고의 남은 수량까지만 접수된다.

**② 반품 검수** `POST /api/returns/{id}/inspection` — `id`는 ①의 반품 ID

```json
{
  "result": "RESTOCKABLE",
  "note": "외관 이상 없음"
}
```

`result`: `RESTOCKABLE`(재입고 가능), `QUARANTINE`(격리), `DISPOSE`(폐기), `REJECT`(반품 거절)

**③ 조회**

- `GET /api/returns` — `status`, `outboundOrderId`로 거를 수 있다.
- `GET /api/returns/{id}` — 상세와 상태 확인

### 4-5. 구독·결제 (D) — `6-구독`

| API | Swagger에서 |
|---|---|
| `GET /api/subscription-plans` | 바로 호출 가능. 요금제 ID 확인 |
| `GET /api/subscriptions/current` | 우리 조직의 현재 구독 조회 |
| `GET /api/payments` | 우리 조직의 결제 내역. `sort`의 `string`은 지운다 |
| `POST /api/subscriptions` | 관리자 전용. `{"planId": 1, "billingKey": "..."}` 형식이고 **포트원 테스트 채널에서 발급한 `billingKey`와 포트원 환경 변수가 필요하다.** 임의의 값으로는 성공하지 않는다 |
| `POST /api/payments/webhook` | 포트원 서버가 호출하는 API다. 서명 검증이 있어 Swagger에서는 테스트하지 않는다 |

결제 준비와 규칙은 [구독·결제](../기능/구독-결제.md)를 본다.

### 4-6. 게시판 (C) — `7-게시판`

다른 파트 데이터 없이 로그인만 하면 된다.

**공지사항** — 조회는 누구나, 작성·수정·삭제는 `ORG_ADMIN`만

`POST /api/notices`

```json
{
  "title": "12월 재고 실사 안내",
  "content": "12월 24일 오후 2시부터 실사를 진행합니다.",
  "pinned": true
}
```

| 하고 싶은 것 | API | 참고 |
|---|---|---|
| 목록 | `GET /api/notices` | `keyword` 검색, `sort`는 `id`·`createdAt` |
| 고정 공지 | `GET /api/notices/pinned` | |
| 상세 | `GET /api/notices/{id}` | |
| 수정 | `PATCH /api/notices/{id}` | `title`·`content`·`pinned` **셋 다** 보낸다 |
| 삭제 | `DELETE /api/notices/{id}` | |

**인수인계** — 작성은 누구나, 수정·삭제는 작성자 또는 `ORG_ADMIN`

`POST /api/handovers`

```json
{
  "category": "OUTBOUND",
  "title": "강남마트 오전 출고 건",
  "content": "피킹까지 완료, 검수 남음"
}
```

`category`: `INBOUND`, `INVENTORY`, `OUTBOUND`, `QUALITY`

공지와 인수인계는 ID를 같이 쓴다. 공지를 먼저 만들었다면 첫 인수인계 ID는 `2`이므로 응답의 `id`를 확인한다.

| 하고 싶은 것 | API | body |
|---|---|---|
| 목록 | `GET /api/handovers` | 없음. `category`·`status`·`writerId`·`keyword`로 검색 |
| 상세와 댓글 | `GET /api/handovers/{id}` | 없음 |
| 수정 | `PATCH /api/handovers/{id}` | `category`·`title`·`content` 셋 다 |
| 처리 상태 변경 | `PATCH /api/handovers/{id}/status` | `{"status": "DONE"}` (`OPEN` 또는 `DONE`) |
| 삭제 | `DELETE /api/handovers/{id}` | 없음 |
| 댓글 작성 | `POST /api/handovers/{id}/comments` | `{"content": "확인했습니다"}` |
| 댓글 삭제 | `DELETE /api/handovers/{id}/comments/{commentId}` | 없음 |

## 5. Swagger에 안 보이는 API

그룹은 파트 패키지 기준이라 `common` 패키지의 API는 어느 그룹에도 나오지 않는다.

| API | 호출 방법 |
|---|---|
| `GET /api/health` | 브라우저에서 `http://localhost:8080/api/health` |
| `GET /api/audit-logs` | 관리자 토큰이 필요하다. 아래처럼 호출한다 |

```powershell
Invoke-RestMethod http://localhost:8080/api/audit-logs -Headers @{ Authorization = "Bearer 여기에_토큰" } | ConvertTo-Json -Depth 5
```

## 6. 자주 막히는 상황

| 응답·증상 | 원인과 해결 |
|---|---|
| Swagger 페이지가 안 열림 | 프로필이 `local`인지 확인한다 |
| 앱이 시작하자마자 죽음 | `JWT_SECRET` 환경 변수, MySQL 실행 여부·포트를 확인한다 |
| `401 UNAUTHORIZED` | Authorize에 토큰을 안 넣었거나, 새로고침했거나, `Bearer`까지 붙여 넣었다 |
| `401 ACCESS_TOKEN_EXPIRED` | 30분이 지났다. 다시 로그인해 토큰을 바꾼다 |
| `401 LOGIN_FAILED` | 아이디 또는 비밀번호가 틀렸다 |
| `403 FORBIDDEN` | 지금 계정에 권한이 없다. 3-5의 권한 표를 본다. 직원의 권한을 확인하려면 `GET /api/users/me` |
| `400 VALIDATION_FAILED` | 응답의 `message`와 `errors`에 어느 값이 문제인지 나온다 |
| `400` + 정렬 관련 메시지 | `sort` 칸에 `string`이 남아 있다. 지우거나 허용된 값으로 바꾼다 |
| `404 NOT_FOUND` | 없는 ID이거나 **다른 조직의 데이터**다(다른 조직 것은 404로 숨긴다) |
| `409 CONFLICT` | 이미 있는 ID·코드 등 중복이다 |
| `409 INVALID_STATE` | 순서가 안 맞는다. 상세 조회로 현재 `status`를 확인한다 |

## 응답 형식

성공

```json
{
  "data": {},
  "message": "...",
  "timestamp": "..."
}
```

실패

```json
{
  "code": "INVALID_STATE",
  "message": "검수 중인 출고 요청만 확정할 수 있습니다.",
  "timestamp": "...",
  "errors": []
}
```

찾는 ID는 성공 응답의 `data` 안에 있다.
