-- #9 피킹 작업과 출고 검수 테이블

create table picking_line_tb (
    quantity integer,
    allocation_id bigint not null,
    id bigint not null auto_increment,
    picking_task_id bigint not null,
    short_reason varchar(255),
    primary key (id)
) engine=InnoDB;

create table picking_task_tb (
    assignee_id bigint,
    id bigint not null auto_increment,
    outbound_order_id bigint not null,
    status enum ('COMPLETED','IN_PROGRESS','ON_HOLD','PENDING') not null,
    primary key (id)
) engine=InnoDB;

create table shipping_inspection_tb (
    id bigint not null auto_increment,
    outbound_order_id bigint not null,
    reason varchar(255),
    result enum ('FAILED','PASSED') not null,
    primary key (id)
) engine=InnoDB;

alter table picking_task_tb
   add constraint UKogkemjaqntnf8ajjioqdrgwpd unique (outbound_order_id);

alter table picking_line_tb
   add constraint FKips9vhikw7622gjtqlryefcxt
   foreign key (allocation_id)
   references allocation_tb (id);

alter table picking_line_tb
   add constraint FKdgxln9i5pjn00keovy5abiqns
   foreign key (picking_task_id)
   references picking_task_tb (id);

alter table picking_task_tb
   add constraint FK8q98ojbwt0dw90n0xjfklbu1x
   foreign key (assignee_id)
   references user_tb (id);

alter table picking_task_tb
   add constraint FK4vt124tnsvkt7fnewhpxybybg
   foreign key (outbound_order_id)
   references outbound_order_tb (id);

alter table shipping_inspection_tb
   add constraint FK9mi00h5q7s4vmcjg2ypitbs24
   foreign key (outbound_order_id)
   references outbound_order_tb (id);
