-- #9 출고 우선순위(HIGH 상, NORMAL 중, LOW 하). 기존 출고 요청은 모두 NORMAL이 된다.

alter table outbound_order_tb
    add column priority varchar(20) not null default 'NORMAL';
