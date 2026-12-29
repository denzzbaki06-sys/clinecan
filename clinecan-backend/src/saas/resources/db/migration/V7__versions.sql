create table project_version (
    project_id uuid not null references project on delete cascade,
    revision bigint not null,
    files text not null,
    instruction varchar(500) not null,
    saved_at timestamptz not null default now(),
    primary key(project_id,revision)
);
