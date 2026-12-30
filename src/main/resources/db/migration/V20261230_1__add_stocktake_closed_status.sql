-- 일부 조정 뒤 마감한 실사 상태를 추가한다.
ALTER TABLE stocktake_tb
    MODIFY COLUMN status ENUM('IN_PROGRESS', 'COMPLETED', 'ADJUSTED', 'CANCELLED', 'CLOSED') NOT NULL;
