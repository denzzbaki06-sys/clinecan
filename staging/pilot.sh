#!/usr/bin/env bash
# Local operator only. No cloud provider profiles, app credentials or public ports.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
export STAGE_SECRETS="${STAGE_SECRETS:-$HOME/.clinecan-pilot}"
export COMPOSE_PROJECT_NAME="${COMPOSE_PROJECT_NAME:-clinecan-pilot}"
[[ "$STAGE_SECRETS" = /* ]] || { echo "Use an absolute secrets path" >&2; exit 1; }
dc=(docker compose -f compose.yaml)
sql() { "${dc[@]}" exec -T db psql -X -qAt -v ON_ERROR_STOP=1 -U stage -d stage "$@"; }
participant() {
    case "$1" in founder|guest[1-5]) ;; *) exit 2;; esac
    test -f "$STAGE_SECRETS/$1-password"
    email="$1@example.invalid"
}
case "${1:-}" in
  init)
    case "${2:-}" in 3|4|5) ;; *) echo 'Choose 3, 4 or 5 guests' >&2; exit 2;; esac
    ./ops.sh init
    cd "$STAGE_SECRETS"
    chmod 600 htpasswd
    for ((i=0;i<=$2;i++)); do
      user="guest$i"
      if ((i==0)); then user=founder; fi
      openssl rand -hex 24 >"$user-password"
      printf '%s:%s\n' "$user" "$(openssl passwd -apr1 -stdin <"$user-password")" >>htpasswd
    done
    chmod 444 htpasswd
    ;;
  up)
    endpoint=${DOCKER_HOST:-$(docker context inspect --format '{{.Endpoints.docker.Host}}')}
    [[ "$endpoint" == unix://* ]] || { echo "Local Docker socket required" >&2; exit 1; }
    "${dc[@]}" config --format json | jq -e '
      .services as $s |
      ($s|keys)==["api","db","gateway","mailbox"] and
      ([$s[].ports[]?]|length)==1 and
      $s.gateway.ports[0].host_ip=="127.0.0.1" and
      $s.api.environment.SAAS_BETA_REQUIRED=="true" and
      $s.api.environment.SAAS_AI_MODE=="simulation" and
      $s.api.environment.SAAS_PAYMENTS_MODE=="disabled" and
      ($s.api.networks|keys)==["private"] and .networks.private.internal
    ' >/dev/null
    test -f "$STAGE_SECRETS/founder-password"
    "${dc[@]}" up -d --build
    for i in {1..60}; do
      if ./ops.sh check 2>/dev/null; then echo 'https://localhost:8443'; exit 0; fi
      sleep 2
    done
    ./ops.sh check
    ;;
  password)
    participant "${2:-}"
    cat "$STAGE_SECRETS/$2-password"
    ;;
  invite)
    participant "${2:-}"
    if [[ "$2" != founder ]]; then
      test "$(sql -c "select count(*) from account where email='founder@example.invalid' and verified and role='ADMIN'")" = 1
    fi
    test "$(sql -c "select count(*) from account where email='$email'")" = 0
    ./ops.sh invite "$email"
    ;;
  code)
    participant "${2:-}"
    # Only return an active verification code for the exact address. Never a reset code.
    inbox() { "${dc[@]}" exec -T gateway wget -qO- "http://mailbox:8025/api/v1/$1"; }
    id=$(inbox 'messages?limit=100' | jq -er --arg email "$email" \
      '[.messages[] | select(.To[0].Address==$email and (.Subject|test("E-postanı doğrula|Verify your email")))] | first.ID')
    [[ "$id" =~ ^[a-zA-Z0-9_-]+$ ]] || exit 1
    code=$(inbox "message/$id" | jq -er '.Text | gsub("\\r";"") | split("\n") | map(select(length>0)) | last')
    [[ "$code" =~ ^[A-Za-z0-9_-]{43}$ ]] || exit 1
    digest=$(printf %s "$code" | openssl dgst -sha256 -r | cut -d' ' -f1)
    test "$(sql -c "select count(*) from mail_token t join account a on a.id=t.owner where a.email='$email' and not verified and t.purpose='VERIFY' and t.digest='$digest' and t.expires_at>now()")" = 1
    printf '%s\n' "$code"
    ;;
  founder)
    # No user-supplied role or address. Require a fresh project with one verified invitee.
    result=$(sql <<'SQL'
begin;
lock table account in share row exclusive mode;
update account set role='ADMIN',session_version=session_version+1
where email='founder@example.invalid' and verified and role='USER'
and (select count(*) from account)=1
and exists(select 1 from beta_invite where email='founder@example.invalid' and used_at is not null)
returning role;
commit;
SQL
)
    [[ "$result" = ADMIN ]] || { echo "Expected only the verified founder in a fresh database" >&2; exit 1; }
    echo 'Sign in again.'
    ;;
  check|backup) ./ops.sh "$1" ;;
  stop) "${dc[@]}" stop ;;
  *) echo 'init 3|4|5, up, password NAME, invite NAME, code NAME, founder, check, backup, stop' >&2; exit 2;;
esac
