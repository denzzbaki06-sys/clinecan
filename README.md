# Clinecan — Phase 4.1

[Private beta staging, backup and bounded provider tests](staging/BETA.md)

Sen söyle, Can kodlasın. ☕️

Existing React/TypeScript/Vite coffee workspace and Java 21 / Spring Boot 4.1.1 backend, now with disposable Docker builds, bounded repair, and live SSE progress. OpenAI Java SDK remains 4.69.3. The public demo runs without a database. The separate SaaS profile adds accounts and a test credit store.

## Architecture

`POST /api/agent/executions` creates a bounded asynchronous execution. `AgentService` still performs ANALYZE → PLAN → GENERATE → VALIDATE through the existing provider-independent `LlmClient`. `ExecutionService` then invokes `SandboxService`, prepares an artifact, and, only for LLM compilation failures, diagnoses and requests up to two structured `RepairPatch` responses before rebuilding.

`OpenAiLlmClient` uses Responses Structured Outputs. Original prompt, specification and plan reach GENERATE. REPAIR receives specification, plan, current files and sanitized diagnostics; only replacement files from the existing manifest are accepted. Merged output passes full manifest, content and dependency validation again. Public DEMO only validates generated source. Authenticated private DEMO can build in Docker.

The old `POST /api/agent/run` is deliberately preserved as the synchronous, **static-only** compatibility API. The frontend uses the new executions API. `/capabilities` distinguishes these paths.

| Endpoint | Behavior |
| --- | --- |
| `POST /api/agent/executions` | 202 with UUID and current snapshot; 429 at capacity |
| `GET /api/agent/executions/{id}` | Current/final state, safe events, source result, build and artifact metadata |
| `GET /api/agent/executions/{id}/events` | SSE `progress` events with ordered IDs, then `complete` snapshot and close |
| `DELETE /api/agent/executions/{id}` | Cancel and interrupt work; container cleanup runs in finally |
| `GET /api/agent/executions/{id}/artifact` | Successful build ZIP as download-only attachment |

SSE replays events after `Last-Event-ID`; connection errors use native reconnect plus final-state recovery. Frontend deduplicates sequence IDs, updates Agent and Terminal live, supports cancellation, and keeps build results in its bounded in-memory history. Four subscribers per execution, 100 events maximum, 20 retained executions, 20-minute retention, 15-minute execution deadline. Cleanup runs every 30 seconds. No persistence across restart.

## Controlled Docker sandbox

Build the **trusted toolchain** once from the repository's `sandbox/` directory:

```sh
docker build -t clinecan-sandbox:phase3 sandbox
```

Image preparation uses Node 24 bookworm-slim and a committed npm lockfile. `npm ci --ignore-scripts` installs only pinned React/ReactDOM 19.3.0, TypeScript 6.0.2, Vite 8.3.1, plugin-react 6.1.1 and React types, plus their locked transitive dependencies. This networked preparation never receives generated projects or API credentials. Per-project builds do **not** install packages or have network access.

The per-project container receives only validated generated files via a read-only temporary `/input` bind. Source is copied into disposable tmpfs. It runs the image-owned `build.sh`, fixed TypeScript compiler and fixed Vite configuration; generated `package.json` commands, Vite config and tsconfig are not executed as build instructions. Only source under `src/` is typechecked; Vite handles the project index/asset imports. No generated shell command is passed to the host or blindly executed.

Dependency metadata is allowlisted. Unsupported packages, URL/file/git dependencies, lifecycle hooks, workspaces, overrides and arbitrary scripts are rejected. Accepted semver metadata does not choose installed versions: the curated image is authoritative. Generated projects needing other libraries must be simplified or the trusted preset deliberately extended by the developer.

Default constraints:

- UID/GID 1000, read-only root, all capabilities dropped, no-new-privileges, default Docker seccomp.
- Network `none`, no published ports, no privileged/host-network mode.
- 512 MiB memory, equal memory+swap limit (no extra swap), 1 CPU, 128 PIDs, 256 open files.
- `/workspace` 256 MiB tmpfs and `/tmp` 64 MiB tmpfs; nosuid/nodev.
- Build timeout 90 seconds (configurable 1–120); Docker startup 15 seconds, export/cleanup 10 seconds each.
- Docker stdout/stderr capture 16k bytes each; returned diagnostics at most 8k characters each. Excess log data is drained and discarded.
- Docker logging disabled; no home, Docker socket, Git/SSH credentials, app repository, API key or application environment mounted/passed into the container.
- `finally` forcibly removes the named container and deletes its temporary input tree without following symlinks. Containers also self-expire after 600 seconds. Startup removes abandoned generated-only directories older than 30 minutes.

Build results include success, exit code, bounded/sanitized stdout/stderr, duration, category and truncation flag. Only compilation failures enter repair; infrastructure, policy and timeout failures stop. Maximum two repair calls and three builds per execution. SDK automatic retries remain disabled.

## Preview and artifacts

**Executable browser preview is intentionally not enabled.** The existing metadata preview remains. A trusted exporter reads only regular output files, rejects symlinks and unsafe names, and bounds output to 64 files, 1 MB per file and 2 MB total. Backend validates paths again and produces an in-memory ZIP. Generated artifacts are never unpacked/executed on the host.

ZIP responses use `attachment`, `application/octet-stream`, `nosniff`, `Cache-Control: no-store`, and a restrictive CSP. No generated HTML/JavaScript is injected into Clinecan, no iframe shares its origin, and no browser security setting was weakened. The UI labels the result as a real successful build plus a downloadable artifact, not a running app.

A dedicated, separately isolated preview origin remains future work. Downloaded artifacts are untrusted code and are not automatically launched.

## Configuration

Spring Boot reads exported environment variables; `.env.example` is documentation, not automatically loaded. Keys stay server-side. Do not use a `VITE_*` variable for an LLM key.

| Variable | Default / bounds |
| --- | --- |
| `CLINECAN_LLM_API_KEY` | ignored in public mode. In private mode empty → DEMO, present → LLM |
| `CLINECAN_LLM_MODEL` | `gpt-4o-mini`, configurable Responses/Structured Outputs model |
| `CLINECAN_LLM_ENDPOINT` | `https://api.openai.com/v1`; legacy full endpoint paths normalized |
| `CLINECAN_LLM_TIMEOUT_SECONDS` | 45, maximum 60 per provider request |
| `CLINECAN_SANDBOX_ENABLED` | true; false returns explicit SANDBOX_DISABLED on new executions |
| `CLINECAN_SANDBOX_IMAGE` | `clinecan-sandbox:phase3`; trusted prebuilt local image, pull disabled |
| `CLINECAN_SANDBOX_TIMEOUT_SECONDS` | 90, range 1–120 |
| `CLINECAN_SANDBOX_MAX_MEMORY_MB` | 512, range 256–2048 |
| `CLINECAN_SANDBOX_MAX_CPUS` | 1, range 0.25–2 |
| `CLINECAN_SANDBOX_MAX_CONCURRENT` | 2, range 1–4; immediate 429, no unbounded queue |
| `CLINECAN_REPAIR_MAX_ATTEMPTS` | 2, range 0–2 |
| `VITE_AGENT_API_URL` | `http://localhost:8080/api/agent/run` in development only. Set explicitly for production |

The default is public static demo on loopback. Railway explicitly selects public mode on its external interface. The browser is a public demo client. Never put an access token or provider key in Vercel.

Private server-to-server use only: set `CLINECAN_ACCESS_MODE=private` and `CLINECAN_ACCESS_TOKEN` to a fresh random 32-byte hex secret. Send `Authorization: Bearer <token>` on all API requests including SSE. Use TLS or loopback. Missing or weak configuration stops private startup. Keep the private service isolated from public traffic and use a separate provider key. The browser does not store private credentials.

Each backend instance accepts 20 POST requests shared across both generation endpoints and 300 non-POST requests per rolling minute, excluding preflight. Excess requests return 429 with Retry-After. The budget is shared, resets on restart and does not trust forwarded IP headers. For multi-instance deployments add gateway limits. Public demo execution IDs grant access to temporary results. Do not submit sensitive data.

## Run and verify

This Mac defaults to Java 11; select Java 21 explicitly:

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
cd clinecan-backend
./mvnw verify
# Separate opt-in real Docker tests; no OpenAI calls:
./mvnw -Dtest=DockerSandboxIT test
"$JAVA_HOME/bin/java" -jar target/backend-0.0.1-SNAPSHOT.jar
```

In another terminal:

```sh
cd frontend
npm test
npm run lint
npm run build
npm run dev -- --port 5174 --strictPort
```

### Deployment and connectivity

- Vercel root directory: `frontend`. Set the public build variable `VITE_AGENT_API_URL=https://<active-service-domain>/api/agent/run` and redeploy. Missing production configuration disables submission. Do not put credentials in this URL.
- Railway root directory: `/clinecan-backend`, configuration file path `/clinecan-backend/railway.json`. Use Java 21. The service binds to the Railway port and listens externally only with the Railway start command. Keep local defaults on loopback.
- Attach the public domain to the running service and check `GET /api/agent/readiness` from the allowed frontend origin. A Railway fallback 404 (“Application not found”) requires fixing the domain mapping or replacing the stale Vercel API URL. A successful deployment status alone does not verify routing.
- The browser refreshes readiness every 30 seconds and on reconnection. LLM configuration does not verify provider connectivity. Docker status is independent. For Railway set `CLINECAN_ACCESS_MODE=public`, `CLINECAN_SANDBOX_ENABLED=false`, remove provider keys and tokens, and leave the Docker socket unmounted. Public mode never constructs the Docker service or selects an AI provider. CORS is not authentication.
- CI checks pull requests and main, including the production UI against a local demo server, then a separate real Docker build. It does not deploy to production. To reproduce the UI check, run the hosted demo on port 18080, build with `VITE_AGENT_API_URL=http://127.0.0.1:18080/api/agent/run`, serve the build on localhost:5173 and run `python3 scripts/readiness-smoke.py` with Playwright and Chrome installed.


No OpenAI key was present and no real OpenAI request was made. For a later single smoke execution, define the key privately in your own shell, select Java 21, build the backend/image, and run from repository root:

```sh
python3 scripts/smoke-test.py
# No-cost real Docker alternative:
python3 scripts/smoke-test.py --demo
```

The script never prints the key, starts its own backend on 18082, refuses an occupied port, and shuts down afterward. With no key, the default test skips. Live mode makes one execution (up to three stage requests); repairs are disabled to avoid additional paid calls. DEMO smoke verified COMPLETED, real build success and a 69,768-byte artifact.

## Security limits and remaining work

This is a **development sandbox, not a perfect security boundary**. Docker shares the host/VM kernel, the backend controls a privileged Docker daemon, and container/runtime/dependency vulnerabilities remain possible. The image is locally trusted; maintain and scan it, pin its image ID for stronger reproducibility, and update the floating Node base deliberately. The preset blocks arbitrary dependencies and build configuration and has no install network during untrusted builds.

Abrupt machine/daemon failure can defer container/file cleanup until self-expiry or the next startup. Cleanup depends on Docker/filesystem availability. In-memory state/artifacts disappear on restart and expire after retention. Compiler diagnostics are untrusted, size-limited and sanitized before repair; this reduces prompt-injection exposure but cannot eliminate it. Repairs are always revalidated. A passed build is not proof of functional correctness or application security.

Existing path traversal, duplicate/collision, install-hook, prompt and generated-content limits remain enforced. Source stays data until the isolated worker builds it. Safe metadata Preview executes nothing. Private access is for one trusted operator. There are no end-user accounts.

For the interview demo: prebuild the toolchain; run the no-cost smoke; show live DEMO generation, build and artifact; demonstrate the real TypeScript failure/repair fixture tests separately; disclose that live OpenAI was not tested. If you later opt into one live smoke, choose an account-available model and keep the key only in the backend environment. A separate preview origin with restrictive iframe/CSP and independently hardened worker is the next focused step.

Docker reference: [runtime controls](https://docs.docker.com/engine/containers/run/) and [resource limits](https://docs.docker.com/engine/containers/resource_constraints/).

## SaaS generation and credits

The default Maven build, Render Blueprint and Vercel settings remain the public demo.
The SaaS build uses a separate database and same-origin browser sessions. It is a
prototype for local testing. No real payments, paid AI calls or code execution are enabled.

### Local setup

Use Java 21, Node 24 and a **disposable** PostgreSQL 17 database. For example,
from the repository root in Bash, run the following in one terminal.

```sh
export SPRING_DATASOURCE_PASSWORD="$(openssl rand -hex 24)"
export SPRING_DATASOURCE_USERNAME=postgres
export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:55432/phase1
docker run -d --name clinecan-phase1 -p 127.0.0.1:55432:5432 \
  -e POSTGRES_DB=phase1 -e POSTGRES_PASSWORD="$SPRING_DATASOURCE_PASSWORD" postgres:17-alpine
cd clinecan-backend
./mvnw verify
./mvnw -Psaas verify
SPRING_PROFILES_ACTIVE=saas SERVER_SERVLET_SESSION_COOKIE_SECURE=false \
  java -jar target/saas/clinecan-saas.jar
```

In a second terminal run `cd frontend && npm ci && VITE_SAAS=true npm run dev`.
Open http://localhost:5173. Vite proxies /api/saas to the loopback backend on 8080.
A deployed build needs HTTPS and the same reverse proxy on its own origin.
Keep the Secure cookie default outside local HTTP tests. Never store database
credentials in Vite variables, committed configuration or browser storage.

The first verify runs public/private demo tests. The second runs the isolated
SaaS suite with Flyway migrations and real concurrent transactions. Tests insert
accounts and projects. Use a fresh database for non-test use. CI also runs
`scripts/saas-smoke.py` against a production dashboard build on port 5174.

### Account and credit rules

- GET /api/saas/csrf supplies a token for the X-CSRF-TOKEN header on writes.
  Register with JSON email, name and password (12–128 characters). Login uses
  form fields email and password. Spring Security rotates the session ID on login.
  Sessions are server-local, expire after 30 idle minutes and end on POST logout.
- New accounts are USER. ADMIN grants read-only GET /api/saas/admin/stats.
  Admins also have access to usage reports and spending limits.
  A trusted database operator can assign ADMIN via the account role column.
  Role changes take effect on the next login. Invalidate active sessions when
  revoking privileges. No default administrator or public elevation route exists.
- GET /api/saas/me returns profile, wallet, recent jobs and histories. PUT
  updates the name. GET projects/{id} returns the owner's files. The public
  agent routes are denied in the SaaS service.

### Mail and recovery

Use a local SMTP inbox such as Mailpit on 127.0.0.1:1025. For a production relay
configure SPRING_MAIL_HOST, SPRING_MAIL_PORT, SPRING_MAIL_USERNAME,
SPRING_MAIL_PASSWORD, SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH,
SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE,
SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_REQUIRED and SAAS_MAIL_FROM using
runtime settings. Never commit credentials. The browser smoke test runs its
own loopback SMTP sink and requires a free port 1025.

All accounts including migrated users must verify their email before generating.
Registration sends a code. Signed-in users can POST /api/saas/resend.
POST verify consumes a token. POST forgot accepts email and returns 202 without
revealing account existence. POST reset takes token and password, invalidating
old sessions on their next request. Tokens are purpose-specific, hashed, single
use and valid for 15 minutes. Retry mail after one minute if necessary.

### Queue, accounting and simulations

- POST /api/saas/projects takes prompt and requestId (UUID), returning a job
  with HTTP 202. Retry with the same key and prompt. A changed prompt is
  rejected. GET jobs lists the last 100 jobs. POST jobs/{id}/cancel releases
  queued or running work. Cancellation prevents publication and billing. A
  running provider call may still finish, with usage recorded for admins.
- Each account starts with 3 non-monetary credits. Admission requires the selected model’s maximum
  in available credits. The wallet lock protects admission, duplicate checks and
  UTC daily/monthly limits (10/100 by default). Active holds count toward
  the window in which the job was submitted. Admins can change caps via
  PUT admin/limits/{owner} with daily and monthly integers. Zero blocks new
  jobs. GET admin/usage reports cumulative usage and simulated cost per user.
- PostgreSQL workers claim one job with SKIP LOCKED, commit, then call the
  fake provider outside all transactions. The result transaction releases
  the full hold and records a separate final debit and project on success.
  Failure, cancellation, or usage above the reservation incurs no debit.
  A worker reclaims a stale running job after five minutes by failing it and
  releasing its hold. No automatic provider retry occurs. Existing Phase 1
  projects are retained without inventing historical token costs.
- The fake model counts non-whitespace sequences in the prompt and each
  generated file path and content. Its reported input/output units cost 2/4
  simulated micro-USD each. Round the total up to one credit per 4000
  micro-USD (minimum 1). These are test prices and model-specific counts.
  Paid inference is disabled.
- Use separate non-owner runtime and migration roles in shared deployments.
  Before commercial release add shared session storage, trusted proxy-aware
  abuse controls and a monitored email delivery queue. Login throttling
  currently uses the direct peer address per process.

## Phase 3 · Payment and credit store

The store is available only in the separate SaaS dashboard. Deployment of the
public Vercel and Render demo does not require payment settings. Use a dedicated
test database per provider. Never reuse simulation wallets for live sales.

### Test modes

- Payments default to disabled. For loopback test orders set
  `SPRING_PROFILES_ACTIVE=saas,local` and `SAAS_PAYMENTS_MODE=mock`. Verify an email, open
  **Kredi mağazası**, select a pack, then approve a simulated payment. There
  is no card form. The browser test covers this path.
- To test hosted checkout, set `SAAS_PAYMENTS_MODE=iyzico-sandbox`,
  `SAAS_PAYMENTS_API_KEY`, `SAAS_PAYMENTS_SECRET` and
  `SAAS_PAYMENTS_CALLBACK=https://<test-host>/api/saas/payments/callback`
  on the backend only. Use sandbox credentials and a public HTTPS test origin
  that proxies /api/saas and serves the dashboard at /. The iyzipay SDK is
  pinned to https://sandbox-api.iyzipay.com and sends synthetic buyer data.
  Enter only test cards on the iyzico-hosted form. No live mode exists.
- Enable [V3 webhook signatures](https://docs.iyzico.com/en/advanced/webhook)
  in the merchant sandbox and register
  `https://<test-host>/api/saas/payments/webhook`. The two inbound POST routes
  are the only CSRF exceptions. The callback token only initiates server-side
  retrieval. A successful HPP notice must also have a valid signature, matching
  payment ID and matching order. The signed retrieval must confirm SUCCESS,
  approved fraud status, token, conversation, basket, TRY and both amounts.
  From payment history, retry verification if delivery was interrupted.
- Tests exercise SDK calls with mocked transport and signed fixtures. For
  external acceptance, complete a sandbox checkout, replay its notification,
  check the single purchase entry and perform a full sandbox refund. Do not
  log checkout tokens, raw provider responses, credentials or card data.

### Accounting

- The backend catalog table `credit_pack` controls active SKUs, integer credits
  and integer kuruş. Test prices are Starter 20 credits for 99.90 TRY, Plus 60 for 249.90
  and Pro 150 for 549.90. Update through admin pricing. Existing orders keep their snapshot.
  The client sends sku, a stable requestId UUID and the displayed price and credits for stale quote detection.
- PaymentOrder and PaymentEvent are PostgreSQL tables `payment_order` and
  `payment_event`. A locked order transition, wallet posting and append-only
  event commit together. Uniqueness protects retry keys, provider payment IDs,
  purchases and reversals. SDK calls occur outside wallet transactions.
- Admin **Satışlar** shows all-time test totals by provider in TRY, before
  fees. Net excludes completed refunds and chargebacks. A pending refund
  counts as paid until confirmed. Only full reversals are supported. If the
  SDK result is ambiguous, verify in the merchant panel before recording a
  confirmed refund with its reference. Never automatically retry a payout.
  Chargebacks are manually recorded by an admin from a confirmed dispute
  reference, not inferred from a checkout failure. If credits were already
  used, debt offsets subsequent inflows before they become spendable.
- Provider-reported micro-USD is tracked separately from credit pricing.
  Failed and cancelled jobs count even when all customer credits are returned.
  A missing bill is reported as unknown. The fake provider simulates bills.
  Dispatch caps per account are 10/day and 100/month, including cancellations.
  Reported spend of 120000 daily or 1200000 monthly micro-USD also stops
  new starts. A separate global guard allows at most 1000/day and 10000/month.
  Windows use UTC.

## Phase 4 · Cost controls and isolated staging

The default provider simulates usage. GET /api/saas/models lists the available
quotes. Send model ECONOMY or ADVANCED with a project request. Omitting model
selects the legacy DEMO simulation. Keep the same model on retries.

| Model snapshot | USD per million input / cached / output | Maximum output | Credit hold |
|---|---|---:|---:|
| [GPT-5.4 mini](https://developers.openai.com/api/docs/models/gpt-5.4-mini) | 0.75 / 0.075 / 4.50 | 2048 | 3 |
| [GPT-5.4](https://developers.openai.com/api/docs/models/gpt-5.4) | 2.50 / 0.25 / 15 | 2400 | 12 |

The Responses adapter requires explicit openai mode and a backend-only
saas.ai.key. Keep it disabled. Recheck ModelRate against standard pricing
before any rollout. Preflight caps input at 3072 / 4096 tokens. Reserve at full
uncached rates, then subtract cached tokens from ordinary input and bill
them at the cached rate. Round up to micro-USD and then to credits at
4000 micro-USD per credit. UTC spend checks serialize on system_budget
(default global USD 12/day and 120/month). Outstanding holds and unresolved
bills consume headroom across windows even after wallet refunds. Investigate
unknown charges against provider records before releasing capacity.
Admin finance separates simulations and estimates gross margin using
saas.finance.try-per-usd (illustrative 40), excluding tax and unknowns.

Pending sandbox orders with checkout tokens receive up to 24 scheduled
verification attempts with backoff. Admins can recheck pending orders.
Investigate missing tokens and inconclusive outcomes with the provider.

Owners can edit existing files and download a ZIP. Preview runs on demand
in a sandboxed browser frame for standalone HTML or the simulated App.tsx
template. External dependencies and arbitrary build scripts are unsupported.
Treat downloaded code as untrusted.

### Private staging

Set STAGE_SECRETS to an absolute directory outside the repository containing
htpasswd (Nginx Basic Auth hashes), certificate.pem, tls.key and db-password
(no trailing newline). Restrict permissions while allowing the corresponding
container users to read their files. Use a dedicated test host and database.

```sh
docker compose -f staging/compose.yaml config -q
docker compose -f staging/compose.yaml up --build
```

Access HTTPS on loopback port 8443 through a trusted tunnel. The private
Mailpit inbox is accessible only inside the isolated network.
The API and PostgreSQL use an internal network. This stack runs simulated
AI with checkout disabled and leaves the public Render Blueprint unchanged.

### Commercial test assumptions

New accounts receive 3 Free credits once. Existing balances are unchanged.
UTC credit limits and dispatch counts start at 10/day and 100/month.
Each rises to at least the total credits in paid, unreversed orders.
Refunds and chargebacks remove that uplift. Manual credit caps take precedence.
Provider budgets per user scale to at least 4000 micro-USD per purchased
credit, subject to the global cap. These are one-time packs, not subscriptions.

Admin pricing uses integer kuruş, USD per million tokens multiplied by 1000,
and basis points. Published model rates are floors. Existing orders and
queued quotes retain their prices. Drain legacy jobs before migration.
The UI sends the displayed hold and checkout figures to detect stale quotes.
A successful job costs 1 credit up to its hold. Invalid output releases credits
while retaining measured costs. Simulation profit deducts estimated commission
(300 bp), simulated API plus exchange spread (100 bp) and all-time server
expense (default 0). The separate real scenario has zero live sales and
deducts server and measured OpenAI expenses with spread. Do not add scenarios.

The full-stack selector prefixes the prompt with [FULLSTACK]. The Responses
adapter accepts fixed JSON fields for index.html, style.css, app.js and optional
server.mjs. Preview is frontend-only. The offline full-stack sample always
returns a task list with a Node API. Review downloaded files before use.

### Optional staging provider overlay

The base stack remains offline. Validate the separate outbound overlay with
`docker compose -f staging/compose.yaml -f staging/provider-tests.yaml config -q`.
Mount ai-key, sandbox-key and sandbox-secret through STAGE_SECRETS outside
Git (empty files for unused providers). Restrict outbound HTTPS at the host
to approved provider endpoints. Both integrations default off in the overlay.
Only after separate approval, STAGE_AI_MODE controls OpenAI, STAGE_CHECKOUT
supports iyzico-sandbox, and STAGE_CALLBACK specifies the sandbox HTTPS
callback. Use dedicated restricted keys, a fresh database and low system
limits. A trusted reverse proxy may expose only POST callback and webhook
paths to the sandbox. These paths strip cookies and rely on provider
verification. Keep the dashboard, inbox and database private. Remove the
overlay and rotate test credentials after validation.
