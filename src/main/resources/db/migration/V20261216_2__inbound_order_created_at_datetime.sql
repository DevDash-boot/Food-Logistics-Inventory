-- 기존 입고 건의 등록일은 유지하고, 시각 정보가 없던 행은 자정으로 변환한다.
ALTER TABLE inbound_order_tb
    MODIFY COLUMN created_at DATETIME(6) NOT NULL;
