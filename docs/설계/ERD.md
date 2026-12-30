# WMS ERD 및 엔터티 명세

전체 ERD와 파트별 ERD(계정·입고·재고·출고·반품품질·구독)를 함께 둔다. 한 파트만 볼 때는 [파트별 ERD](#파트별-erd)를 먼저 본다.

입고 담당자와 리뷰어는 일부 품목 미도착 시 수량·사유 저장 규칙을 [검수 API](API-명세.md#검수)와 함께 확인한다. 2026-12-29에 해당 컬럼을 MySQL에서 검증했다.

## 설계 원칙

- 상품의 기본 정보와 LOT별 재고를 분리한다.
- 재고는 상품·LOT·보관 위치 단위로 추적한다.
- 가용·할당·격리 수량을 분리한다.
- 모든 재고 수량 변경은 `InventoryTransaction`으로 기록한다.
- 입고 검수 합격과 적치 완료를 별도 상태로 관리한다.
- 업무 데이터는 조직 단위로 나눈다. 루트 엔터티(`Supplier`, `Product`, `Warehouse`, `InboundOrder`, `OutboundOrder`, `ReturnOrder`, `Stocktake`)에 `organization_id`를 두고, 하위 엔터티(상세·LOT·재고·작업 등)는 부모를 통해 조직을 따른다.
- 거래처·상품·창고 코드와 SKU는 조직 안에서만 유일하다(`organization_id` + 코드 복합 유일). 보관 위치 코드는 창고 안에서 유일하다(`warehouse_id` + `code`).

## Mermaid ERD (전체)

```mermaid
erDiagram
  User ||--o{ AuditLog : records
  User ||--o{ RefreshToken : holds
  Organization ||--o{ BoardPost : has
  User ||--o{ BoardPost : writes
  User ||--o{ BoardComment : writes
  BoardPost ||--o{ BoardComment : has
  Organization ||--o{ User : employs
  Organization ||--o{ Subscription : subscribes
  Organization ||--o{ BillingKey : registers
  Organization ||--o{ AuditLog : scopes
  Organization ||--o{ Supplier : owns
  Organization ||--o{ Product : owns
  Organization ||--o{ ProductCategory : owns
  ProductCategory |o--o{ Product : classifies
  Organization ||--o{ Warehouse : owns
  Organization ||--o{ InboundOrder : owns
  Organization ||--o{ OutboundOrder : owns
  Organization ||--o| OutboundSetting : configures
  Organization ||--o{ Customer : owns
  Customer ||--o{ OutboundOrder : receives
  Organization ||--o{ ReturnOrder : owns
  Organization ||--o{ Stocktake : owns
  SubscriptionPlan ||--o{ Subscription : defines
  BillingKey ||--o{ Subscription : pays
  Subscription ||--o{ Payment : charges
  Payment ||--o{ PaymentWebhookEvent : notified
  Role ||--o{ UserRole : grants
  User ||--o{ UserRole : has
  Supplier ||--o{ InboundOrder : requests
  Warehouse ||--o{ StorageLocation : contains
  Product ||--o{ InboundLine : received
  Product ||--o{ OutboundLine : shipped
  Product ||--o{ InventoryLot : identifies
  InboundOrder ||--|{ InboundLine : includes
  InboundLine ||--o{ ReceivingInspection : inspected
  User ||--o{ ReceivingInspection : inspects
  ReceivingInspection |o--o| InventoryLot : creates
  InboundOrder ||--o{ PutawayTask : creates
  InventoryLot ||--o{ PutawayTask : identifies
  User |o--o{ PutawayTask : assigned
  User |o--o{ PutawayTask : holds
  PutawayTask ||--o{ PutawayLine : includes
  User ||--o{ PutawayLine : processes
  StorageLocation ||--o{ PutawayLine : target
  InventoryLot ||--o{ InventoryBalance : stocked
  StorageLocation ||--o{ InventoryBalance : stores
  InventoryBalance ||--o{ InventoryTransaction : changes
  User ||--o{ InventoryTransaction : records
  InventoryLot ||--o{ InventoryMovement : moves
  StorageLocation ||--o{ InventoryMovement : source
  StorageLocation ||--o{ InventoryMovement : destination
  User ||--o{ InventoryMovement : requests
  User |o--o{ InventoryMovement : starts
  User |o--o{ InventoryMovement : completes
  User |o--o{ InventoryMovement : cancels
  Warehouse ||--o{ Stocktake : schedules
  Stocktake ||--|{ StocktakeLine : includes
  InventoryBalance ||--o{ StocktakeLine : counted
  StocktakeLine ||--o{ InventoryAdjustment : may_create
  User ||--o{ InventoryAdjustment : approves
  OutboundOrder ||--|{ OutboundLine : includes
  OutboundOrder ||--o{ Allocation : reserves
  OutboundLine ||--o{ Allocation : allocated_for
  InventoryLot ||--o{ Allocation : allocated
  InventoryBalance ||--o{ Allocation : reserved_from
  OutboundOrder ||--o| PickingTask : creates
  PickingWave |o--o{ PickingTask : groups
  PickingTask ||--|{ PickingLine : includes
  Allocation ||--o{ PickingLine : fulfills
  OutboundOrder ||--o{ ShippingInspection : inspected
  ReturnOrder ||--|{ ReturnLine : includes
  ReturnOrder ||--o{ ReturnInspection : inspected
  ReturnOrder |o--o{ QualityHold : may_hold
  InboundOrder |o--o{ QualityHold : may_hold
  User |o--o{ QualityHold : records
  User ||--o{ ReturnToSupplier : processes
  InventoryLot ||--o{ QualityHold : held
  InboundOrder ||--o{ ReturnToSupplier : may_return
  QualityHold ||--o{ ReturnToSupplier : released_by
  ReturnOrder ||--o{ DisposalRecord : may_dispose
  User ||--o{ DisposalRecord : approves
  ReturnOrder ||--o{ ReturnProcessingRequest : records
  InventoryBalance ||--o{ InventoryDisposalRequest : requests
  User |o--o{ InventoryDisposalRequest : requests
  User |o--o{ InventoryDisposalRequest : decides
  User ||--o{ ReturnProcessingRequest : processes

  User {
    bigint id PK
    bigint organization_id FK
    string login_id UK
    string password
    int failed_login_count
    timestamp login_locked_until
    string name
    string status
  }
  Organization {
    bigint id PK
    string name
    string status
  }
  SubscriptionPlan {
    bigint id PK
    string code UK
    string name
    decimal monthly_price
    string currency
    string status
  }
  Subscription {
    bigint id PK
    bigint organization_id FK
    bigint plan_id FK
    bigint billing_key_id FK
    string status
    datetime current_period_start
    datetime current_period_end
    datetime next_billing_at
    datetime cancel_requested_at
    int retry_count
    datetime last_business_mutation_at "nullable, 마지막 업무 변경 시각"
  }
  BillingKey {
    bigint id PK
    bigint organization_id FK
    string portone_billing_key
    string method_label
    string status
  }
  Payment {
    bigint id PK
    bigint subscription_id FK
    string payment_id UK
    decimal amount
    decimal refunded_amount
    string status
    string failure_reason
    datetime paid_at
    datetime refunded_at
    string refund_reason "nullable, 환불 사유"
    bigint refund_requested_by FK "nullable, User"
    datetime refund_requested_at "nullable"
  }
  PaymentWebhookEvent {
    bigint id PK
    string event_id UK
    string event_type
    string payment_id
    datetime processed_at
  }
  Role {
    bigint id PK
    string role_code UK
  }
  UserRole {
    bigint id PK
    bigint user_id FK
    bigint role_id FK
  }
  BoardPost {
    bigint id PK
    bigint organization_id FK
    bigint writer_id FK
    string post_type
    string category
    string status
    boolean pinned
    string title
    text content
    datetime created_at
    datetime updated_at
  }
  BoardComment {
    bigint id PK
    bigint post_id FK
    bigint writer_id FK
    string content
    datetime created_at
  }
  RefreshToken {
    bigint id PK
    bigint user_id FK
    string token UK
    timestamp expired_at
  }
  AuditLog {
    bigint id PK
    bigint organization_id FK
    bigint user_id FK
    string action
    string target_type
    bigint target_id
    string change_summary
    datetime created_at
  }
  Supplier {
    bigint id PK
    bigint organization_id FK
    string code
    string name
    string status
  }
  Product {
    bigint id PK
    bigint organization_id FK
    string sku
    string name
    string storage_type
    string status
    int imminent_days
    int min_shippable_days
    string category_group
    bigint product_category_id FK
  }
  ProductCategory {
    bigint id PK
    bigint organization_id FK
    string category_group
    string name
  }
  Warehouse {
    bigint id PK
    bigint organization_id FK
    string code
    string name
    string status
  }
  StorageLocation {
    bigint id PK
    bigint warehouse_id FK
    string code
    string storage_type
    int capacity
    int used_capacity
    string status
  }
  InboundOrder {
    bigint id PK
    bigint organization_id FK
    bigint supplier_id FK
    string status
    date expected_date
    datetime created_at
  }
  InboundLine {
    bigint id PK
    bigint inbound_order_id FK
    bigint product_id FK
    int expected_quantity
    int received_quantity
    varchar(1000) missing_reason "미도착 사유, NULL 허용"
  }
  ReceivingInspection {
    bigint id PK
    bigint inbound_line_id FK
    bigint inspector FK
    datetime inspected_at
    int received_quantity
    int pass_quantity
    int fail_quantity
    string result
    string reason
    decimal temperature
    datetime manufacture_date
    datetime expiration_date
    bigint inventory_lot_id FK, UK
  }
  PutawayTask {
    bigint id PK
    bigint inbound_order_id FK
    bigint inventory_lot_id FK
    bigint assignee_id FK
    string status
    int planned_quantity
    int remaining_quantity
    string hold_reason
    bigint held_by FK
    datetime created_at
    datetime started_at
    datetime completed_at
    datetime held_at
  }
  PutawayLine {
    bigint id PK
    bigint task_id FK
    bigint location_id FK
    bigint processor_id FK
    int quantity
    int remaining_quantity
    datetime created_at
  }
  InventoryLot {
    bigint id PK
    bigint product_id FK
    string lot_number
    date manufactured_date
    date expiration_date
  }
  InventoryBalance {
    bigint id PK
    bigint inventory_lot_id FK
    bigint storage_location_id FK
    int available_quantity
    int allocated_quantity
    int quarantined_quantity
    bigint version
  }
  InventoryTransaction {
    bigint id PK
    bigint inventory_balance_id FK
    string type
    int available_delta
    int allocated_delta
    int quarantined_delta
    string reference_type
    bigint reference_id
    bigint created_by FK
    datetime created_at
  }
  InventoryMovement {
    bigint id PK
    bigint inventory_lot_id FK
    bigint from_location_id FK
    bigint to_location_id FK
    int quantity
    string reason
    string status
    string cancel_reason
    bigint requested_by FK
    bigint started_by FK
    bigint completed_by FK
    bigint cancelled_by FK
    datetime requested_at
    datetime started_at
    datetime completed_at
    datetime cancelled_at
  }
  Stocktake {
    bigint id PK
    bigint organization_id FK
    bigint warehouse_id FK
    string status
    datetime started_at
    datetime completed_at
  }
  StocktakeLine {
    bigint id PK
    bigint stocktake_id FK
    bigint inventory_balance_id FK
    int system_quantity
    int counted_quantity
    int adjusted_quantity
    bigint balance_version
    bigint expected_balance_version
  }
  InventoryAdjustment {
    bigint id PK
    bigint stocktake_line_id FK
    int quantity_delta
    string reason_type
    string reason
    bigint approver_id FK
    string request_id UK
  }
  OutboundOrder {
    bigint id PK
    bigint organization_id FK
    bigint customer_id FK
    string status
    datetime requested_date
    datetime shipped_at "nullable, 확정 전 NULL (#10)"
    string shipped_customer_name "nullable, 확정 때 출고처 이름"
    string shipped_customer_address "nullable, 확정 때 출고처 주소"
    string cancel_reason "nullable, 취소 사유 (#8)"
    string cancel_memo "nullable, 취소 메모 500자 (#8)"
    boolean same_day_target "당일 대상 여부 (#9)"
    string priority "HIGH·NORMAL·LOW, 기본 NORMAL (#9)"
  }
  Customer {
    bigint id PK
    bigint organization_id FK
    string code
    string name
    string address
    boolean active
  }
  OutboundLine {
    bigint id PK
    bigint outbound_order_id FK
    bigint product_id FK
    int requested_quantity
  }
  Allocation {
    bigint id PK
    bigint outbound_order_id FK
    bigint outbound_line_id FK
    bigint inventory_balance_id FK
    bigint inventory_lot_id FK
    int quantity
    string status
    datetime created_at
  }
  PickingTask {
    bigint id PK
    bigint outbound_order_id FK
    bigint assignee_id FK
    bigint picking_wave_id FK "묶음이 없으면 NULL"
    string status
  }
  PickingWave {
    bigint id PK
    bigint organization_id FK
    bigint assignee_id FK
    string status
    datetime created_at
    datetime started_at
    datetime completed_at
  }
  PickingLine {
    bigint id PK
    bigint picking_task_id FK
    bigint allocation_id FK
    int quantity
    string short_reason
  }
  OutboundSetting {
    bigint id PK
    bigint organization_id FK "unique"
    time cutoff_time "당일 출고 마감 시각 (#9)"
    datetime updated_at
    bigint updated_by
  }
  ShippingInspection {
    bigint id PK
    bigint outbound_order_id FK
    string result
    string reason
    datetime inspected_at "nullable, 컬럼 추가 전 이력은 null"
  }
  ReturnOrder {
    bigint id PK
    bigint organization_id FK
    bigint outbound_order_id FK
    string status
    string reason
  }
  ReturnLine {
    bigint id PK
    bigint return_order_id FK
    bigint product_id FK
    int quantity
  }
  ReturnInspection {
    bigint id PK
    bigint return_order_id FK
    string result
  }
  QualityHold {
    bigint id PK
    string source_type
    bigint inbound_order_id FK
    bigint return_order_id FK
    bigint inventory_lot_id FK
    int quantity
    int remaining_quantity
    string reason
    string status
    bigint processor FK
    datetime created_at
  }
  ReturnToSupplier {
    bigint id PK
    bigint inbound_order_id FK
    bigint quality_hold_id FK
    int return_quantity
    string reason
    bigint processor FK
    datetime processed_at
  }
  DisposalRecord {
    bigint id PK
    bigint return_order_id FK
    int quantity
    string reason
    bigint approver_id FK
    datetime approved_at
  }
  ReturnProcessingRequest {
    bigint id PK
    bigint return_order_id FK
    string request_key
    string processing_type
    bigint processed_by FK
    datetime created_at
  }
  InventoryDisposalRequest {
    bigint id PK
    bigint inventory_balance_id FK
    string request_source
    string request_key UK
    int requested_quantity
    int disposed_quantity
    string reason
    string status
    bigint requested_by FK
    bigint decided_by FK
    string rejection_reason
    datetime requested_at
    datetime decided_at
    datetime completed_at
    bigint version
  }
```

## 파트별 ERD

전체 ERD는 관계가 많아 한 번에 읽기 어렵다. 아래는 담당 파트 기준으로 나눈 부분 ERD이며, 컬럼 상세는 위 전체 ERD가 기준이다. 다른 파트 엔터티는 관계를 보여 주려고 PK만 적은 참조 박스로 둔다. 파트 경계는 [작업 분배](../프로젝트/작업-분배.md), 코드 위치는 [코드 컨벤션](코드-컨벤션.md)을 따른다.

| 파트 | 담당 | 패키지 | 소유 엔터티 |
|---|---|---|---|
| 계정·감사 | A·D | `account`, `common` | Organization, User, Role, UserRole, RefreshToken, AuditLog |
| 입고 | A | `inbound` | InboundOrder, InboundLine, ReceivingInspection, PutawayTask, PutawayLine. 거래처는 `inventory.domain.supplier.Supplier` 참조 |
| 재고·창고 | B | `inventory` | Product, Warehouse, StorageLocation, InventoryLot, InventoryBalance, InventoryTransaction, InventoryMovement, Stocktake, StocktakeLine, InventoryAdjustment |
| 출고 | C | `outbound` | OutboundOrder, OutboundLine, Allocation, PickingTask, PickingWave, PickingLine, ShippingInspection, OutboundSetting |
| 반품·품질 | D | `returnquality` | ReturnOrder, ReturnLine, ReturnInspection, QualityHold, ReturnToSupplier, DisposalRecord, ReturnProcessingRequest |
| 구독·결제 | D | `subscription` | SubscriptionPlan, Subscription, BillingKey, Payment, PaymentWebhookEvent |
| 게시판 | C | `board` | BoardPost, BoardComment |

### 계정·감사 ERD

사용자는 `user_tb.organization_id`로 한 조직에 소속되며 `user_role_tb`를 통해 여러 역할을 가질 수 있다. 사용자 한 명은 로그인 세션별로 여러 `RefreshToken`을 가질 수 있다. 계정 영역은 2026-12-24에 확인했다.

```mermaid
erDiagram
  Organization ||--o{ User : employs
  User ||--o{ UserRole : has
  Role ||--o{ UserRole : grants
  User ||--o{ RefreshToken : holds
  Organization ||--o{ AuditLog : scopes
  User ||--o{ AuditLog : records

  Organization {
    bigint id PK
    string name
    string status
  }
  User {
    bigint id PK
    bigint organization_id FK
    string login_id UK
    string password
    int failed_login_count
    timestamp login_locked_until
    string name
    string status
  }
  Role {
    bigint id PK
    string role_code UK
  }
  UserRole {
    bigint id PK
    bigint user_id FK
    bigint role_id FK
  }
  RefreshToken {
    bigint id PK
    bigint user_id FK
    string token UK
    timestamp expired_at
  }
  AuditLog {
    bigint id PK
    bigint organization_id FK
    bigint user_id FK
    string action
    string target_type
    bigint target_id
    string change_summary
    datetime created_at
  }
```

- `organization_tb`와 `user_tb`의 신규 행은 `ACTIVE`로 생성한다. 조직 가입 시 조직, 최초 관리자 계정, 관리자 계정과 `ORG_ADMIN`을 연결하는 `user_role_tb` 행을 한 트랜잭션에서 생성한다.
- `user_tb.organization_id`는 필수 외래 키다. `login_id`는 최대 255자이고 전체 조직에서 유일하다. #66 1단계에서 조직 관리자가 직원을 생성하면 관리자 JWT의 조직 ID를 `organization_id`에 적용한다.
- [로그인 제한 마이그레이션](../../src/main/resources/db/migration/V20261224_2__add_user_login_limits.sql)은 `user_tb`에 연속 실패 횟수 `failed_login_count`(필수, 기본 0)와 잠금 만료 시각 `login_locked_until`(`timestamp(6)`, 기본 NULL)을 추가한다.
- 로그인과 역할 변경·계정 비활성화 시의 관리자 비밀번호 확인은 같은 두 열을 사용한다. 서버는 비밀번호를 입력한 계정의 행을 잠그고 실패 횟수를 갱신한다. 직원의 권한을 변경할 때는 로그인한 관리자에게 실패를 기록한다.
- 연속 5회 실패하면 5번째 실패 시각부터 15분간 로그인과 관리자 비밀번호 확인을 제한한다. 잠금 중 재시도는 만료 시각을 연장하지 않으며 계정의 활성 상태도 유지한다. 로그인 또는 관리자 재확인을 거친 변경에 성공하면 횟수는 0, 잠금 만료 시각은 `NULL`로 초기화한다. 만료 후 첫 실패는 1회로 기록한다.
- `role_tb.role_code`는 유일한 문자열 코드이며 애플리케이션 시작 시 정의된 역할 코드를 초기화한다. `user_role_tb`는 `user_id`와 `role_id`를 필수 외래 키로 두고 두 컬럼의 조합을 유일하게 유지한다.
- access 토큰은 JWT로 발급하고 DB에 저장하지 않는다. [계정 마이그레이션](../../src/main/resources/db/migration/V20261224_1__add_refresh_token.sql)은 `refresh_token_tb`에 자동 증가 PK `id`, 필수 FK `user_id` → `user_tb.id`, 유일한 UUID `token`(`varchar(36)`, 대소문자 구분), 만료 시각 `expired_at`(`timestamp(6)`)을 둔다. 모든 컬럼은 필수이며 사용자별 폐기를 위해 `user_id`에 인덱스를 둔다.
- 로그인·재발급·비활성화는 같은 사용자 행을 먼저 잠근다. 재발급은 토큰 행을 잠가 유효성을 다시 확인하고 기존 만료 시각을 유지한 채 토큰을 교체한다. 로그아웃은 해당 토큰만, 계정 비활성화는 해당 사용자의 모든 토큰을 삭제한다. 상태·역할 변경은 조직 행을 잠근 후 마지막 활성 관리자를 보호한다. [API 명세](API-명세.md#사용자권한)

### 입고 ERD

입고 개발자와 리뷰어를 위한 #2·#3·#27 구현 기준이다(2026-12-29 확인). 검수 시 LOT와 불합격 격리를 생성하고 별도 요청으로 합격분만 확정한다. 요청과 응답 예시는 [입고·검수 API](API-명세.md#입고검수)와 [적치 API](API-명세.md#적치)를 참고한다.

| 테이블 | 관계와 수량 규칙 |
|---|---|
| `inbound_order_tb` | 조직·거래처별 입고 요청이다. 예정일은 `DATE`, 등록 시각은 `DATETIME(6)`이다. |
| `inbound_line_tb` | 품목별 예정 수량과 실입고 수량을 저장한다. 검수 저장 전에는 `received_quantity`와 `missing_reason`이 모두 `NULL`이다. 도착 품목은 LOT 실수량 합계와 사유 `NULL`, 미도착 품목은 실수량 `0`과 필수 사유를 기록한다. |
| `receiving_inspection_tb` | `inbound_line_id`로 상세항목을, `inspector`로 검수자를 참조한다. 주문별 검수는 한 번만 허용하며 상세항목 하나에 LOT별로 여러 검수 행을 저장한다. |
| `inventory_lot_tb` | 상품과 LOT 번호의 조합이 유일하다. 검수 저장 후 검수 ID로 LOT 번호를 만들고 같은 트랜잭션에서 검수의 `inventory_lot_id`에 연결한다. 제조일·소비기한은 날짜만 사용한다. |
| `quality_hold_tb` | 입고 불합격 LOT당 한 행을 생성한다. `(inbound_order_id, inventory_lot_id)`는 유일하다. `processor`는 입고 검수자이며 공용 테이블에서는 NULL을 허용한다. |
| `return_to_supplier_tb` | 반송 확정 요청마다 한 행을 저장한다. `processor`는 실제 반송 직원이며 필수다. `processed_at`은 생성 시 기록한다. |
| `putaway_task_tb` | 입고 확정 시 `pass_quantity > 0`인 검수마다 작업 하나를 만든다. `(inbound_order_id, inventory_lot_id)`는 유일하다. `planned_quantity`는 최초 합격 수량이며 `remaining_quantity`는 0부터 예정 수량까지다. 잔량이 0인 경우에만 완료 상태가 된다. |
| `putaway_line_tb` | 적치에 성공할 때마다 한 행을 남긴다. `task_id`로 LOT와 주문을 찾고 `location_id`는 `storage_location.id`를 참조한다. `quantity`는 이번 수량, `remaining_quantity`는 처리 직후 잔량, `processor_id`는 실제 처리자다. |

한 주문에 도착한 품목이 하나 이상 있어야 검수를 저장할 수 있다. 미도착 품목은 `inbound_line_tb`에만 수량 0과 사유를 남긴다. 해당 품목에는 검수 행, LOT, 격리, 적치 작업이 생기지 않는다. 주문 판정은 도착한 LOT만 집계한다.

도착한 LOT의 검수 수량은 `received_quantity = pass_quantity + fail_quantity`를 만족한다. LOT별 실입고 수량은 양수이고 합격·불합격 수량은 각각 0 이상이다. 전량 불합격도 LOT를 생성한다. 부분 합격 LOT에서는 불합격 수량만 격리한다. 각 위치에 적치한 수량만 즉시 가용 재고가 된다.

작업별 누적 완료 수량은 `planned_quantity - remaining_quantity`로 계산하며 해당 작업의 상세 `quantity` 합과 같다. 작업 시작 전에는 담당자가 없고 첫 적치 전에는 상세가 없다. `assignee_id`는 최근 시작·재개한 사용자다. `held_by`, `hold_reason`, `held_at`은 최근 보류 기록이며 재개 후에도 유지한다.

**상품 논리 삭제 판정 경로**

상품 삭제와 입고 등록·품목 추가는 같은 조직의 상품 행을 잠근다. 입고에서 한 번에 여러 상품을 조회할 때는 상품 ID 오름차순으로 조회한다. 아래는 기존 관계를 따라 삭제 가능 여부를 판정하는 경로다. 이번 변경은 기존 테이블과 외래 키를 그대로 사용한다.

```mermaid
erDiagram
  Product ||--o{ InboundLine : product_id
  InboundOrder ||--|{ InboundLine : inbound_order_id
  Product ||--o{ InventoryLot : product_id
  InventoryLot ||--o{ QualityHold : inventory_lot_id
  InventoryLot ||--o{ InventoryBalance : inventory_lot_id
```

| 검사 경로 | 상품 삭제를 막는 조건 |
|---|---|
| 상품 → 입고 상세 → 입고 요청 | 주문이 `REQUESTED`, `INSPECTING`, `PASSED`, `PARTIAL_PASSED`, `PUTAWAY_PENDING` 중 하나다. 품목별 수량과 무관하게 주문 상태로 확인한다. |
| 상품 → LOT → 격리 | `HELD`이고 `remaining_quantity > 0`인 행이 있다. 전량 불합격 시에도 반송이 끝날 때까지 남는다. |
| 상품 → LOT → 위치 재고 | 가용·할당·격리 중 하나라도 양수인 행이 있다. 적치가 끝나도 재고가 남으면 삭제를 거부한다. |

검수 시작과 결과 저장 시에는 입고 상세에서 참조한 상품의 `status`를 다시 확인한다. 기존 `DELETED` 상품이 있으면 상태 변경과 검수·LOT 생성을 중단한다. [MySQL 검증 결과](../테스트/수동/A-입고-사용자.md#입고-진행-중-상품-삭제)

`V20261222_2__add_putaway_task_and_line.sql`은 기존 `PUTAWAY_PENDING` 주문 중 합격 수량이 있는 LOT만 대기 작업으로 이관한다. 이관 시점에 작업 생성 시각을 기록하며 위치 재고와 거래는 생성하지 않는다.

```mermaid
erDiagram
  Organization ||--o{ Supplier : owns
  Organization ||--o{ InboundOrder : owns
  Supplier ||--o{ InboundOrder : requests
  InboundOrder ||--|{ InboundLine : includes
  Product ||--o{ InboundLine : received
  Product ||--o{ InventoryLot : identifies
  InboundLine ||--o{ ReceivingInspection : inspected
  User ||--o{ ReceivingInspection : inspects
  ReceivingInspection |o--o| InventoryLot : creates
  InboundOrder ||--o{ PutawayTask : creates
  InventoryLot ||--o{ PutawayTask : identifies
  User |o--o{ PutawayTask : assigned
  User |o--o{ PutawayTask : holds
  PutawayTask ||--o{ PutawayLine : includes
  User ||--o{ PutawayLine : processes
  StorageLocation ||--o{ PutawayLine : target
  InboundOrder |o--o{ QualityHold : may_hold
  User |o--o{ QualityHold : records
  User ||--o{ ReturnToSupplier : processes
  InventoryLot ||--o{ QualityHold : held
  QualityHold ||--o{ ReturnToSupplier : released_by
  InboundOrder ||--o{ ReturnToSupplier : may_return

  Supplier {
    bigint id PK
    bigint organization_id FK
    string code
    string name
    string status
  }
  InboundOrder {
    bigint id PK
    bigint organization_id FK
    bigint supplier_id FK
    string status
    date expected_date
    datetime created_at
  }
  InboundLine {
    bigint id PK
    bigint inbound_order_id FK
    bigint product_id FK
    int expected_quantity
    int received_quantity
    varchar(1000) missing_reason "미도착 사유, NULL 허용"
  }
  ReceivingInspection {
    bigint id PK
    bigint inbound_line_id FK
    bigint inspector FK
    datetime inspected_at
    int received_quantity
    int pass_quantity
    int fail_quantity
    string result
    string reason
    decimal temperature
    datetime manufacture_date
    datetime expiration_date
    bigint inventory_lot_id FK, UK
  }
  PutawayTask {
    bigint id PK
    bigint inbound_order_id FK
    bigint inventory_lot_id FK
    bigint assignee_id FK
    string status
    int planned_quantity
    int remaining_quantity
    string hold_reason
    bigint held_by FK
    datetime created_at
    datetime started_at
    datetime completed_at
    datetime held_at
  }
  PutawayLine {
    bigint id PK
    bigint task_id FK
    bigint location_id FK
    bigint processor_id FK
    int quantity
    int remaining_quantity
    datetime created_at
  }
  Product {
    bigint id PK
  }
  InventoryLot {
    bigint id PK
    bigint product_id FK
    string lot_number
    date manufactured_date
    date expiration_date
  }
  StorageLocation {
    bigint id PK
  }
  QualityHold {
    bigint id PK
    string source_type
    bigint inbound_order_id FK
    bigint return_order_id FK
    bigint inventory_lot_id FK
    int quantity
    int remaining_quantity
    string reason
    string status
    bigint processor FK
    datetime created_at
  }
  ReturnToSupplier {
    bigint id PK
    bigint inbound_order_id FK
    bigint quality_hold_id FK
    int return_quantity
    string reason
    bigint processor FK
    datetime processed_at
  }
  Organization {
    bigint id PK
  }
```

### 재고·창고 ERD

재고는 상품·LOT·보관 위치 단위의 `InventoryBalance`로 추적한다. 수량이 바뀔 때마다 `InventoryTransaction`을 남긴다.

| 테이블 | 저장 기준 (#5) |
|---|---|
| `product` | `imminent_days`는 기본 7일, `min_shippable_days`는 기본 1일이다. 두 컬럼 모두 필수이며 0 이상이다. |
| `inventory_lot_tb` | `(product_id, lot_number)` 조합이 유일하다. 동일 LOT를 여러 위치에 나누어 적치할 수 있다. |
| `storage_location` | `capacity`는 최대 수량, `used_capacity`는 위치에서 사용 중인 수량이다. 적치 시 상품 한 단위당 사용량을 1씩 늘린다. |
| `inventory_balance_tb` | `(inventory_lot_id, storage_location_id)` 조합이 유일하다. 가용·할당·격리 수량은 각각 기본 0이며 음수를 허용하지 않는다. 합계는 조회 시 계산한다. `version`은 낙관적 락에 사용한다. |
| `inventory_transaction_tb` | `inventory_balance_id`로 LOT와 위치를 식별한다. 상태별 증감량, 거래 유형, 참조 업무 종류·ID, 처리자(`created_by` → `user_tb.id`)와 처리 시각을 기록한다. |

**상품·보관 위치 삭제 기준 (#161)**

- 상품은 `inventory_lot_tb.product_id`를 통해 연결된 모든 재고를, 보관 위치는 `inventory_balance_tb.storage_location_id`로 연결된 모든 재고를 확인한다.
- 삭제 대상 행을 잠근 뒤 가용·할당·격리 수량 중 하나라도 양수인 재고 행이 있는지 잠금 조회한다. 상품은 [입고 ERD](#입고-erd)의 진행 중 입고와 미처리 격리 잔량도 확인한다. 모든 차단 조건이 해소되면 `DELETED`로 변경한다. 수량이 모두 0인 재고 행은 유지한다.

**실사·조정 저장 기준 (#7, #161)**

| 테이블 | 저장 기준 |
|---|---|
| `stocktake_tb` | 조직과 창고별 실사 작업이다. 등록 시 `started_at`을 기록하고 실측 수량을 모두 입력해 완료하면 `completed_at`을 기록한다. |
| `stocktake_line_tb` | `(stocktake_id, inventory_balance_id)` 조합이 유일하다. `system_quantity`는 실사 시작 당시 가용·할당·격리 수량의 합이다. `counted_quantity`는 미입력 시 NULL이며 두 수량 모두 음수를 허용하지 않는다. `adjusted_quantity`는 승인한 증감량의 누계이며 기본값은 0이다. |
| `inventory_adjustment_tb` | 실사 상세 한 건에 여러 부분 승인을 기록할 수 있다. `quantity_delta`는 0이 아닌 증감량이다. 사유 유형, 상세 사유(최대 255자), 승인자(`approver_id` → `user_tb.id`), 요청 ID가 필수다. `request_id`는 테이블 전체에서 유일한 VARCHAR(36)이다. 신규 요청은 UUID를 사용하며 기존 행은 `legacy-<id>`로 채운다. |

1. 실사 시작 시 재고의 `version`을 `balance_version`과 `expected_balance_version`에 복사한다. 최초 버전은 보존하고, 부분 승인 후에는 갱신된 재고 버전을 다음 승인에 사용할 `expected_balance_version`에 저장한다. 실사 완료 또는 승인 시 기대 버전과 실제 버전이 다르면 처리를 중단한다.
2. 승인 시 실사 작업 → 실사 상세 → 보관 위치 → 상품(증가 시) → 재고 순서로 잠근다. 남은 조정량은 `counted_quantity - system_quantity - adjusted_quantity`다. 가용 수량과 위치 사용량에 같은 증감량을 적용하고 할당·격리 수량은 유지한다.
3. 승인 기록, 재고와 위치 변경, 실사 상태, 거래 이력과 감사 로그를 한 트랜잭션에서 처리한다. 거래 유형은 `ADJUSTMENT`이며 `reference_type`은 `INVENTORY_ADJUSTMENT`, `reference_id`는 승인 기록 ID다. 감사 로그의 `target_id`도 같은 ID를 가리킨다.
4. 취소와 승인은 같은 실사 작업 행을 먼저 잠근다. 취소 시 해당 실사의 모든 상세에 연결된 조정 승인 이력을 잠금 조회한다. 한 건이라도 있으면 취소할 수 없다. 취소 시 `stocktake_tb.status`만 변경하고 `STOCKTAKE_CANCELLED` 감사 로그에 실사 ID를 기록한다. `completed_at`은 기존 값 또는 NULL을 유지한다.

**적치 완료 시 재고 반영 (#5·#27)**

1. `InventoryChangeService.putaway()`는 양수인 수량과 적치 상세 ID를 받고 처리자·LOT의 상품·보관 위치의 창고가 같은 조직인지 확인한다. 창고와 위치가 모두 `ACTIVE`이고 상품과 위치의 보관 유형이 일치해야 한다.
2. 보관 위치를 먼저 잠그고 남은 용량을 확인한다. 사용량을 늘린 뒤 LOT·위치별 재고를 잠금 조회한다. 두 조회 모두 비관적 쓰기 락을 사용한다. 재고 행이 없으면 생성하고, 있으면 같은 행의 가용 수량을 늘린다.
3. 적치 수량이 30개이면 `PUTAWAY` 이력의 가용·할당·격리 증감량은 각각 `+30`, `0`, `0`이다. `reference_type`은 `PUTAWAY_LINE`, `reference_id`는 적치 상세 ID다. 위치 사용량·재고·이력은 한 트랜잭션에서 반영한다.

**적치 동시성 처리** — 완료 요청은 해당 조직의 주문과 그 주문의 작업들을 순서대로 잠근 뒤 진행 상태와 요청 직전 잔량을 확인한다. 작업 차감, 상세 저장, 위치 사용량 증가, 재고와 거래 기록, 마지막 작업의 주문 완료가 한 트랜잭션에서 처리된다. 재고 잔량 조회와 잠금은 `InventoryChangeService`가 담당한다. 동일한 요청이 다시 들어오면 완료 상태 또는 잔량 불일치로 차단한다.

**출고 할당 시 재고 반영 (#6)**

1. 후보 재고는 `inventory_balance_tb`에서 가용 수량이 양수인 행의 id를 먼저 읽고, 기본 키로 한 행씩 잠근 뒤 가용 수량을 다시 확인한다. 할당·해제·출고 확정은 모두 상품 id, 재고 id 오름차순으로 잠근다. 출고 확정은 보관 위치 사용량도 바꾸므로 재고를 잠그기 전에 실출고 라인의 보관 위치를 ID 오름차순으로 먼저 잠근다(적치·재고 이동·실사 조정과 같은 "보관 위치 → 재고" 순서). 유통기한순 정렬은 잠금 순서와 별개로 `FefoAllocator`가 한다.
2. 할당은 가용 수량을 줄이고 할당 수량을 같은 양만큼 늘린다. 해제는 반대다. 이때 `ALLOCATION`·`RELEASE` 이력의 `reference_type`은 `OUTBOUND_ORDER`, `reference_id`는 출고 요청 ID다. 수량 변경과 이력은 한 트랜잭션에서 반영하며, 이력이 없는 수량 변경은 없다.
3. `allocated_quantity`는 `InventoryBalance`의 `allocate`·`releaseAllocation`·`decreaseAllocated`로만 바꾼다. 서비스가 필드를 직접 바꾸지 않는다.

**출고 가능 수량 기준 (#6)**

- 출고 가능 수량은 출고 요청일(`requested_date`의 날짜) 기준으로 유통기한까지 남은 일수가 상품의 `min_shippable_days` 이상인 LOT의 가용 수량 합이다. 리콜 중인 LOT는 제외한다.
- `min_shippable_days`가 0이면 유통기한 당일 출고를 허용하고, 유통기한이 요청일보다 이르면(만료) 제외한다. 기본값은 1이며 상품별로 설정한다. 기준은 최소 잔여 일수만 쓰고 최소 잔여 비율은 적용하지 않는다.
- 격리 수량과 할당 수량은 `available_quantity`와 별도 컬럼이므로 출고 가능 수량에 포함되지 않는다. 가용 수량을 격리로 옮기는 처리는 아직 코드에 없고, 생기면 같은 컬럼 이동 규칙을 따라야 한다.
- 판정은 `FefoAllocator.isEligible`·`shippableQuantity` 한 곳에 있다. 출고 가능 수량 조회(`ShippableStockPort`)와 실제 할당이 같은 규칙을 쓰고, 재고 쪽 포트(`AllocationStockPort`)는 LOT·위치별 가용 수량과 `min_shippable_days`만 준다.
- 기준에 못 미치는 LOT가 쌓이면 출고할 수 없는 재고가 늘어난다. 실물 처리는 #12(폐기)에서 하고, 출고 확정 때(#10)는 기준을 한 번 더 검사한다.

```mermaid
erDiagram
  Organization ||--o{ Product : owns
  Organization ||--o{ ProductCategory : owns
  ProductCategory |o--o{ Product : classifies
  Organization ||--o{ Warehouse : owns
  Organization ||--o{ Stocktake : owns
  Warehouse ||--o{ StorageLocation : contains
  Product ||--o{ InventoryLot : identifies
  InventoryLot ||--o{ InventoryBalance : stocked
  StorageLocation ||--o{ InventoryBalance : stores
  InventoryBalance ||--o{ InventoryTransaction : changes
  User ||--o{ InventoryTransaction : records
  InventoryLot ||--o{ InventoryMovement : moves
  StorageLocation ||--o{ InventoryMovement : source
  StorageLocation ||--o{ InventoryMovement : destination
  User ||--o{ InventoryMovement : requests
  User |o--o{ InventoryMovement : starts
  User |o--o{ InventoryMovement : completes
  User |o--o{ InventoryMovement : cancels
  Warehouse ||--o{ Stocktake : schedules
  Stocktake ||--|{ StocktakeLine : includes
  InventoryBalance ||--o{ StocktakeLine : counted
  StocktakeLine ||--o{ InventoryAdjustment : may_create
  User ||--o{ InventoryAdjustment : approves

  Product {
    bigint id PK
    bigint organization_id FK
    string sku
    string name
    string storage_type
    string status
    int imminent_days
    int min_shippable_days
    string category_group
    bigint product_category_id FK
  }
  ProductCategory {
    bigint id PK
    bigint organization_id FK
    string category_group
    string name
  }
  Warehouse {
    bigint id PK
    bigint organization_id FK
    string code
    string name
    string status
  }
  StorageLocation {
    bigint id PK
    bigint warehouse_id FK
    string code
    string storage_type
    int capacity
    int used_capacity
    string status
  }
  InventoryLot {
    bigint id PK
    bigint product_id FK
    string lot_number
    date manufactured_date
    date expiration_date
  }
  InventoryBalance {
    bigint id PK
    bigint inventory_lot_id FK
    bigint storage_location_id FK
    int available_quantity
    int allocated_quantity
    int quarantined_quantity
    bigint version
  }
  InventoryTransaction {
    bigint id PK
    bigint inventory_balance_id FK
    string type
    int available_delta
    int allocated_delta
    int quarantined_delta
    string reference_type
    bigint reference_id
    bigint created_by FK
    datetime created_at
  }
  InventoryMovement {
    bigint id PK
    bigint inventory_lot_id FK
    bigint from_location_id FK
    bigint to_location_id FK
    int quantity
    string reason
    string status
    string cancel_reason
    bigint requested_by FK
    bigint started_by FK
    bigint completed_by FK
    bigint cancelled_by FK
    datetime requested_at
    datetime started_at
    datetime completed_at
    datetime cancelled_at
  }
  Stocktake {
    bigint id PK
    bigint organization_id FK
    bigint warehouse_id FK
    string status
    datetime started_at
    datetime completed_at
  }
  StocktakeLine {
    bigint id PK
    bigint stocktake_id FK
    bigint inventory_balance_id FK
    int system_quantity
    int counted_quantity
    int adjusted_quantity
    bigint balance_version
    bigint expected_balance_version
  }
  InventoryAdjustment {
    bigint id PK
    bigint stocktake_line_id FK
    int quantity_delta
    string reason_type
    string reason
    bigint approver_id FK
    string request_id UK
  }
  Organization {
    bigint id PK
  }
```

### 출고 ERD

`Allocation`이 출고 요청과 재고(LOT·위치 잔량)를 잇는다. 할당된 수량은 다른 출고에 중복 할당하지 않는다. `OutboundOrder`·`OutboundLine`·`Allocation`은 구현된 엔터티(`outbound_order_tb`, `outbound_line_tb`, `allocation_tb`)이다. `PickingTask`·`PickingLine`·`ShippingInspection`은 #9에서 구현했다. 출고 확정(#10)은 새 엔터티 없이 `OutboundOrder.shipped_at`만 추가한다. LOT 리콜 보류(#8)는 `LotRecall`(`lot_recall_tb`)이 LOT를 참조하며, 해제해도 행을 지우지 않는다. `Allocation`의 `inventory_balance_id`는 `inventory_balance_tb`, `inventory_lot_id`는 `inventory_lot_tb`를 가리키는 `@ManyToOne`(LAZY)이며 외래키가 있다(`fk_allocation_inventory_balance`, `fk_allocation_inventory_lot`).

```mermaid
erDiagram
  Organization ||--o{ OutboundOrder : owns
  Organization ||--o| OutboundSetting : configures
  Organization ||--o{ Customer : owns
  Customer ||--o{ OutboundOrder : receives
  OutboundOrder ||--|{ OutboundLine : includes
  Product ||--o{ OutboundLine : shipped
  OutboundOrder ||--o{ Allocation : reserves
  OutboundLine ||--o{ Allocation : allocated_for
  InventoryLot ||--o{ Allocation : allocated
  InventoryBalance ||--o{ Allocation : reserved_from
  OutboundOrder ||--o| PickingTask : creates
  PickingWave |o--o{ PickingTask : groups
  PickingTask ||--|{ PickingLine : includes
  Allocation ||--o{ PickingLine : fulfills
  OutboundOrder ||--o{ ShippingInspection : inspected
  OutboundOrder ||--o{ ReturnOrder : returned_from
  Organization ||--o{ LotRecall : owns
  InventoryLot ||--o{ LotRecall : recalled

  LotRecall {
    bigint id PK
    bigint organization_id FK
    bigint lot_id FK
    string reason
    boolean active
    datetime created_at
  }
  OutboundOrder {
    bigint id PK
    bigint organization_id FK
    bigint customer_id FK
    string status
    datetime requested_date
    datetime shipped_at "nullable, 확정 전 NULL (#10)"
    string shipped_customer_name "nullable, 확정 때 출고처 이름"
    string shipped_customer_address "nullable, 확정 때 출고처 주소"
    string cancel_reason "nullable, 취소 사유 (#8)"
    string cancel_memo "nullable, 취소 메모 500자 (#8)"
    boolean same_day_target "당일 대상 여부 (#9)"
    string priority "HIGH·NORMAL·LOW, 기본 NORMAL (#9)"
  }
  Customer {
    bigint id PK
    bigint organization_id FK
    string code
    string name
    string address
    boolean active
  }
  OutboundLine {
    bigint id PK
    bigint outbound_order_id FK
    bigint product_id FK
    int requested_quantity
  }
  Allocation {
    bigint id PK
    bigint outbound_order_id FK
    bigint outbound_line_id FK
    bigint inventory_balance_id FK
    bigint inventory_lot_id FK
    int quantity
    string status
    datetime created_at
  }
  PickingTask {
    bigint id PK
    bigint outbound_order_id FK
    bigint assignee_id FK
    bigint picking_wave_id FK "묶음이 없으면 NULL"
    string status
  }
  PickingWave {
    bigint id PK
    bigint organization_id FK
    bigint assignee_id FK
    string status
    datetime created_at
    datetime started_at
    datetime completed_at
  }
  PickingLine {
    bigint id PK
    bigint picking_task_id FK
    bigint allocation_id FK
    int quantity
    string short_reason
  }
  OutboundSetting {
    bigint id PK
    bigint organization_id FK "unique"
    time cutoff_time "당일 출고 마감 시각 (#9)"
    datetime updated_at
    bigint updated_by
  }
  ShippingInspection {
    bigint id PK
    bigint outbound_order_id FK
    string result
    string reason
  }
  Organization {
    bigint id PK
  }
  Product {
    bigint id PK
  }
  InventoryLot {
    bigint id PK
  }
  InventoryBalance {
    bigint id PK
  }
  ReturnOrder {
    bigint id PK
  }
```

### 반품·품질 ERD

반품은 검수 전에 일반 가용 재고로 돌아가지 않는다. 입고 불합격과 반품 모두 `QualityHold`로 격리한다.

```mermaid
erDiagram
  Organization ||--o{ ReturnOrder : owns
  OutboundOrder ||--o{ ReturnOrder : origin
  ReturnOrder ||--|{ ReturnLine : includes
  Product ||--o{ ReturnLine : returned
  ReturnOrder ||--o{ ReturnInspection : inspected
  ReturnOrder |o--o{ QualityHold : may_hold
  InboundOrder |o--o{ QualityHold : may_hold
  User |o--o{ QualityHold : records
  User ||--o{ ReturnToSupplier : processes
  InventoryLot ||--o{ QualityHold : held
  QualityHold ||--o{ ReturnToSupplier : released_by
  InboundOrder ||--o{ ReturnToSupplier : may_return
  ReturnOrder ||--o{ DisposalRecord : may_dispose
  User ||--o{ DisposalRecord : approves
  ReturnOrder ||--o{ ReturnProcessingRequest : records
  InventoryBalance ||--o{ InventoryDisposalRequest : requests
  User |o--o{ InventoryDisposalRequest : requests
  User |o--o{ InventoryDisposalRequest : decides
  User ||--o{ ReturnProcessingRequest : processes

  ReturnOrder {
    bigint id PK
    bigint organization_id FK
    bigint outbound_order_id FK
    string status
    string reason
  }
  ReturnLine {
    bigint id PK
    bigint return_order_id FK
    bigint product_id FK
    int quantity
  }
  ReturnInspection {
    bigint id PK
    bigint return_order_id FK
    string result
  }
  QualityHold {
    bigint id PK
    string source_type
    bigint inbound_order_id FK
    bigint return_order_id FK
    bigint inventory_lot_id FK
    int quantity
    int remaining_quantity
    string reason
    string status
    bigint processor FK
    datetime created_at
  }
  ReturnToSupplier {
    bigint id PK
    bigint inbound_order_id FK
    bigint quality_hold_id FK
    int return_quantity
    string reason
    bigint processor FK
    datetime processed_at
  }
  DisposalRecord {
    bigint id PK
    bigint return_order_id FK
    int quantity
    bigint approver_id FK
    string reason
    datetime approved_at
  }
  ReturnProcessingRequest {
    bigint id PK
    bigint return_order_id FK
    string request_key
    string processing_type
    bigint processed_by FK
    datetime created_at
  }
  InventoryDisposalRequest {
    bigint id PK
    bigint inventory_balance_id FK
    string request_source
    string request_key UK
    int requested_quantity
    int disposed_quantity
    string reason
    string status
    bigint requested_by FK
    bigint decided_by FK
    string rejection_reason
    datetime requested_at
    datetime decided_at
    datetime completed_at
    bigint version
  }
  Organization {
    bigint id PK
  }
  OutboundOrder {
    bigint id PK
  }
  InboundOrder {
    bigint id PK
  }
  Product {
    bigint id PK
  }
  InventoryLot {
    bigint id PK
  }
  InventoryBalance {
    bigint id PK
  }
```

### 구독·결제 ERD

구독은 조직 단위다. 결제 성공 여부와 금액은 서버가 포트원 조회로 검증하고, 같은 `payment_id`와 웹훅 `event_id`는 한 번만 처리한다.

```mermaid
erDiagram
  Organization ||--o{ Subscription : subscribes
  Organization ||--o{ BillingKey : registers
  SubscriptionPlan ||--o{ Subscription : defines
  BillingKey ||--o{ Subscription : pays
  Subscription ||--o{ Payment : charges
  Payment ||--o{ PaymentWebhookEvent : notified

  SubscriptionPlan {
    bigint id PK
    string code UK
    decimal monthly_price
    string status
  }
  Subscription {
    bigint id PK
    bigint organization_id FK
    bigint plan_id FK
    bigint billing_key_id FK
    string status
    datetime current_period_end
    datetime next_billing_at
    int retry_count
    datetime last_business_mutation_at
  }
  BillingKey {
    bigint id PK
    bigint organization_id FK
    string portone_billing_key
    string status
  }
  Payment {
    bigint id PK
    bigint subscription_id FK
    string payment_id UK
    decimal amount
    decimal refunded_amount
    string status
    string refund_reason
    bigint refund_requested_by FK
    datetime refund_requested_at
  }
  PaymentWebhookEvent {
    bigint id PK
    string event_id UK
    string event_type
    string payment_id
  }
  Organization {
    bigint id PK
  }
```

### 게시판 ERD

```mermaid
erDiagram
  Organization ||--o{ BoardPost : has
  User ||--o{ BoardPost : writes
  User ||--o{ BoardComment : writes
  BoardPost ||--o{ BoardComment : has

  BoardPost {
    bigint id PK
    bigint organization_id FK
    bigint writer_id FK
    string post_type
    string category
    string status
    boolean pinned
    string title
    text content
    datetime created_at
    datetime updated_at
  }
  BoardComment {
    bigint id PK
    bigint post_id FK
    bigint writer_id FK
    string content
    datetime created_at
  }
  User {
    bigint id PK
  }
  Organization {
    bigint id PK
  }
```

## 테이블·코드 매핑

- 문서의 엔터티 이름은 도메인 용어이고, 구현은 JPA 엔터티(`User`)와 테이블(`user_tb`)로 나뉜다. 테이블 이름은 `<엔터티 snake_case>_tb`를 쓴다(예: `organization_tb`, `role_tb`, `user_role_tb`, `outbound_order_tb`, `outbound_line_tb`). 컬럼은 snake_case다.
- 기본키는 `Long`·`BIGINT AUTO_INCREMENT`이고 상태값은 `@Enumerated(EnumType.STRING)`으로 문자열 저장한다.
- `User.password`에는 `BCryptPasswordEncoder`로 만든 해시를 저장한다. 컬럼 이름은 `password`다.
- `Role.roleCode`는 `role_tb.role_code` 컬럼에 저장한다. 화면에 보이는 역할 이름(예: 조직 관리자)은 `RoleCode` enum의 설명 문구에서 가져온다.
- `return_processing_request_tb`는 `(return_order_id, request_key)` 조합에 UNIQUE 제약을 둔다. 같은 반품에서 같은 요청 키가 다시 처리되는 것을 막는다.
- 아직 다른 파트 엔터티가 없는 연관은 임시로 `organizationId`·`productId` 같은 `Long` 필드로 두고, 엔터티가 생기면 `@ManyToOne`으로 바꾼다(예: `Allocation`의 재고 참조).

- AI 도우미의 대화 저장 테이블(`AI_SESSION`, `AI_SESSION_EVENT`, `AI_SESSION_INDEX`)은 업무 엔터티가 아니어서 ERD에 그리지 않는다(`V20261219_1__add_ai_session_tables.sql`).

### 식품 기능 추가분 (제안)

식품 WMS 기능 논의로 추가한 엔터티·컬럼이다. 아래 이름은 **제안**이다. 담당 파트가 이미 진행 중인 구현(브랜치·PR·코드)에서 다른 이름을 쓰고 있으면 그 이름을 기준으로 삼고 이 문서와 [API 명세](API-명세.md)를 그에 맞춰 고친다. 고칠 때는 관련 이슈에도 바뀐 이름을 적는다.

| 엔터티 | 추가 내용 | 담당·이슈 |
|---|---|---|
| `ReceivingInspection` | #2 구현 필드 `temperature`는 측정 온도(℃, DECIMAL(5,2))다. 허용 범위를 벗어난 경우 전량 불합격만 허용한다. | A, #2·#3 |
| `Product` | `imminent_days`(임박 기준, 기본 7일), `min_shippable_days`(출고 허용 최소 잔여 일수, 기본 1일). 두 컬럼 모두 구현했다. | B, #5 (출고 적용은 C, #6) |
| `Product` | `category_group` 필수. 미선택 기본값 및 기존 상품 초기화 값은 `UNCATEGORIZED`. 상세 선택 시 같은 조직의 `product_category_id`를 사용하며, 상세 미선택 시 FK는 NULL | B, #4 |
| `ProductCategory` | 물리 테이블 `product_category`. `organization_id`는 소유 조직 FK, `category_group`은 공통 대분류 코드. `(organization_id, category_group, name)`은 복합 UNIQUE. 상품이 참조 중이면 상세 카테고리 삭제를 제한 | B, #4 |
| `Customer`(출고처) | 조직에 속하는 출고처(`code`, `name`, `address`, `active`). `OutboundOrder.customer_id`로 연결한다. #8에서 이 이름 그대로 구현했다. B의 `Supplier`와 함께 쓰지 않고 별도 엔터티로 구현했다 | C, #8 |

- 창고 만료 재고 폐기(#12)는 `InventoryDisposalRequest`로 관리한다.
- 요청 출처는 `MANUAL`, `SCHEDULED`로 구분한다.
- 상태는 `PENDING_APPROVAL`, `APPROVED`, `REJECTED`, `IN_PROGRESS`, `COMPLETED`를 사용한다.
- 자동 요청은 승인 대기 상태로 생성한다. 승인 시 가용 재고를 격리하고, 실제 폐기 시 격리 수량을 차감한다.
- `request_key`는 유일하며 자동 요청의 요청자와 승인 전 결정자는 NULL일 수 있다.

### 구현 현황

| 엔터티 | 상태 | 이슈 |
|---|---|---|
| Organization, User, Role, UserRole | 구현됨 | #66 1단계 |
| Stocktake, StocktakeLine, InventoryAdjustment | 구현됨 | #7 |
| OutboundOrder, OutboundLine | 구현됨(상품은 `Product` 연관관계) | #8 |
| Customer | 구현됨(`customer_tb`, 조직별 `code` 유일) | #8 |
| Allocation | 구현됨(재고는 `Long` 임시 참조) | #6 |
| PickingTask, PickingWave, PickingLine, ShippingInspection, OutboundSetting | 구현됨 | #9 |
| 출고 확정(`OutboundOrder.shipped_at`) | 구현됨(실제 재고 차감과 `SHIPMENT`·`RELEASE` 거래 이력) | #10 |
| 취소 사유(`OutboundOrder.cancel_reason`, `cancel_memo`) | 구현됨(`V20261224_4`). 사유 enum `CUSTOMER_REQUEST`·`DUPLICATE_ORDER`·`WRONG_ENTRY`·`OUT_OF_STOCK`·`OTHER`, 사유 없이 취소하면 둘 다 NULL | #8 |
| BoardPost, BoardComment | 구현됨(`board_post_tb`, `board_comment_tb`, 조회용 복합 인덱스 3개 포함). 12/21 추가: `board_comment_tb.updated_at`, `board_post_tb.outbound_order_id`(출고 요청 번호, 외래키 없이 번호만 보관), `display_start_date`·`display_end_date`(공지 노출 기간) | #124 |
| RefreshToken | 구현됨 | #66 2단계 저장·재발급·폐기 |
| 입고 검수 추가 컬럼 | 입고·검수 구현 현황 참조 | #2 |
| `InboundLine.missingReason` | `V20261229_2__add_inbound_line_missing_reason.sql`에서 `inbound_line_tb.missing_reason VARCHAR(1000) NULL` 추가. 기존 행은 `NULL`을 유지한다. | #174 |
| Product 유통기한 정책, InventoryLot | 구현됨(상품별 정책값 및 LOT 조회) | #5 |
| PutawayTask, PutawayLine | 구현됨(확정 시 자동 생성, 시작·보류·재개, 부분·전량 적치, 목록·상세 조회) | #27 |
| InventoryBalance, InventoryTransaction | 구현됨(위치별 잔량·이력 조회 및 적치 완료 API 연동) | #5 #27 |
| InventoryMovement | 구현됨(`inventory_movement_tb`, 동일 창고 내 LOT 이동 요청·시작·완료·취소 및 이력 조회) | #29 |
| 그 밖의 엔터티 | 설계만 있음 | 각 파트 이슈 |

## 상태값 기준

- `Organization`: `ACTIVE`, `INACTIVE`
- `User`: `ACTIVE`, `INACTIVE`
- `Role.roleCode`: `ORG_ADMIN`, `INBOUND_STAFF`, `INVENTORY_STAFF`, `OUTBOUND_STAFF`, `QUALITY_STAFF`

- `InboundOrder`는 상품 도착을 확인하고 검수를 시작하면 `REQUESTED`에서 `INSPECTING`으로 바뀐다. 시작은 주문 상태와 감사 이력에 기록한다. 결과 저장 전에 검수 시작을 취소하면 `REQUESTED`로 돌아간다. 검수 결과를 저장할 때 LOT별 검수 행을 생성하고 전체 합격 `PASSED`, 부분 합격 `PARTIAL_PASSED`, 전량 불합격 `FAILED`로 판정한다. 전체·부분 합격만 확정할 수 있으며 확정 시 `PUTAWAY_PENDING`이 된다. 적치 완료는 `COMPLETED`, 요청 취소는 `CANCELLED`다.
- `ReceivingInspection.result`는 LOT별로 `PASSED`, `PARTIAL_PASS`, `FAILED`를 사용한다.
- `PutawayTask`는 `PENDING → IN_PROGRESS → COMPLETED`로 진행한다. 부분 적치 후 잔량이 있으면 `IN_PROGRESS`를 유지한다. 보류와 재개는 `IN_PROGRESS → ON_HOLD → IN_PROGRESS`다. `CANCELLED`는 예약 상태이며 취소 API는 없다.
- `OutboundOrder`: `REQUESTED`, `WAITING_STOCK`, `ALLOCATED`, `PICKING`, `INSPECTING`, `SHIPPED`, `CANCELLED`
- `ReturnOrder`: `REQUESTED`, `INSPECTING`, `RESTOCKED`, `QUARANTINED`, `DISPOSED`, `REJECTED`
- `Allocation`: `ALLOCATED`, `PICKED`, `SHIPPED`, `RELEASED`
- `Stocktake`: `IN_PROGRESS`, `COMPLETED`, `ADJUSTED`, `CANCELLED`, `CLOSED`. `CLOSED`는 일부만 조정하고 마감한 실사다
- `PickingTask`: `PENDING`, `IN_PROGRESS`, `COMPLETED`, `ON_HOLD`. `ON_HOLD`는 검수 불합격 보류이며 해제하면 `PENDING`이다
- `PickingWave`: `PENDING`, `IN_PROGRESS`, `COMPLETED`. 작업 2건 이상을 묶고, 대기 중에 1건 이하로 남으면 묶음을 지운다
- `ShippingInspection.result`: `PASSED`, `FAILED`(`reason` 필수)
- 출고 확정은 최신 `ShippingInspection.result`가 `PASSED`일 때만 가능하다. `OutboundOrder`는 `INSPECTING` → `SHIPPED`, `Allocation`은 `PICKED` → `SHIPPED`가 되고 `OutboundOrder.shipped_at`에 확정 시각을 남긴다(확정 전에는 비어 있음). `Allocation.quantity`는 할당 수량 그대로 두며 실출고 수량은 `PickingLine.quantity`다.
- 검수 중인 요청에 출고 기준 미달 LOT가 있어 할당을 해제하면 `OutboundOrder`는 `INSPECTING` → `REQUESTED`, `Allocation`은 `PICKED` → `RELEASED`가 되고 `PickingTask`·`PickingLine`은 삭제한다. 최신 검수가 `PASSED`면 `FAILED`(`출고 기준 미달로 할당 해제`) 이력을 추가해 이전 합격을 무효로 한다.
- `PickingTask`는 출고 요청 1건당 1건이다. `assignee_id`는 작업을 시작한 사용자이고 시작 전에는 비어 있다. `PickingLine.quantity`는 실제 피킹 수량이며, 할당 수량보다 적으면 `short_reason`이 필수다.
- `InventoryMovement`: `REQUESTED`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`
- `InventoryMovement.cancel_reason`: 수동 취소는 `MANUAL_CANCEL`, 자동 취소는 `INSUFFICIENT_STOCK` 또는 `INSUFFICIENT_CAPACITY`다. 자동 취소 시 `cancelled_by`는 NULL이다.
- 이동 대상 상품은 LOT를 통해 식별한다. 출발·도착 위치는 서로 달라야 하며 수량은 양수다. 요청자와 요청 시각은 필수이며 시작·완료·취소 시각은 해당 단계에서 기록한다.
- 요청·시작 시 재고와 공간을 예약하지 않는다. 완료 시 같은 LOT의 두 위치에 대해 가용 수량과 사용량을 반대 방향으로 증감한다. 도착지 잔량이 없으면 생성하고 출발지 잔량이 0이어도 행을 유지한다.
- 이동 완료 거래 두 건은 `reference_type = INVENTORY_MOVEMENT`, `reference_id = InventoryMovement.id`로 연결한다. `MOVE_OUT`과 `MOVE_IN`의 가용 수량 변화량 합계는 0이며 할당·격리 수량은 변하지 않는다.
- `Stocktake.status`는 `IN_PROGRESS` → `COMPLETED` → `ADJUSTED` 순서다. 실측 완료 시 `COMPLETED`가 되며, 승인 후 모든 상세의 남은 조정량이 0이면 `ADJUSTED`가 된다. 처음부터 차이가 없으면 `COMPLETED`를 유지한다.
- `IN_PROGRESS` 또는 승인 이력이 없는 `COMPLETED`에서 `CANCELLED`로 전환할 수 있다. `CANCELLED`는 종료 상태다. `V20261225_1`에서 `stocktake_tb.status`의 ENUM에 `CANCELLED`를 추가한다.
- `InventoryAdjustment.reason_type`은 `DAMAGE`(파손), `LOSS`(분실), `COUNT_ERROR`(수량 착오), `RECEIVING_ERROR`(입고 오류), `SHIPPING_ERROR`(출고 오류), `OTHER`(기타) 중 하나다.
- `QualityHold`: `HELD`, `RELEASED`, `RETURNED_TO_SUPPLIER`, `DISPOSED`
- `QualityHold.source_type`: `INBOUND`(입고 불합격, #3), `RETURN`(반품, #12). 출처에 맞는 `inbound_order_id` 또는 `return_order_id` 하나만 채운다.
- `ReturnToSupplier`는 확정된 반송 이력이다. 별도 상태 컬럼은 없다. `QualityHold.quantity`는 최초 불합격 수량이며, `remaining_quantity`는 최초 수량에서 해당 격리의 반송 수량 합계를 뺀 값이다. 부분 반송 시 `HELD`를 유지하고 잔량이 0이면 `RETURNED_TO_SUPPLIER`로 전환한다.
- 반송 시 격리 행을 잠그고 요청 잔량과 DB 잔량의 일치를 확인한 뒤 차감과 이력 저장을 같은 트랜잭션에서 처리한다. 두 테이블의 직원 컬럼은 `V20261218_2`에서 `processor`로 통일했다.
- `ReceivingInspection.reason`은 최대 1,000자의 사유다. 전량 합격은 `NULL`로 저장한다. 전량 불합격 시 입력한 사유를 우선하고 빈 사유는 온도 이탈·소비기한 만료에 따라 자동 기록한다.
- `BoardPost.post_type`: `NOTICE`, `HANDOVER`
- `BoardPost.category`: `INBOUND`, `INVENTORY`, `OUTBOUND`, `QUALITY` (인수인계는 분류로 필수, 공지는 대상 파트로 선택이며 없으면 전체)
- `BoardPost.status`: `OPEN`, `DONE` (인수인계만)
- `SubscriptionPlan`: `ACTIVE`, `INACTIVE`
- `BillingKey`: `ACTIVE`, `DELETED`
- `Subscription`: `PENDING`, `ACTIVE`, `PAST_DUE`, `CANCEL_SCHEDULED`, `CANCELLED`
- `Payment`: `READY`, `PAID`, `FAILED`, `REFUND_PENDING`, `PARTIAL_REFUNDED`, `REFUNDED`
- `InventoryTransaction.type`: `RECEIPT`, `PUTAWAY`, `ALLOCATION`, `RELEASE`, `SHIPMENT`, `RETURN`, `QUARANTINE`, `SUPPLIER_RETURN`, `ADJUSTMENT`, `DISPOSAL`, `MOVE_OUT`, `MOVE_IN`
  - 위치 이동은 출발 위치 `MOVE_OUT`과 도착 위치 `MOVE_IN` 두 건으로 기록한다.
  - 가용·할당·격리 증감량을 `available_delta`·`allocated_delta`·`quarantined_delta`에 각각 기록한다. 증가량은 양수, 감소량은 음수, 변동이 없으면 0이다. 예를 들어 10개 할당은 한 행에 `-10`, `+10`, `0`으로 기록한다. 원인 문서는 `reference_type`·`reference_id`로 연결한다.
