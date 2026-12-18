-- #8 LOT 리콜 보류 테이블

create table lot_recall_tb (
    active bit not null,
    created_at datetime(6),
    id bigint not null auto_increment,
    lot_id bigint not null,
    organization_id bigint not null,
    reason varchar(255),
    primary key (id)
) engine=InnoDB;

alter table lot_recall_tb
   add constraint FK_lot_recall_organization
   foreign key (organization_id)
   references organization_tb (id);

alter table lot_recall_tb
   add constraint FK_lot_recall_lot
   foreign key (lot_id)
   references inventory_lot_tb (id);
