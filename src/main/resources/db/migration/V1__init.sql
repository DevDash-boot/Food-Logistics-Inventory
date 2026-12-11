-- 초기 스키마. 적용된 뒤에는 수정하지 말고 새 버전 파일을 추가한다.

create table allocation_tb (
    quantity integer not null,
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    inventory_balance_id bigint,
    inventory_lot_id bigint,
    outbound_line_id bigint not null,
    outbound_order_id bigint not null,
    status enum ('ALLOCATED','PICKED','RELEASED','SHIPPED') not null,
    primary key (id)
) engine=InnoDB;

create table audit_log_tb (
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    organization_id bigint not null,
    target_id bigint not null,
    user_id bigint not null,
    action varchar(255) not null,
    change_summary varchar(255) not null,
    target_type varchar(255) not null,
    primary key (id)
) engine=InnoDB;

create table customer_tb (
    active bit not null,
    id bigint not null auto_increment,
    organization_id bigint not null,
    code varchar(50) not null,
    name varchar(100) not null,
    address varchar(255),
    primary key (id)
) engine=InnoDB;

create table inbound_line_tb (
    expected_quantity integer not null,
    received_quantity integer,
    id bigint not null auto_increment,
    inbound_order_id bigint not null,
    product_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table inbound_order_tb (
    created_at date not null,
    expected_date date not null,
    id bigint not null auto_increment,
    organization_id bigint not null,
    supplier_id bigint not null,
    status enum ('CANCELLED','COMPLETED','FAILED','INSPECTING','PASSED','PUTAWAY_PENDING','REQUESTED') not null,
    primary key (id)
) engine=InnoDB;

create table inventory_lot_tb (
    expiration_date date not null,
    manufactured_date date not null,
    id bigint not null auto_increment,
    product_id bigint not null,
    lot_number varchar(255) not null,
    primary key (id)
) engine=InnoDB;

create table organization_tb (
    id bigint not null auto_increment,
    name varchar(255) not null,
    status enum ('ACTIVE','INACTIVE') not null,
    primary key (id)
) engine=InnoDB;

create table outbound_line_tb (
    requested_quantity integer not null,
    id bigint not null auto_increment,
    outbound_order_id bigint not null,
    product_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table outbound_order_tb (
    customer_id bigint not null,
    id bigint not null auto_increment,
    organization_id bigint not null,
    requested_date datetime(6) not null,
    status enum ('ALLOCATED','CANCELLED','INSPECTING','PICKING','REQUESTED','SHIPPED','WAITING_STOCK') not null,
    primary key (id)
) engine=InnoDB;

create table product (
    active bit not null,
    id bigint not null auto_increment,
    organization_id bigint not null,
    name varchar(255) not null,
    sku varchar(255) not null,
    storage_type enum ('AMBIENT','CHILLED','FROZEN') not null,
    primary key (id)
) engine=InnoDB;

create table receiving_inspection_tb (
    id bigint not null auto_increment,
    inbound_line_id bigint not null,
    inspected_at datetime(6) not null,
    inspector bigint not null,
    reason varchar(1000) not null,
    primary key (id)
) engine=InnoDB;

create table return_inspection_tb (
    id bigint not null auto_increment,
    inspected_at datetime(6) not null,
    inspected_by bigint not null,
    return_order_id bigint not null,
    note varchar(255),
    result enum ('DISPOSE','QUARANTINE','REJECT','RESTOCKABLE') not null,
    primary key (id)
) engine=InnoDB;

create table return_line_tb (
    quantity integer not null,
    id bigint not null auto_increment,
    product_id bigint not null,
    return_order_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table return_order_tb (
    id bigint not null auto_increment,
    organization_id bigint not null,
    outbound_order_id bigint not null,
    reason varchar(255) not null,
    status enum ('DISPOSED','INSPECTING','QUARANTINED','REJECTED','REQUESTED','RESTOCKED') not null,
    primary key (id)
) engine=InnoDB;

create table role_tb (
    id bigint not null auto_increment,
    role_code enum ('INBOUND_STAFF','INVENTORY_STAFF','ORG_ADMIN','OUTBOUND_STAFF','QUALITY_STAFF') not null,
    primary key (id)
) engine=InnoDB;

create table storage_location (
    active bit not null,
    capacity integer not null,
    used_capacity integer not null,
    id bigint not null auto_increment,
    warehouse_id bigint not null,
    code varchar(255) not null,
    storage_type enum ('AMBIENT','CHILLED','FROZEN') not null,
    primary key (id)
) engine=InnoDB;

create table supplier (
    id bigint not null auto_increment,
    organization_id bigint not null,
    code varchar(255) not null,
    name varchar(255) not null,
    status enum ('ACTIVE','INACTIVE') not null,
    primary key (id)
) engine=InnoDB;

create table user_role_tb (
    id bigint not null auto_increment,
    role_id bigint not null,
    user_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table user_tb (
    id bigint not null auto_increment,
    organization_id bigint not null,
    login_id varchar(255) not null,
    name varchar(255) not null,
    password varchar(255) not null,
    status enum ('ACTIVE','INACTIVE') not null,
    primary key (id)
) engine=InnoDB;

create table warehouse (
    id bigint not null auto_increment,
    organization_id bigint not null,
    code varchar(255) not null,
    name varchar(255) not null,
    primary key (id)
) engine=InnoDB;

alter table customer_tb
   add constraint uk_customer_organization_code unique (organization_id, code);

alter table product
   add constraint uk_product_organization_sku unique (organization_id, sku);

alter table role_tb
   add constraint UKny5u1689620jdk3lml6c7spg7 unique (role_code);

alter table storage_location
   add constraint uk_storage_location_warehouse_code unique (warehouse_id, code);

alter table supplier
   add constraint uk_supplier_organization_code unique (organization_id, code);

alter table user_role_tb
   add constraint UK6awfex6nr6t63vrv224axerdb unique (user_id, role_id);

alter table user_tb
   add constraint UKrretl105i3hjpvry7hf0vv74e unique (login_id);

alter table warehouse
   add constraint uk_warehouse_organization_code unique (organization_id, code);

alter table allocation_tb
   add constraint FKki25mrns63mge7nh551j5k04y
   foreign key (outbound_line_id)
   references outbound_line_tb (id);

alter table allocation_tb
   add constraint FKnyueh1guna7yxmy25he2s4r9x
   foreign key (outbound_order_id)
   references outbound_order_tb (id);

alter table audit_log_tb
   add constraint FKp634hcg01cfihko4i8wj2iahc
   foreign key (organization_id)
   references organization_tb (id);

alter table audit_log_tb
   add constraint FKa1jaeojrfy56swk14tkcc8epy
   foreign key (user_id)
   references user_tb (id);

alter table customer_tb
   add constraint FKote68i0l3et8a9ebuwnre1d16
   foreign key (organization_id)
   references organization_tb (id);

alter table inbound_line_tb
   add constraint FK4d97gfqqx8f85k16p2ykj6yl8
   foreign key (inbound_order_id)
   references inbound_order_tb (id);

alter table inbound_line_tb
   add constraint FKf8osih9xb8jt2v1n7vb02bpt9
   foreign key (product_id)
   references product (id);

alter table inbound_order_tb
   add constraint FKqqyx28hdur6eglq7k4ehc5ter
   foreign key (organization_id)
   references organization_tb (id);

alter table inbound_order_tb
   add constraint FK3bghienvxpil2meafvlnxwfeg
   foreign key (supplier_id)
   references supplier (id);

alter table inventory_lot_tb
   add constraint FK5m5ttyvxy08c5r2g0yakm4awq
   foreign key (product_id)
   references product (id);

alter table outbound_line_tb
   add constraint FKed3j3sr7527urtkvbcxu98i7y
   foreign key (outbound_order_id)
   references outbound_order_tb (id);

alter table outbound_order_tb
   add constraint FK6ckuftwdu5ebjie8avnbdo53j
   foreign key (customer_id)
   references customer_tb (id);

alter table outbound_order_tb
   add constraint FK3j6f0ur44syhfmbq1bnpntjsp
   foreign key (organization_id)
   references organization_tb (id);

alter table product
   add constraint FK9ll849ihkl8kgvxxiqwc7jxfr
   foreign key (organization_id)
   references organization_tb (id);

alter table receiving_inspection_tb
   add constraint FKoxgg8rtvk2stbkm3p4kd5ca27
   foreign key (inbound_line_id)
   references inbound_line_tb (id);

alter table receiving_inspection_tb
   add constraint FKou0wh3p09bks3gamp3ud1g4nc
   foreign key (inspector)
   references user_tb (id);

alter table return_inspection_tb
   add constraint FK10pymtrwab9uqep1iqwkigm9j
   foreign key (inspected_by)
   references user_tb (id);

alter table return_inspection_tb
   add constraint FKc4cw1hyeutcjim0x4extejwgu
   foreign key (return_order_id)
   references return_order_tb (id);

alter table return_line_tb
   add constraint FKm5h76uveue7uxagvpsi1fikys
   foreign key (return_order_id)
   references return_order_tb (id);

alter table return_order_tb
   add constraint FKsjrlrfxmgaua7o3605fl0mcem
   foreign key (organization_id)
   references organization_tb (id);

alter table return_order_tb
   add constraint FKemcwwtmjdg0bqli2nk1h14jvx
   foreign key (outbound_order_id)
   references outbound_order_tb (id);

alter table storage_location
   add constraint FK956y7ykytekn259p907onqkiw
   foreign key (warehouse_id)
   references warehouse (id);

alter table supplier
   add constraint FK1yciqy1hn5teycdssshe90rn8
   foreign key (organization_id)
   references organization_tb (id);

alter table user_role_tb
   add constraint FKnmoauoxv7a4vbs7qeabou8f3t
   foreign key (role_id)
   references role_tb (id);

alter table user_role_tb
   add constraint FKisjbqio044xk5cn4g6uviv9n6
   foreign key (user_id)
   references user_tb (id);

alter table user_tb
   add constraint FK3ue2aj7e6hyg70axixq0mpj
   foreign key (organization_id)
   references organization_tb (id);

alter table warehouse
   add constraint FKlnxrh3w0kqs1hw61oxwx93q4h
   foreign key (organization_id)
   references organization_tb (id);
