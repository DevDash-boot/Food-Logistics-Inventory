-- 조직별 당일 출고 마감 시각. 설정이 없는 조직은 행 없이 기본 마감 시각을 쓴다.
create table outbound_setting_tb (
    id bigint not null auto_increment,
    organization_id bigint not null,
    cutoff_time time(6) not null,
    updated_at datetime(6) not null,
    updated_by bigint not null,
    primary key (id),
    constraint uk_outbound_setting_organization unique (organization_id),
    constraint fk_outbound_setting_organization
        foreign key (organization_id) references organization_tb (id)
);

-- 등록 시점의 당일 피킹 대상 여부. 기존 요청은 판정할 수 없어 false로 채운다.
alter table outbound_order_tb
    add column same_day_target boolean not null default false;
