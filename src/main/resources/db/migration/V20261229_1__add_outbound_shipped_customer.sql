-- 출고 확정 때의 출고처 이름과 주소. 명세서를 다시 뽑아도 바뀌지 않는다
alter table outbound_order_tb
    add column shipped_customer_name varchar(100),
    add column shipped_customer_address varchar(255);

-- 이미 확정한 요청은 지금의 출고처 정보로 채운다
update outbound_order_tb o
    join customer_tb c on c.id = o.customer_id
set o.shipped_customer_name = c.name,
    o.shipped_customer_address = c.address
where o.status = 'SHIPPED';
