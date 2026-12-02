# WMS ERD 및 엔터티 명세

## 설계 원칙

- 상품의 기본 정보와 LOT별 재고를 분리한다.
- 재고는 상품·LOT·보관 위치 단위로 추적한다.
- 가용·할당·격리 수량을 분리한다.
- 모든 재고 수량 변경은 `InventoryTransaction`으로 기록한다.
- 입고 검수 합격과 적치 완료를 별도 상태로 관리한다.

## Mermaid ERD

```mermaid
erDiagram
  User ||--o{ AuditLog : records
  Organization ||--o{ User : employs
  Organization ||--o{ Subscription : subscribes
  Organization ||--o{ BillingKey : registers
  Organization ||--o{ AuditLog : scopes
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
  InboundOrder ||--o{ ReceivingInspection : inspected
  InboundOrder ||--o{ PutawayTask : creates
  ReceivingInspection ||--o{ PutawayTask : releases
  PutawayTask ||--|{ PutawayLine : includes
  StorageLocation ||--o{ PutawayLine : target
  InventoryLot ||--o{ PutawayLine : moved
  InventoryLot ||--o{ InventoryBalance : stocked
  StorageLocation ||--o{ InventoryBalance : stores
  InventoryBalance ||--o{ InventoryTransaction : changes
  InventoryLot ||--o{ InventoryMovement : moves
  StorageLocation ||--o{ InventoryMovement : source
  StorageLocation ||--o{ InventoryMovement : destination
  Warehouse ||--o{ Stocktake : schedules
  Stocktake ||--|{ StocktakeLine : includes
  StocktakeLine ||--o{ InventoryAdjustment : may_create
  OutboundOrder ||--|{ OutboundLine : includes
  OutboundOrder ||--o{ Allocation : reserves
  InventoryLot ||--o{ Allocation : allocated
  OutboundOrder ||--o{ PickingTask : creates
  PickingTask ||--|{ PickingLine : includes
  Allocation ||--o{ PickingLine : fulfills
  OutboundOrder ||--o{ ShippingInspection : inspected
  ReturnOrder ||--|{ ReturnLine : includes
  ReturnOrder ||--o{ ReturnInspection : inspected
  ReturnOrder ||--o{ QualityHold : may_hold
  ReturnOrder ||--o{ DisposalRecord : may_dispose

  User {
    bigint id PK
    bigint organization_id FK
    string login_id UK
    string password_hash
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
    int retry_count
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
    datetime paid_at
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
    string code UK
    string name
  }
  UserRole {
    bigint user_id FK
    bigint role_id FK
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
    string code UK
    string name
    string status
  }
  Product {
    bigint id PK
    string sku UK
    string name
    string storage_type
    boolean active
  }
  Warehouse {
    bigint id PK
    string code UK
    string name
  }
  StorageLocation {
    bigint id PK
    bigint warehouse_id FK
    string code UK
    string storage_type
    boolean active
  }
  InboundOrder {
    bigint id PK
    bigint supplier_id FK
    string status
    date expected_date
  }
  InboundLine {
    bigint id PK
    bigint inbound_order_id FK
    bigint product_id FK
    int expected_quantity
    int received_quantity
  }
  ReceivingInspection {
    bigint id PK
    bigint inbound_order_id FK
    string result
    string reason
  }
  PutawayTask {
    bigint id PK
    bigint inbound_order_id FK
    string status
    bigint assignee_id FK
  }
  PutawayLine {
    bigint id PK
    bigint putaway_task_id FK
    bigint inventory_lot_id FK
    bigint target_location_id FK
    int quantity
    int completed_quantity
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
  }
  InventoryTransaction {
    bigint id PK
    bigint inventory_balance_id FK
    string type
    int quantity_delta
    string reference_type
    bigint reference_id
  }

  InventoryMovement {
    bigint id PK
    bigint inventory_lot_id FK
    bigint from_location_id FK
    bigint to_location_id FK
    decimal quantity
    varchar reason
    varchar status
    bigint requested_by FK
    bigint completed_by FK
    datetime requested_at
    datetime completed_at
  }
  Stocktake {
    bigint id PK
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
  }
  InventoryAdjustment {
    bigint id PK
    bigint stocktake_line_id FK
    int quantity_delta
    string reason
    bigint approver_id FK
  }
  OutboundOrder {
    bigint id PK
    string status
    date requested_date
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
    bigint inventory_lot_id FK
    int quantity
  }
  PickingTask {
    bigint id PK
    bigint outbound_order_id FK
    string status
  }
  PickingLine {
    bigint id PK
    bigint picking_task_id FK
    bigint allocation_id FK
    int quantity
  }
  ShippingInspection {
    bigint id PK
    bigint outbound_order_id FK
    string result
  }
  ReturnOrder {
    bigint id PK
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
    bigint return_order_id FK
    string reason
    string status
  }
  DisposalRecord {
    bigint id PK
    bigint return_order_id FK
    int quantity
    string reason
  }
```

## 상태값 기준

- `Organization`: `ACTIVE`, `INACTIVE`
- `User`: `ACTIVE`, `INACTIVE`
- `Role.code`: `ORG_ADMIN`, `INBOUND_STAFF`, `INVENTORY_STAFF`, `OUTBOUND_STAFF`, `QUALITY_STAFF`

- `InboundOrder`: `REQUESTED`, `INSPECTING`, `PASSED`, `FAILED`, `PUTAWAY_PENDING`, `COMPLETED`, `CANCELLED`
- `PutawayTask`: `PENDING`, `IN_PROGRESS`, `COMPLETED`, `ON_HOLD`, `CANCELLED`
- `OutboundOrder`: `REQUESTED`, `WAITING_STOCK`, `ALLOCATED`, `PICKING`, `INSPECTING`, `SHIPPED`, `CANCELLED`
- `ReturnOrder`: `REQUESTED`, `INSPECTING`, `RESTOCKED`, `QUARANTINED`, `DISPOSED`, `REJECTED`
- `Subscription`: `PENDING`, `ACTIVE`, `PAST_DUE`, `CANCEL_SCHEDULED`, `CANCELLED`
- `Payment`: `READY`, `PAID`, `FAILED`, `PARTIAL_REFUNDED`, `REFUNDED`
- `InventoryTransaction.type`: `RECEIPT`, `PUTAWAY`, `ALLOCATION`, `RELEASE`, `SHIPMENT`, `RETURN`, `ADJUSTMENT`, `DISPOSAL`, `TRANSFER`
