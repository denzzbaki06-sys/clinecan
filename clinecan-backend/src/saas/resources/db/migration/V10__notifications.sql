alter table account add column mail_language varchar(2) not null default 'tr' check(mail_language in ('tr','en')),
    add column billing_mail boolean not null default true;

-- No addresses, message bodies, SMTP responses or raw tokens in this table.
create table mail_delivery (
    id uuid primary key default gen_random_uuid(),
    owner uuid not null references account,
    kind text not null check(kind in ('VERIFY','RESET','WELCOME','SECURITY','PAID','REFUNDED','CHARGEBACK')),
    order_id uuid references payment_order,
    credits integer,
    state text not null default 'QUEUED' check(state in ('QUEUED','SENDING','ACCEPTED','FAILED','UNKNOWN','SKIPPED')),
    created_at timestamptz not null default now(),
    attempted_at timestamptz,
    unique(order_id,kind)
);
create index mail_queue on mail_delivery(created_at) where state='QUEUED';
create index mail_usage on mail_delivery(attempted_at);
create index mail_user on mail_delivery(owner,kind,attempted_at);
