# 도메인 모델 초안

## 기준 엔터티

### 입고

`Supplier`, `Product`, `InboundOrder`, `InboundLine`, `ReceivingInspection`, `InventoryLot`

### 재고·창고

`Warehouse`, `StorageLocation`, `InventoryLot`, `InventoryBalance`, `InventoryTransaction`, `Stocktake`, `StocktakeLine`, `InventoryAdjustment`

### 출고

`OutboundOrder`, `OutboundLine`, `Allocation`, `PickingTask`, `PickingLine`, `ShippingInspection`

### 반품·품질

`ReturnOrder`, `ReturnLine`, `ReturnInspection`, `QualityHold`, `RestockTransaction`, `DisposalRecord`

### 공통

`User`, `Role`, `Permission`, `AuditLog`

## 핵심 정책

- 출고 할당은 유통기한이 빠른 LOT 우선(FEFO)
- 만료 상품 출고 금지
- 할당 수량과 가용 수량을 분리
- 재고 변경은 거래 이력으로 추적
