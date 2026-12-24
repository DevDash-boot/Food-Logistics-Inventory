-- 여러 피킹 작업을 한 번에 처리하는 묶음. (#9)
create table picking_wave_tb (
    id bigint not null auto_increment,
    organization_id bigint not null,
    assignee_id bigint,
    status enum ('COMPLETED','IN_PROGRESS','ON_HOLD','PENDING') not null,
    created_at datetime(6) not null,
    started_at datetime(6),
    completed_at datetime(6),
    primary key (id),
    constraint fk_picking_wave_organization
        foreign key (organization_id) references organization_tb (id),
    constraint fk_picking_wave_assignee
        foreign key (assignee_id) references user_tb (id)
);

-- 묶음에 속하지 않은 작업은 null. 기존 작업은 모두 null.
alter table picking_task_tb
    add column picking_wave_id bigint null,
    add index idx_picking_task_wave (picking_wave_id),
    add constraint fk_picking_task_wave
        foreign key (picking_wave_id) references picking_wave_tb (id);
