# ZIVA LOS Prototype

![CI](https://github.com/Ramanujan-Github/ziva-los-prototype/actions/workflows/ci.yml/badge.svg)

A **config-driven loan origination system (LOS)**: one workflow engine, configured per lender, with the recommendations from a workflow study built in.

**Live demo:** https://ziva-los-prototype-1.vercel.app  ·  **API docs:** https://ziva-los-prototype.onrender.com/swagger-ui.html

> The free backend sleeps when idle. The first request can take 30–60 seconds.

> **Disclaimer:** this is an independent learning prototype built during an internship. It runs on sample data only, contains no client data or proprietary code, and is not a production system.

---

## Why this exists

During my internship I studied a housing-finance lender's loan origination workflow (about 25 steps across sales, credit and operations) and wrote up 7 findings and 8 recommendations. This prototype answers one question: **what would those recommendations look like as working software, deployable to more than one lender from the same codebase?**

| Finding from the study | What the prototype does |
|---|---|
| Disbursement waits on the slowest of four parallel tracks, with no single view of what is pending (F3) | **Track panel** showing each track's status and days pending; disbursement is **blocked in code** until every track is cleared (R3) |
| Whether credit verification happens depends on the individual officer (F4) | **Rule-based triggers**: e.g. CIBIL < 650 or self-employed makes credit verification mandatory, with the reason recorded (R4) |
| Send-backs have optional, free-text remarks, so rework can't be measured (F7) | **Send-back requires a reason**; every action goes into a named audit trail (R7) |
| Late rejections and cut-downs when the request exceeds eligibility | **Eligibility at entry**: EMI, FOIR and LTV calculated live, with the maximum loan by each limit |
| One platform serves several lenders, each customised | **Per-client YAML config**: stages, roles, tracks, rules and limits. Two lenders run on one codebase. |

---

## Features

- **Configurable workflow:** stages, owning roles, parallel tracks, the disbursement gate and credit limits per client, all from `clients.yml`
- **Role-based actions:** only the role that owns a stage can move it, send it back or reject it
- **Multi-tenant by design:** users only ever see their own client's data; other clients' records return 404, not 403
- **Credit engine:** EMI, FOIR, LTV and eligible amount, in exact decimal arithmetic (no floating-point money)
- **Rule engine:** config-defined conditions that add verification tracks, with the triggering reason stored
- **Audit trail:** who did what, when, and why
- **JWT authentication:** role and client come from the token, never from the request
- **Validated config:** a broken `clients.yml` stops the app at startup with a clear message

---

## Architecture

```mermaid
flowchart LR
    U[User<br/>Sales / Credit / Ops] --> FE[React SPA<br/>Vercel]
    FE -- JWT --> API[Spring Boot API<br/>Render · Docker]
    API --> DB[(PostgreSQL<br/>Flyway migrations)]
    CFG[clients.yml<br/>per-lender config] --> API

    subgraph API_INTERNALS[Inside the API]
        direction TB
        SEC[Security<br/>JWT · client scoping] --> WF[Workflow engine<br/>stages · tracks · gate]
        WF --> RE[Rule engine]
        WF --> CC[Credit calculator]
        WF --> AUD[Audit trail]
    end
```

**Tech stack**

| Layer | Technology |
|---|---|
| Backend | Java 21, Spring Boot 4, Spring Security (OAuth2 resource server, JWT), Spring Data JPA |
| Database | PostgreSQL 17, Flyway migrations |
| Frontend | React, Vite, React Router, Axios |
| Testing | JUnit 5, MockMvc, Testcontainers (real Postgres in tests) |
| Delivery | Docker (multi-stage, non-root), GitHub Actions CI, Render, Vercel |

**Key design decisions**

- **Config over code.** No client names or stage names appear in the Java code. The engine reads them from config, so a new lender is mostly a configuration task.
- **Tenant isolation in the service layer.** Every query is scoped by the client in the JWT. Another client's record looks "not found" so its existence isn't leaked.
- **Optimistic locking.** Two users acting on the same file at once cannot overwrite each other; the second gets a clear 409.
- **Exact money.** Amounts are `BigDecimal` / `NUMERIC(15,2)`, introduced through a Flyway migration that converted existing data in place.
- **Consistent errors.** All errors use RFC 7807 `ProblemDetail` (400 validation with field errors, 403 wrong role, 404 not found, 409 workflow conflict).
- **Fail fast.** Invalid client config, or a missing production JWT secret, stops the app at startup instead of failing later.

---

## Try it

Open the [live demo](https://ziva-los-prototype-1.vercel.app). All demo accounts use the password **`Demo@123`**.

| Client | Sales | Credit | Approver | Ops |
|---|---|---|---|---|
| Nivara (home loans) | `nivara.sales` | `nivara.credit` | `nivara.approver` | `nivara.ops` |
| Varth (vehicle loans) | `varth.sales` | `varth.credit` | – | `varth.ops` |

`nivara.approver` is a second credit user with a higher sanction limit (₹1 crore vs ₹25 lakh), used for maker-checker at Credit approval.

**A walkthrough of the Nivara flow**

1. **Sales** (`nivara.sales`): create a file, fetching the customer's details from CKYC or entering them by hand → Lead form → Login fee (each payment method has its own fields; must be PAID) → Application form, uploading documents → Document collection blocks until every required document is in
2. **Credit** (`nivara.credit`): verify documents → the verification tracks start (Technical, Legal, RCU; Credit verification too if a rule fires, with the reason shown)
3. **Tracks**: each runs Request (credit) → Report (`nivara.ops`) → Approval (credit). The approved valuation replaces the declared property value, so LTV updates
4. **CAM** (`nivara.credit`): calculated eligibility, technical/legal/RCU results, dedupe on PAN, mandatory checks, deviations, recommendation
5. **Credit approval** (`nivara.approver`): the CAM's author can't approve (maker-checker); the approver sees only what changed since the CAM and can sanction within their limit
6. **Ops** (`nivara.ops`): disbursement stays blocked until every track has cleared
7. **Integrations** (mock providers): PAN verification at Lead, bureau pull and penny drop at Application, Account Aggregator bank statements at CAM. Every call is logged with its result and timing; the bureau score replaces the declared CIBIL and drives the rules
8. **Send-backs** need a reason category (one is suggested from the words typed); **Reports** shows send-backs by stage and reason, and sorts old free-text remarks into categories by keyword
9. **Time limits** (R3): each track has a limit in days (Technical 5, Legal 7, ...). Past it, the track is overdue and escalated to the assigned team; past twice the limit, to the credit manager. The queue has **My turn / Overdue / All** views, where "my turn" covers both stages and open track steps
10. Log in as `varth.credit`: a different lender with a shorter flow and no forms — same code, different config

**Demo inputs for the mock integrations**

| To show | Use |
|---|---|
| CKYC fetch | any PAN, e.g. `ABCPK1234F`; the OTP is `123456` |
| High risk: an NPA and a written-off card with a legal case | a PAN ending in `D`, e.g. `ABCPK1234D` |
| High risk: our own earlier loan went bad and the property was seized | a PAN ending in `S`, e.g. `ABCPK1234S` |
| Medium risk: existing customer, late once, an old card settled | a PAN ending in `M`, e.g. `ABCPK1234M` |
| Low risk: existing customer who repaid on time | a PAN ending in `E`, e.g. `ABCPK1234E` |
| A loan the customer hides, plus a harmless payment | a PAN ending in `H`, e.g. `ABCPK1234H` |
| No DigiLocker account | a mobile ending in `1111` |
| PAN not linked to Aadhaar | a PAN ending in `Y` |
| CKYC record not found / service down | PAN ending in `N` / `X`, e.g. `ABCPK1234N` |
| Mobile not registered with CKYC | a mobile ending in `0000` |
| PAN in someone else's name | a PAN ending in `Z`, e.g. `ABCDE1234Z` |
| Invalid PAN | a PAN starting with `INVLD`, e.g. `INVLD1234K` |
| Low bureau score (triggers credit verification) | digits 0300–0900 are the score, e.g. `RISKY0600K` → 600 |
| Bank account not found / someone else's | account ending in `0000` / `9999` |

---

## Run locally

**Prerequisites:** Java 21, Node 20+, Docker Desktop

```bash
# 1. Database
docker compose up -d

# 2. Backend (dev profile seeds demo users and applications)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
#    → http://localhost:8080/swagger-ui.html

# 3. Frontend
cd frontend
npm install
npm run dev
#    → http://localhost:5173
```

Run the whole backend stack in Docker instead:

```bash
docker compose --profile full up --build
```

Reset all local data:

```bash
docker compose down -v
```

---

## Onboarding a new lender

The engine is client-agnostic. Adding a lender called **Acme** with its own flow:

**1. Add a block to `src/main/resources/clients.yml`**

```yaml
    acme:
      product: PERSONAL_LOAN
      roi: 14.0
      track-start-stage: VERIFICATION
      gate-stage: DISBURSED
      max-foir: 0.55
      max-ltv: 1.0
      tracks: [CAM, RCU]
      rules:
        - { field: cibilScore, op: LT, value: "700", track: CREDIT_VERIF }
        - { field: loanAmount, op: GT, value: "1000000", track: CREDIT_VERIF }
      stages:
        - { name: LEAD, role: SALES }
        - { name: VERIFICATION, role: CREDIT }
        - { name: APPROVAL, role: CREDIT }
        - { name: DISBURSED, role: OPS }
```

**2. Add users.** In this prototype, demo users are created by `DataSeeder` (add `"ACME"` to its client list). A production version would use an admin API or SSO.

**3. Restart.** `ConfigValidator` checks the new block on startup: stages exist and are unique, the gate comes after the track start, limits are within range, rule fields are supported. A mistake stops the app with a message like:

```
Invalid clients.yml:
 - [acme] gate-stage 'DISBURSE' is not a stage
```

**Optional: lead entry from CKYC.** Add `ckyc: { provider: mock }` to the block. Without it, leads are entered by hand only. A form field can use the record with `prefill: kyc.<name>` (editable) or `lockedFrom: kyc.verifiedPan` (read-only when fetched).

**Optional: quick start.** Add `quick-start: { provider: mock, identity-sources: [CKYC, DIGILOCKER, AADHAAR_QR, MANUAL] }`. Sales types a PAN, mobile and loan amount; identity comes from the first source that works, income and credit from the bank statements and credit report. The order is the client's choice, but it must end with `MANUAL`.

**Optional: autopilot.** Put `auto-move: true` on a stage and the file leaves it as soon as its form, checks and documents are complete; `auto-run: true` on an integration runs it when the form is submitted. Approval and the last two stages can't be automatic, and neither can checks that need the customer's consent: the app refuses to start with such a config. After a send-back, each form must be submitted again before the autopilot trusts it. `LOS_AUTOPILOT_ENABLED=false` turns it off everywhere.

**Optional: obligations check.** `obligations-check: { stage: CAM, card-due-percent: 5 }` compares the EMIs the customer declared with the credit report and the bank statements. A regular payment that isn't on the report must be explained before that stage is completed. Loans on the report count unless an officer excludes them with a reason. A card reported without an EMI counts as that percentage of its balance.

**Optional: co-applicant check.** `co-applicant-check: { form: application, section: coApplicants, stage: CAM, roles: [SALES, CREDIT] }` runs the PAN, credit report, bank statement and own loan record checks on every co-applicant, on their own consent. The stage can't be completed without them. The 360 page shows each one's risk and a FOIR that counts everyone.

**Optional: risk category.** `risk-check: { high-dpd: 90, high-months: 24, medium-dpd: 30, medium-months: 12, good-score: 700, medium-bounces: 2 }` sorts the customer into high, medium or low risk from the credit report, the bank statements and our own loan records (`LOAN_RECORDS`). An NPA, write-off, legal case, wilful default or seizure is always high. Someone who never borrowed is "no credit history", not high risk. High risk suggests a senior review; it never rejects a file.

**Privacy.** Roles outside `credit-visible-to` get only the score, total EMI and average income from the checks, not the loans, defaults or payments behind them, and not the CAM or approval forms. A credit report or bank statements can be fetched only on a recorded consent, valid for 30 days (a placeholder). Every view of a file, the 360 page or a document is logged.

**What needs code:** a new kind of rule field (only `cibilScore`, `employmentType`, `loanAmount` and `income` are supported today, see `RuleEngine.SUPPORTED_FIELDS`) or a new kind of workflow behaviour.

---

## API overview

All endpoints except login and docs need `Authorization: Bearer <token>`. Full interactive docs are at `/swagger-ui.html`.

| Method | Path | Who | Purpose |
|---|---|---|---|
| POST | `/auth/login` | anyone | Get a JWT |
| GET | `/auth/me` | any | Current user |
| GET | `/clients/me` | any | Your client's workflow config |
| GET | `/applications` | any | Your client's applications |
| GET | `/applications/{id}/obligations` | credit-visible roles | Declared, reported and paid EMIs compared |
| POST | `/applications/{id}/obligations/decisions` | CREDIT | Count a payment or not, with the explanation |
| GET | `/applications/{id}/customer-360` | credit-visible roles | Everything known about the customer: risk category with reasons, a suggested next step, and ways to bring FOIR and LTV within limits |
| GET | `/applications/{id}/co-applicants` | all | The co-applicants and whether they were checked |
| POST | `/applications/{id}/co-applicants/check` | SALES, CREDIT | Run every check on one co-applicant |
| GET | `/applications/{id}/consents` | all | What the customer agreed to, and until when |
| POST | `/applications/{id}/consents/{consentId}/withdraw` | all | The customer withdrew a consent |
| GET | `/applications/{id}/access-log` | credit-visible roles | Who opened the file, the 360 view or a document |
| GET | `/applications/{id}/next` | any | What the file is waiting for |
| POST | `/intake` | SALES | Quick start from PAN, mobile and loan amount; `/intake/{id}/...` runs each step |
| POST | `/ckyc/search` | SALES | Look a customer up in CKYC by PAN or CKYC number (masked result) |
| POST | `/ckyc/{id}/otp` | SALES | Send the consent OTP to the customer |
| POST | `/ckyc/{id}/download` | SALES | Fetch the record with the OTP |
| POST | `/applications` | SALES | Create an application (`ckycId` links a CKYC fetch) |
| GET | `/applications/{id}` | any | Application detail |
| GET | `/applications/{id}/credit` | any | EMI, FOIR, LTV, eligibility |
| POST | `/applications/{id}/move` | stage owner | Move to the next stage |
| POST | `/applications/{id}/send-back` | stage owner | Return to an earlier stage (reason required) |
| POST | `/applications/{id}/reject` | stage owner | Reject (reason required) |
| GET | `/applications/{id}/tracks` | any | Parallel verification tracks |
| PATCH | `/tracks/{id}?status=` | CREDIT, OPS | Clear or fail a track |
| GET | `/applications/{id}/history` | any | Audit trail |
| GET | `/actuator/health` | anyone | Health check |

---

## Testing

```bash
./mvnw test      # needs Docker running (Testcontainers)
```

- **Unit tests:** credit calculations (to the paisa), rule engine boundaries
- **Integration tests:** the full API against a real PostgreSQL container, covering authentication, tenant isolation, role checks, the complete workflow including send-back and the disbursement gate, rule triggers, both clients' flows, and validation errors

CI runs the backend tests and the frontend build on every push.

---

## Deployment

| Variable | Where | Purpose |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Render | `demo` seeds demo data; it requires a real JWT secret |
| `LOS_DB_URL` | Render | `jdbc:postgresql://host:5432/db` |
| `LOS_DB_USER`, `LOS_DB_PASSWORD` | Render | Database credentials |
| `LOS_JWT_SECRET` | Render | 32+ characters, e.g. `openssl rand -base64 48` |
| `LOS_CORS_ORIGINS` | Render | Comma-separated frontend URLs |
| `VITE_API_URL` | Vercel | Backend URL (public, baked into the build) |

---

## Project structure

```
.
├── src/main/java/com/ram/los
│   ├── config/        client config, validation, CORS, seeding
│   ├── controller/    REST endpoints (thin)
│   ├── dto/           request/response records
│   ├── entity/        JPA entities
│   ├── enums/         statuses, roles, actions
│   ├── exception/     domain exceptions + global handler
│   ├── repository/    Spring Data repositories
│   ├── security/      JWT, current user, security config
│   └── service/       workflow, rules, credit calculation
├── src/main/resources
│   ├── clients.yml    per-lender configuration
│   └── db/migration/  Flyway migrations
├── src/test/          unit + integration tests
├── frontend/          React app
├── Dockerfile
└── docker-compose.yml
```

---

## Limitations and next steps

This is a prototype. Known gaps, roughly in priority order:

- **Loan management (LMS):** repayment schedule, collections, DPD and foreclosure (planned next, after studying the lender's servicing process)
- **Document handling:** upload, checklist by profile, and consistency checks on income documents (R1)
- **Integrations:** bureau, KYC and bank-statement APIs (R5)
- **Customer notifications:** SMS / WhatsApp at key stages (R8)
- **Admin features:** reopen a rejected file with a recorded reason, user management, send-back analytics by reason
- **Security hardening:** refresh tokens, login rate limiting, audit of failed logins
