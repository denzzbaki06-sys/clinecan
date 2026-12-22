create table account (
    id uuid primary key,
    email varchar(254) not null unique check (email = lower(email)),
    display_name varchar(80) not null,
    password_hash varchar(100) not null,
    role varchar(10) not null check (role in ('USER','ADMIN'))
);
create table credit_wallet (
    owner uuid primary key references account,
    balance bigint not null check (balance >= 0)
);
create table project (
    id uuid primary key,
    owner uuid not null references account,
    request_id uuid not null,
    name text not null,
    prompt text not null,
    files text not null,
    created_at timestamptz not null,
    unique(owner, request_id),
    unique(owner, id)
);
create index project_history on project(owner, created_at desc);
create table credit_transaction (
    id uuid primary key,
    owner uuid not null references credit_wallet,
    amount bigint not null,
    balance_after bigint not null check (balance_after >= 0),
    kind varchar(16) not null,
    project_id uuid unique,
    created_at timestamptz not null,
    foreign key (owner, project_id) references project(owner, id),
    check ((kind = 'WELCOME' and amount > 0 and project_id is null)
        or (kind = 'PROJECT' and amount < 0 and project_id is not null))
);
create unique index single_gift on credit_transaction(owner) where kind = 'WELCOME';
create index credit_history on credit_transaction(owner, created_at desc);
create function reject_ledger_change() returns trigger language plpgsql as $$
begin
    raise exception 'Credit history is append only';
end $$;
create trigger immutable_history before update or delete or truncate on credit_transaction
for each statement execute function reject_ledger_change();
