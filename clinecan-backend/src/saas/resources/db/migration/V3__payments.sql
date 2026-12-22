create table credit_pack (
    sku text primary key,
    title text not null,
    credits integer not null check (credits > 0),
    price_kurus integer not null check (price_kurus > 0),
    active boolean not null default true
);
insert into credit_pack(sku,title,credits,price_kurus) values
    ('START','Başlangıç',20,1990), ('PLUS','Plus',60,4990), ('PRO','Pro',150,9990);

create table payment_order (
    id uuid primary key,
    owner uuid not null references credit_wallet,
    request_id uuid not null,
    sku text not null references credit_pack,
    credits integer not null check (credits > 0),
    price_kurus integer not null check (price_kurus > 0),
    currency text not null default 'TRY' check (currency='TRY'),
    provider text not null check (provider in ('MOCK','IYZICO_SANDBOX')),
    state text not null check (state in ('CREATING','PENDING','FAILED','PAID','REFUND_PENDING','REFUNDED','CHARGEBACK')),
    checkout_token text unique,
    checkout_url text,
    payment_id text,
    created_at timestamptz not null default clock_timestamp(),
    paid_at timestamptz,
    unique(owner,request_id),
    unique(owner,id),
    unique(provider,payment_id),
    check ((state in ('PAID','REFUND_PENDING','REFUNDED','CHARGEBACK')) = (payment_id is not null))
);
create index order_history on payment_order(owner,created_at desc);
create table payment_event (
    id bigint generated always as identity primary key,
    order_id uuid not null references payment_order,
    kind text not null,
    actor uuid references account,
    reference text,
    occurred_at timestamptz not null default clock_timestamp(),
    unique(order_id,kind)
);
create unique index dispute_reference on payment_event(reference) where kind='CHARGEBACK';
create trigger immutable_payment_events before update or delete or truncate on payment_event
for each statement execute function reject_ledger_change();

alter table credit_wallet add column debt bigint not null default 0 check (debt>=0 and (debt=0 or balance=0));
alter table credit_transaction
    add column debt_after bigint not null default 0 check (debt_after>=0),
    add column order_id uuid,
    add foreign key(owner,order_id) references payment_order(owner,id),
    add unique(order_id,kind),
    drop constraint valid_entry,
    add constraint valid_entry check (
        (order_id is null and (
            (kind='WELCOME' and amount>0 and project_id is null and generation_id is null)
            or (kind='PROJECT' and amount<0 and project_id is not null)
            or (kind='HOLD' and amount<0 and project_id is null and generation_id is not null)
            or (kind='RELEASE' and amount>0 and project_id is null and generation_id is not null)))
        or (order_id is not null and project_id is null and generation_id is null and
            ((kind='PURCHASE' and amount>0) or (kind in ('REFUND','CHARGEBACK') and amount<0)))
    );
create unique index one_reversal on credit_transaction(order_id) where kind in ('REFUND','CHARGEBACK');

-- Provider exposure is independent from customer debits. Null means no usage report.
alter table generation add column provider_micros bigint check (provider_micros>=0);
update generation set provider_micros=cost_micros where cost_micros>0;
create index provider_attempts on generation(owner,started_at) where started_at is not null;
