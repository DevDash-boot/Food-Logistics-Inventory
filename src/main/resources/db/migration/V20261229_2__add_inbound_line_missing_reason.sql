-- 기존 입고와 도착한 품목은 미도착 사유를 비워 둔다.
ALTER TABLE inbound_line_tb ADD COLUMN missing_reason VARCHAR(1000) NULL;
