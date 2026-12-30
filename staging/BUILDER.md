# Phase 5.1 · Private beta

Use the [staging runbook](BETA.md) with simulation enabled. No provider credentials are required.
The public Vercel demo does not enable the SaaS editor. Back up the database before applying Flyway V7.

## Builder

* Choose a starter in the application type menu, enter a title and review the existing quote. Web and SQLite starters share a small set of interactive cards. They are samples, not working commerce, banking or booking systems.
* Use Node 24 locally for the exported server. The sample reads SQLite rows on GET /api/tasks. It binds to loopback. The default database file is app.sqlite. Set DB_FILE=:memory: for disposable tests. Button selections are local to the page.
* In project chat try “title: Atlas”, “add contact”, “FAQ”, “mavi” or a hex color. Other text creates a section. The simulator operates on the current source, with no inference, billing or code execution on the host. It cannot reason over arbitrary source or earlier messages.
* A PNG up to 1 MiB and 2048 pixels per side is decoded locally. The editor can insert re-encoded pixels or derive a theme from the image. Review the result before exporting. No external vision service is used.
* Editor text autosaves after 2.2 seconds of inactivity. Wait for confirmation before closing. Only the last 25 prior snapshots per project are retained, including chat instructions. Select vN → vN+1 to compare the state before that edit against current files. Restore creates a new revision. Revisions are not backups.
* Preview supports the existing React starter and static HTML entry points only. Device sizes are CSS viewport presets. The iframe does not run the Node backend. Treat downloaded code as untrusted. Review before running or publishing.

## Optional private GitHub export

Run on your own workstation with the trusted script from this repository, outside any existing Git checkout. Review every file for secrets, including embedded images. Pattern checks are incomplete. Never paste a GitHub token into the builder.

1. Inspect the ZIP offline with `python3 scripts/github-export.py project.zip`.
2. Authenticate locally using `gh auth login --web --hostname github.com` and configure Git with `gh auth setup-git`.
3. Use `python3 scripts/github-export.py project.zip --private-repo my-project`. Check the account and type the exact destination when prompted. The script creates a new private repository and never executes project scripts. Existing repositories are not updated.

## Remaining gates

The editor has Turkish and English controls. Other pages still contain Turkish strings. Diagnostics offer limited syntax suggestions, not semantic repairs. Code coloring is a read-only excerpt. No hosted GitHub OAuth, persistent backend preview, paid generation or commercial deployment is included. Before expanding beta, load-test revision storage and the shared request quota.

## 5.2 · Review workspace

Back up PostgreSQL before Flyway V8. Keep provider credentials absent, SAAS_AI_MODE=simulation and payments disabled (mock only in disposable tests).

Local suggestions accept up to six steps separated by “and”, “ve” or semicolons. “Repeat” replays the latest retained chat instruction. Review each file before accepting. Undo and restore both create new revisions. Compiler hints check at most six possible suffixes and require manual acceptance. The opaque-origin preview reports errors without sending exception data to the parent. This is a syntax aid, not a general compiler or a guarantee of correctness.

The separate metered simulation for HTML starters reserves the existing model quote and creates an independent project. It never mutates the original. It uses a simplified deterministic section insertion and simulated token counts. The provider adapter takes a source revision and the last six chat instructions. It fails closed on stale or excessive context. Live provider edits require a separate server switch, disabled by default. Do not enable it in beta. Test the provider contract, incomplete replies, privacy and spending controls before enabling paid traffic.

Beta limits per account are 50 projects including pending admissions and 64 MiB of logical project and version file JSON, not physical database storage. Measure before changing them. The SaaS tests log storage52 metrics from PostgreSQL for 30 small saves with 25 retained versions, plus a six-owner concurrency rehearsal. These are smoke measurements, not capacity targets.

Run python3 scripts/isolated-export.py path/to/export.zip locally with the trusted clinecan-sandbox:phase3 image. Only generated static, API and four-file Node starters are supported. For the SQLite tasks fixture name the archive tasks.sql.zip. The local probe checks assets, server routes and database rows within a disposable networkless container. There is no published port, remote execution route or persistent database. The browser preview remains frontend-only.

The GitHub panel rehearses consent using a session-bound one-time state and lists paths only. No code exchange or token is accepted. Actual exports use the local CLI described above. A future GitHub App requires an HTTPS callback, verified state, PKCE, a server-only key, selected repositories, contents write and short-lived installation credentials. Do not grant workflow or organization administration.
