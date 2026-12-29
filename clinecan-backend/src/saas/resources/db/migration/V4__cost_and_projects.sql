alter table generation
    add column model text not null default 'DEMO',
    add column engine text not null default 'SIMULATION',
    add column cached_tokens integer not null default 0 check (cached_tokens between 0 and input_tokens),
    add column max_micros bigint not null default 12000 check (max_micros > 0),
    add column failure_reason text;
create index generation_dispatch on generation(started_at) where started_at is not null;

alter table account
    add column daily_micros bigint not null default 120000 check (daily_micros>=0),
    add column monthly_micros bigint not null default 1200000 check (monthly_micros>=0);
create table system_budget (
    id integer primary key check (id=1),
    daily_micros bigint not null check (daily_micros>=0),
    monthly_micros bigint not null check (monthly_micros>=0)
);
insert into system_budget values(1,12000000,120000000);

alter table project add column revision bigint not null default 0;
alter table payment_order
    add column next_check timestamptz not null default now()+interval '5 minutes',
    add column checks integer not null default 0;
create index due_payments on payment_order(next_check) where state='PENDING';
