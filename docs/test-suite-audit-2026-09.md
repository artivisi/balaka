# Test Suite Audit 2026-09

Started 2026-09-25 from a CI failure (`ServiceDocumentTest`) that exposed tests asserting nothing. Scope grew to the entire suite: ~80 test classes rewritten to verify the feature they name, plus the application bugs those tests exposed. Test-writing rules and the reserved-year table now live in `docs/developer-guide/extending/05-testing.md`.

## Status: complete

- All audit commits are on `main`. Released in **2026.11-RELEASE** (tag on `c8da6957`), deployed to artivisi on 2026-11-19 together with V006-V023.
- The release-notes draft that was kept here is published in `docs/releases/2026.11-RELEASE.md` (Security, API changes, accounting/tax fixes, data/backups).
- Deploy checklist at that deploy: V006 + V007 applied; posting accounts configured in company settings (Akun Posting).
- **Applied late (2026-11-20):** the nginx `X-Forwarded-For` overwrite. Until then `/etc/nginx/snippets/proxy-params.conf` on artivisi and on the demo VPS still had `$proxy_add_x_forwarded_for`, because `deploy.yml` does not touch nginx. The line was changed by hand to match the `nginx` role template (backup `proxy-params.conf.bak-20261120`); a `site.yml` run writes the same content.
- The test-run procedure here referred to Apple Container + socktainer. This machine now runs Testcontainers on OrbStack; see CLAUDE.md (Container Runtime) and `run-tests.sh`.

## Open Decisions

The backlog recorded on 2026-09-27 was moved out of this repository on 2026-12-24 and is tracked privately by the maintainers. Items resolved before the move:

- JP ceiling 10,042,300 labelled 2025: resolved 2026-11-06 with a dated table in `BpjsCalculationService` (2024-03 10,042,300; 2025-03 10,547,400; 2026-03 11,086,300).
- `/clients/search` and `/vendors/search` only required authentication: resolved 2026-11-20, they require `CLIENT_VIEW` / `VENDOR_VIEW`.
- Asset disposal template lookup and the acquisition DRAFT link to the asset: fixed by #49.
