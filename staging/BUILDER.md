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
