#!/usr/bin/env bash
# Run on a trusted workstation. Store secrets and snapshots outside the checkout.
set -euo pipefail
umask 077
: "${STAGE_SECRETS:?Use a private directory outside the repository}"
export STAGE_SECRETS
STAGE_SECRETS=$(python3 -c 'import os; print(os.path.realpath(os.environ["STAGE_SECRETS"]))')
cd "$(dirname "$0")"
case "$STAGE_SECRETS/" in "$(cd .. && pwd -P)"/*) echo "Use an external directory" >&2; exit 1;; esac
compose=(docker compose -f compose.yaml)
db() { "${compose[@]}" exec -T db "$@"; }
sql() { db psql -X -v ON_ERROR_STOP=1 -U stage -d stage "$@"; }
case "${1:-}" in
  init)
    mkdir -m 700 "$STAGE_SECRETS"
    cd "$STAGE_SECRETS"
    openssl rand -hex 32 | tr -d '\n' >db-password
    openssl rand -hex 24 >operator-password
    printf 'operator:%s\n' "$(openssl passwd -apr1 -stdin <operator-password)" >htpasswd
    openssl req -x509 -newkey rsa:3072 -days 30 -nodes -subj /CN=localhost \
      -addext 'subjectAltName=DNS:localhost,IP:127.0.0.1' -keyout tls.key -out certificate.pem 2>/dev/null
    # Compose mounts these single files into containers running with different UIDs.
    chmod 444 db-password htpasswd
    ;;
  invite)
    address=${2:?Email required}
    code=$(openssl rand -hex 32)
    digest=$(printf '%s' "$code" | openssl dgst -sha256 -r | cut -d' ' -f1)
    sql -q -v email="$address" -v digest="$digest" <<'SQL'
insert into beta_invite(email,digest,expires_at) values(lower(trim(:'email')),:'digest',now()+interval '48 hours')
on conflict(email) do update set digest=excluded.digest,expires_at=excluded.expires_at,used_at=null;
SQL
    printf '%s\n' "$code"
    ;;
  check)
    url=https://127.0.0.1:8443/api/saas/csrf
    opts=(--max-time 8 --cacert "$STAGE_SECRETS/certificate.pem" -sS)
    test "$(curl "${opts[@]}" -o /dev/null -w '%{http_code}' "$url")" = 401
    printf 'user = "operator:%s"\n' "$(cat "$STAGE_SECRETS/operator-password")" |
      curl "${opts[@]}" -K - -f "$url" | jq -e '.token | length > 0' >/dev/null
    sql -Atc "select state,count(*) from generation group by state"
    test "$(sql -Atc "select count(*) from generation where (state in ('RUNNING','QUEUED') and created_at<now()-interval '10 minutes') or (engine='OPENAI' and started_at is not null and provider_micros is null and not exists(select 1 from provider_invoice i where i.job=generation.id))")" = 0
    ;;
  backup)
    file=$(mktemp "$STAGE_SECRETS/backup-XXXXXXXX")
    db pg_dump -Fc -U stage stage >"$file"
    db pg_restore -l <"$file" >/dev/null
    mv "$file" "$file.dump"
    echo "$file.dump"
    ;;
  restore-test)
    target="drill_$(openssl rand -hex 8)"
    db createdb -U stage "$target"
    trap 'db dropdb -U stage "$target"' EXIT
    db pg_restore -U stage --exit-on-error --no-owner -d "$target" <"${2:?Dump path required}"
    db psql -U stage -d "$target" -v ON_ERROR_STOP=1 <<'SQL'
select count(*) from account;
select count(*) from credit_wallet;
select count(*) from beta_invite;
do $$
begin
  if exists (
    select 1 from credit_wallet w left join credit_transaction t on t.owner=w.owner
    group by w.owner having w.balance-w.debt <> coalesce(sum(t.amount),0)
  ) or exists (
    select 1 from account a left join credit_wallet w on w.owner=a.id where w.owner is null
  ) then raise exception 'Restored wallet reconciliation failed';
  end if;
end $$;
SQL
    ;;
  *) echo "Usage: $0 init | invite EMAIL | check | backup | restore-test DUMP" >&2; exit 2;;
esac
