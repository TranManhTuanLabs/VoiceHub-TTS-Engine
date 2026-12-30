# AGENTS.md

> Internal strategy, pricing, Pro gating and competitor analysis for
> this project live in the private Internal-Docs repo under
> `projects/voicehub/`. Read its README index first before strategy or
> competitor work. Never copy that content into this repo, public or
> private; this repo holds only its own technical docs and neutral
> technical conclusions, with no link back.

## Branch sync rule (Manh 2026-12-30, all repos)

- Sync `main` into a branch only before merging it back into `main`; do not sync separately just because `main` changed workflow/infrastructure, to avoid burning CI runs (especially scarce Mac runners). If the next branch edit needs the new workflow, sync `main` in that same edit round.
