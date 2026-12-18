-- #9 피킹 작업 생산성 집계용 시작·완료 시각. 기존 작업은 null로 남고 집계에서 제외된다.

alter table picking_task_tb
    add column started_at datetime(6) null,
    add column completed_at datetime(6) null;
