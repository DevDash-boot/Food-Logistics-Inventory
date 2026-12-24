-- 할당(allocation_tb)의 재고 id를 재고 테이블에 연결한다. (#6)
-- 연결 대상이 없는 옛 값(임시 재고 구현이 남긴 id)이 있으면 이 스크립트가 실패하므로 먼저 정리해야 한다.
alter table allocation_tb
    modify inventory_balance_id bigint not null,
    modify inventory_lot_id bigint not null;

alter table allocation_tb
    add constraint fk_allocation_inventory_balance
    foreign key (inventory_balance_id)
    references inventory_balance_tb (id);

alter table allocation_tb
    add constraint fk_allocation_inventory_lot
    foreign key (inventory_lot_id)
    references inventory_lot_tb (id);
