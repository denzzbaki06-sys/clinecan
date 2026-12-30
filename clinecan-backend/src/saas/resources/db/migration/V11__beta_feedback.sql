create table beta_feedback (
    id uuid primary key default gen_random_uuid(),
    owner uuid not null references account,
    request_id uuid not null,
    kind text not null check(kind in ('BUG','IDEA')),
    body text not null check(char_length(body) between 5 and 1500),
    state text not null default 'OPEN' check(state in ('OPEN','REVIEW','RESOLVED')),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique(owner,request_id)
);
create index feedback_history on beta_feedback(owner,created_at desc);
create index feedback_triage on beta_feedback(state,created_at desc,id);
