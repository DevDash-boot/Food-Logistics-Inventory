-- 기존 실사 상태와 순서를 유지하고 취소 상태를 추가한다.
ALTER TABLE stocktake_tb
    MODIFY COLUMN status ENUM('IN_PROGRESS', 'COMPLETED', 'ADJUSTED', 'CANCELLED') NOT NULL;
