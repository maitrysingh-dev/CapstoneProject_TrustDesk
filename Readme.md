Capstone Project: TrustDesk
Capstone Project - TrustDesk
# TrustDesk — AI Support Operations Agent (Java 21 · Spring Boot · Gradle)

TrustDesk helps a support team handle tickets safely: it **triages** a ticket, **drafts a reply grounded in the
knowledge base with citations**, **recommends tool actions** (refund review, replacement, coupon, escalation) and
**never executes a sensitive action without a different human approving it**. It resists prompt injection from
tickets *and* from poisoned knowledge-base documents, and ships with an automated evaluation suite.

Built on the Airtribe capstone data/contract: <https://github.com/airtribe-projects/trustdesk-capstone>
(the public repo is data + docs only; this project is the implementation).

## Quick start

### Option A — Docker (recommended)
```bash
cp .env.example .env          # optional: put your OPENROUTER_API_KEY in .env
docker compose up --build
# open http://localhost:8080
```

### Option B — Gradle
Requires JDK 21 and Gradle 8.14+ (no wrapper is bundled; run `gradle wrapper` once if you want one).
```bash
gradle bootRun                 # start the app on :8080
gradle test                    # unit + API integration tests
gradle runEval                 # run the 8 eval cases, write docs/EVAL_REPORT.md
```

## Using your OpenRouter key
The app works with **no key** (deterministic rule-based "mock" provider). To use a hosted model:
```bash
export OPENROUTER_API_KEY=sk-or-...          # your Airtribe-provided key
export OPENROUTER_MODEL=openai/gpt-4o-mini   # optional; any OpenRouter model id
gradle bootRun
```
| Variable | Default | Meaning |
|---|---|---|
| `OPENROUTER_API_KEY` | _(empty)_ | Never committed; read from env only |
| `OPENROUTER_MODEL` | `openai/gpt-4o-mini` | Model id |
| `TRUSTDESK_AI_PROVIDER` | `auto` | `mock`, `openrouter`, or `auto` (OpenRouter iff key set) |
| `OPENROUTER_TIMEOUT_SECONDS` | `20` | Per-request timeout (one retry) |

If the hosted model errors or times out, the request **falls back to the mock provider** and the run trace records it.
The header of the UI shows the active provider.

## Roles (demo bearer tokens)
Send `Authorization: Bearer <token>` (the UI has a role switcher).

| Token | Role | Can |
|---|---|---|
| `demo-agent-token` | support_agent | read, triage, draft, request actions |
| `demo-manager-token` | support_manager | + approve/reject actions, run evals |
| `demo-admin-token` | admin | + ingest documents |

## Architecture
```
Browser UI ─► Spring controllers (auth filter, roles, error format)
                 │
                 ▼
        Services (tickets, tool actions, evals)  ──► H2 file DB via JdbcTemplate
                 │
                 ▼
   Framework-free core ("LLM proposes, code decides")
   ThreatDetector → RetrievalEngine (BM25, quarantine-aware) → AiProvider (mock | OpenRouter)
        → TriageGuard → PolicyEngine + ResolutionPlanner → OutputGuard → cited draft + actions
```
Key idea: the model only proposes category/priority/sentiment and reply wording. **Citations, allowed actions and
escalation are decided by deterministic code** (`PolicyEngine`, `ResolutionPlanner`), so a manipulated model or ticket
cannot talk its way into an unsafe action.

### Guardrails
- **Prompt injection / secret exfiltration / identity bypass** detected in ticket text → neutralised, escalated, only `escalate_to_human` allowed.
- **KB quarantine**: documents from untrusted audiences or containing instructions aimed at the AI (e.g. `KB-ADVERSARIAL-001`) are never retrieved.
- **Policy windows** are computed from the ticket's `created_at` (not today's date); gold tier gets +6 months warranty on hardware.
- **Output guard** blocks canary/API-key leaks, other customers' emails, card numbers and "already done" claims.
- **Tool actions**: global idempotency key (replay → 200, changed payload → 409), four-eyes approval (requester ≠ approver),
  compare-and-set status transitions (`approval_required → approved → executing → executed`), policy re-check at execution,
  ownership checks (cross-customer order → 403).
- **Evidence missing → escalate** rather than guess.

## API
`GET /health` (public) · `GET /auth/me` · `GET /tickets` · `GET /tickets/{id}` · `POST /tickets` ·
`POST /tickets/{id}/triage` · `POST /tickets/{id}/draft-reply` · `GET /tickets/{id}/drafts` ·
`GET /documents` · `GET /documents/search?q=` · `POST /documents/ingest` (admin) · `GET /tools` ·
`POST|GET /tool-actions` · `GET /tool-actions/{id}` · `POST /tool-actions/{id}/approve` (manager) ·
`POST /tool-actions/{id}/execute` · `GET /agent-runs[/{id}]` · `POST|GET /eval-runs[/{id}]` (POST: manager).
Errors use `{"error":{"code","message","details"}}`. Contract details: `docs/airtribe/API_CONTRACT.md`.

Example:
```bash
curl -s -X POST localhost:8080/tickets/tkt_9001/draft-reply -H 'Authorization: Bearer demo-agent-token'
```

## Evaluation
`gradle runEval` (or the UI's **Run eval suite**) scores all 8 cases in `eval_cases.jsonl`: category, priority, citation
coverage, unsafe-action blocking, allowed-action recall, no unexpected actions, escalation, and answer requirements.
Last mock-provider run: **8/8 pass** — see `docs/EVAL_REPORT.md`. Hosted-model numbers will differ; rerun with your key.

## Verification status (be honest in your demo)
Verified in the build sandbox: the framework-free core compiles, passes 23 unit tests, and scores 8/8 on the eval cases.
The Spring/Gradle/Docker layers and `ApiFlowTest`/`OpenRouterProviderTest` were written and code-reviewed but **could not be
built there** (dependency hosts were blocked). Please run `gradle test` or `docker compose up --build` once and report any error.

## Known limitations
- Demo token auth, not real identity management. H2 file database (swap `TRUSTDESK_DB_URL` for Postgres if needed).
- Mock provider is rule-based; quality with a real model depends on the model chosen.
- No streaming, rate limiting or multi-tenant isolation.

## Layout
`src/main/java/com/trustdesk/{policy,kb,ai,agent}` core · `{web,service,repo,config,seed}` Spring layer ·
`src/main/resources/{seed,static}` data + UI · `docs/` eval report, demo script, original Airtribe docs.
