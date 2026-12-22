alter table account
    add column verified boolean not null default false,
    add column session_version bigint not null default 0,
    add column daily_limit bigint not null default 10 check (daily_limit >= 0),
    add column monthly_limit bigint not null default 100 check (monthly_limit >= 0);

create table mail_token (
    owner uuid references account not null,
    purpose text not null check (purpose in ('VERIFY','RESET')),
    digest text not null unique,
    expires_at timestamptz not null,
    primary key (owner, purpose)
);

create table generation (
    id uuid primary key,
    owner uuid not null references credit_wallet,
    request_id uuid not null,
    prompt text not null,
    state text not null check (state in ('QUEUED','RUNNING','COMPLETED','FAILED','CANCELLED')),
    reserved integer not null check (reserved > 0),
    charged integer not null default 0 check (charged between 0 and reserved),
    input_tokens integer not null default 0 check (input_tokens >= 0),
    output_tokens integer not null default 0 check (output_tokens >= 0),
    cost_micros bigint not null default 0 check (cost_micros >= 0),
    created_at timestamptz not null default clock_timestamp(),
    started_at timestamptz,
    finished_at timestamptz,
    project_id uuid unique,
    unique(owner, request_id),
    unique(owner, id),
    foreign key(owner, project_id) references project(owner, id),
    check ((state = 'COMPLETED') = (project_id is not null)),
    check ((state = 'COMPLETED') = (charged > 0))
);
create index generation_queue on generation(created_at) where state = 'QUEUED';
create index generation_lease on generation(started_at) where state = 'RUNNING';
create index generation_history on generation(owner, created_at desc);

alter table credit_transaction
    drop constraint credit_transaction_check,
    add column generation_id uuid,
    add foreign key(owner, generation_id) references generation(owner,id),
    add unique(generation_id, kind),
    add constraint valid_entry check (
        (kind = 'WELCOME' and amount > 0 and project_id is null and generation_id is null)
        or (kind = 'PROJECT' and amount < 0 and project_id is not null)
        or (kind = 'HOLD' and amount < 0 and project_id is null and generation_id is not null)
        or (kind = 'RELEASE' and amount > 0 and project_id is null and generation_id is not null)
    );
