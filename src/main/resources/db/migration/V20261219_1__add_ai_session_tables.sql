-- AI 도우미(#30) 대화 저장 테이블. spring-ai-session-jdbc 2.1.0의 schema-mysql.sql과 같은 구조다.
create table AI_SESSION (
    id            varchar(255)  collate utf8mb4_bin not null primary key,
    created_at    datetime(6)   not null,
    expires_at    datetime(6),
    metadata      longtext      not null,
    event_version bigint        not null default 0,
    index idx_ai_session_expires_at (expires_at)
);

create table AI_SESSION_INDEX (
    session_id    varchar(255)  collate utf8mb4_bin not null,
    attr_name     varchar(255)  collate utf8mb4_bin not null,
    attr_value    varchar(512)  collate utf8mb4_bin not null,
    primary key (session_id, attr_name),
    index idx_ai_session_index_name_value (attr_name, attr_value),
    constraint fk_ai_session_index_session
        foreign key (session_id) references AI_SESSION (id) on delete cascade
);

create table AI_SESSION_EVENT (
    seq             bigint        not null auto_increment,
    id              varchar(255)  collate utf8mb4_bin not null primary key,
    session_id      varchar(255)  collate utf8mb4_bin not null,
    timestamp       datetime(6)   not null,
    event_type      varchar(64)   not null default 'MESSAGE',
    message_type    varchar(20),
    message_content longtext,
    payload         longtext      not null,
    synthetic       tinyint(1)    not null default 0,
    metadata        longtext      not null,
    unique key uq_ai_session_event_seq (seq),
    index idx_ai_session_event_session_seq (session_id, seq),
    index idx_ai_session_event_session_type_seq (session_id, event_type, seq),
    constraint fk_ai_session_event_session
        foreign key (session_id) references AI_SESSION (id) on delete cascade
);
