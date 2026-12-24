-- #9 출고 검수 시각. 기존 검수 이력은 시각을 알 수 없어 비어 있고 기간 통계에서 제외된다.

alter table shipping_inspection_tb
    add column inspected_at datetime(6) null;
