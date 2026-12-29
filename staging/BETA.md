# Private beta operations

The public Render service remains a separate, static demo. Never point the public
Vercel deployment at this stack. Use a dedicated, already authorized host with
Docker Compose. Do not provision a paid instance. Use a dedicated encrypted
volume, restricted operator account and a directory outside the checkout.

## Isolated staging

Run from the repository root. Local TLS credentials expire after 30 days.
The initializer refuses to replace an existing secrets directory.

```sh
export STAGE_SECRETS="$HOME/stage-secrets"
staging/ops.sh init
docker compose -f staging/compose.yaml up -d --build
staging/ops.sh check
staging/ops.sh invite tester@example.org
```

Use https://localhost:8443 on the host or through an SSH local tunnel. Verify the
certificate against certificate.pem over a trusted channel. Operator Basic Auth
uses username operator and the operator-password file. Never share this password
with invitees. For a multi-user pilot replace the single operator htpasswd with
per-user hashes or use an identity-aware gateway before issuing invitations.
Deliver each invitation and gateway access separately. Invite codes expire in
48 hours, bind to the normalized email and are consumed in the account transaction.
Reissuing replaces the old digest. No public signup is needed for the first user.

Mailpit captures mail on the internal network. For a non-production acceptance
run use only synthetic accounts. Authorized operators can inspect mail from the
gateway container on the private network. Never forward the mailbox to an
untrusted user. Before onboarding external users configure a verified SMTP sender
with authenticated TLS and a fresh password secret. This has not been done here.
The base stack has no provider egress. Checkout stays disabled. The CI browser
uses a separate loopback-only mock profile. No mock checkout is exposed in staging.

## Recovery and monitoring

Schedule `staging/ops.sh check` every minute, with STAGE_SECRETS set. Alert on
nonzero exit, stale generation jobs or missing provider costs. Check also reports
queue counts, requires a 401 challenge without credentials, and verifies TLS,
authenticated CSRF and database access. Inspect gateway 429s and worker logs
privately. Nginx limits gateway requests to 5/s per peer with burst 20 and
notification requests to 2/s with burst 5. No forwarded IP headers are trusted.
Do not enable query, cookie or request-body logging.

```sh
snapshot=$(staging/ops.sh backup)
staging/ops.sh restore-test "$snapshot"
```

Run nightly and before any migration. Dumps contain personal data and token
digests. Store only on encrypted storage, restrict files to the operator,
copy encrypted snapshots off-host and retain seven daily and four weekly copies.
The drill restores into a new random database, checks critical tables and drops
only that database. For actual recovery stop writes, restore into a fresh
database with pg_restore --exit-on-error, verify ledger totals and migrations,
rotate credentials and switch the datasource only after approval. Keep the
old database for rollback. No automatic scheduling or external alert sink is
configured by this repository.

## Metering and provider acceptance

Customer tariffs are snapshotted on admission. The displayed estimate assumes
1,000 uncached input and 1,000 output tokens. The default advanced hold is 12
credits (4,096 input, 2,400 output, $0.04624 ceiling), reduced from 19 by
reducing context and output. Longer requests may be rejected or truncated.
Drain the queue before upgrading. A rejected request releases the reservation.

generation.cost_micros uses the customer tariff, provider_micros uses reported
token counts and the model rate, and provider_invoice stores operator-verified
USD micro amounts. Simulation amounts are not invoices. Reconstructing old
token-based estimates cannot recover invoices. With an admin session and CSRF,
POST /api/saas/admin/invoices accepts job (UUID), reference (unique invoice
line), and billedMicros (integer). Match only documented, attributable costs
to finished OpenAI jobs. Never guess a split from an aggregate invoice.
Reconciliation never debits the customer. Missing usage retains exposure.

**No external calls without separate explicit approval.** The optional
provider-tests.yaml overlay gives the API outbound access. On a dedicated
test host, restrict egress to api.openai.com and sandbox-api.iyzipay.com.
Use restricted disposable keys in ai-key, sandbox-key and sandbox-secret
under STAGE_SECRETS. Never put keys in YAML, build args, browser variables
or logs. Files must be readable by container UID 10001 only and mounted
through the existing configtree. Keep unused secret files empty. Validate
configuration with docker compose -f staging/compose.yaml -f staging/provider-tests.yaml config -q.
Enable one provider per approved test. Remove the overlay and revoke keys after.

* For iyzico, use STAGE_CHECKOUT=iyzico-sandbox, an HTTPS STAGE_CALLBACK ending
  in /api/saas/payments/callback and synthetic buyer data. Expose only the two
  exact notification POST routes through a trusted tunnel. Check test checkout,
  signature rejection, duplicate notification, balance and sandbox refund.
  Never use a live card, live endpoint or actual settlement.
* For OpenAI use STAGE_AI_MODE=openai only after approval. Use one isolated
  project, one operator and one database. Reconfirm snapshot availability,
  pricing and input-count fees first. Disable all other clients and retries.
  Run one mini and one advanced request, reconcile each before continuing.
  Maximum ten of each across the entire exercise, including failures.
  At repository rates this is 10 × $0.01152 + 10 × $0.04624 = $0.5776.
  No tools or paid infrastructure. Reserve the remainder for uncertainty,
  never as permission to spend. Stop at any unknown cost or unexpected rate.
  The dispatch guard retains full maximums against a $4 lifetime estimate per
  database, even across month boundaries. Leave $1 for billing differences.
  This cannot cap an external invoice. Without an enforceable prepaid/provider
  cap of $5 including fees and no auto-recharge, do not start real calls.
