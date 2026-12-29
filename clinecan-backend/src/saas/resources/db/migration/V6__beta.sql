create table beta_invite (
    email text primary key,
    digest text not null unique check(length(digest)=64),
    expires_at timestamptz not null,
    used_at timestamptz
);

-- Prior releases overwrote provider estimates with customer tariffs.
-- Retain the old ledger value and reconstruct only known metered model usage.
alter table generation add column provider_max bigint check(provider_max > 0);
update generation set provider_max=max_micros;
update generation set provider_micros=ceil((
    (input_tokens-cached_tokens)::numeric * case model when 'ADVANCED' then 2500 else 750 end +
    cached_tokens::numeric * case model when 'ADVANCED' then 250 else 75 end +
    output_tokens::numeric * case model when 'ADVANCED' then 15000 else 4500 end
)/1000)
where model in ('ADVANCED','ECONOMY') and provider_micros is not null and input_tokens+output_tokens>0;

-- Reconciliation is separate from both token estimates and customer credits.
create table provider_invoice (
    job uuid primary key references generation(id),
    reference text not null unique check(length(reference) between 1 and 120),
    billed_micros bigint not null check(billed_micros >= 0),
    recorded_at timestamptz not null default now()
);
