# Decision Requests API

Questions for the tax consultant (issue #69, first part). The preparer raises a request against a subject with answer options; the consultant answers in the web app; an answer that carries a journal creates a DRAFT transaction that an accountant posts. Posting the draft marks the request `EXECUTED`.

| Endpoint | Scope (permission) |
|----------|--------------------|
| `POST /api/decisions` | `decisions:write` (`DECISION_MANAGE`) |
| `GET /api/decisions?page=&size=` (filters `status`, `type`, `subjectType`, `subjectId`, `subjectRef`) | `decisions:read` (`DECISION_VIEW`) |
| `GET /api/decisions/{id}` | `decisions:read` |
| `PUT /api/decisions/{id}` | `decisions:write` |
| `POST /api/decisions/{id}/challenge` `{text}` | `decisions:write` |
| `POST /api/decisions/{id}/comments` `{text}` | `decisions:write` |
| `POST /api/decisions/{id}/withdraw` `{text}` | `decisions:write` |
| `POST /api/decisions/{id}/transactions` `{transactionId}` | `decisions:write` |
| `POST /api/decisions/{id}/complete` `{text}` | `decisions:write` |

V029 adds `decisions:read,decisions:write` to device-flow tokens that hold `tax-filings:write`. Answers are given in the web app (menu Pembelian → Permintaan Keputusan, `/decisions`); there is no answer endpoint.

## Roles

| Role | Permissions |
|------|-------------|
| `CONSULTANT` (new) | `AUDITOR` permissions + `DECISION_ANSWER` |
| `ADMIN`, `OWNER`, `ACCOUNTANT` | `DECISION_VIEW`, `DECISION_MANAGE` |
| `AUDITOR` | `DECISION_VIEW` |

`visibility`: `CONSULTANT` requests are seen by every `DECISION_VIEW` holder and answered by `DECISION_ANSWER`. `INTERNAL` requests exist only for `DECISION_MANAGE` holders (the consultant gets `404`) and are answered by them.

## Create

```json
{
  "type": "JOURNAL_OPTIONS",
  "subjectType": "TRANSACTION", "subjectId": "uuid", "subjectRef": null,
  "visibility": "CONSULTANT",
  "title": "PPh 23 credit without bupot",
  "context": "Receipt with 2% withheld; the payer is an individual and issues no bupot.",
  "contextLinks": [{"label": "Tax check March", "url": "/reports/tax-check?period=2026-03"}],
  "recommendation": "A", "recommendationNote": "No bupot will be issued",
  "allowTypedValue": null,
  "options": [
    {"label": "Write off, non-deductible", "description": null,
     "journal": {"transactionDate": "2026-03-31", "description": "Write off PPh 23 credit",
                 "lines": [{"accountId": "uuid", "debit": 120000, "credit": 0},
                           {"accountId": "uuid", "debit": 0, "credit": 120000}]}},
    {"label": "Claim from the customer", "journal": {"...": "..."}}
  ]
}
```

| `type` | Options | Answer kinds |
|--------|---------|--------------|
| `JOURNAL_OPTIONS` | 2 or more, each `journal` only | `OPTION` creates a DRAFT from the chosen journal |
| `PROPOSAL_REVIEW` | exactly 1: `journal` or `data` (any JSON object, stored, never executed) | `ACCEPT` (a journal proposal creates a DRAFT), `CORRECTION` (text, back to the preparer) |
| `VALUE_CHOICE` | `value` per option, values distinct; none allowed when `allowTypedValue` is `true`. `allowTypedValue` required | `OPTION`, `VALUE` (typed, when allowed) |
| `FREE_TEXT` | none | — |

Every type also takes `TEXT` (free-text answer) and `REJECT` (reason required; status `REJECTED`).

- Options get keys `A`, `B`, ... in order. `recommendation` must name one; `label` is required per option.
- Subject: `TRANSACTION`, `ACCOUNT`, `FISCAL_ADJUSTMENT`, `TAX_FILING` with `subjectId`; `TAX_CHECK_LINE` with `subjectRef` `YYYY-MM/LINE_CODE` (e.g. `2026-10/PPH23_CREDIT`) and no `subjectId`. Unknown id: `404`.
- Journals are validated when the request is created or revised and again when the answer executes: lines balanced, one of debit/credit above zero per line, accounts exist, are not headers and are active; `transactionDate` not in a closed fiscal period and not in the future. Errors return `400` naming the option (`Opsi B: ...`).
- `contextLinks[].url` must be an application path starting with `/`.

## Status and rules

`OPEN` → `ANSWERED` / `REJECTED` → `EXECUTED`; `REOPENED` after a challenge or a revision of an answered request; `WITHDRAWN`.

- **Subject changed**: the request stores a fingerprint of the subject (transaction status and version; account version; fiscal adjustment status, amount and update time; filing status and update time; tax-check line status and its book/reported/DJP amounts). An answer is refused (`subject.changed: true` in the response) until the preparer revises the request, which re-reads the subject.
- **At most once**: answers are accepted only in `OPEN` or `REOPENED`; a second answer is refused.
- **Draft**: the DRAFT carries `sourceDocumentType=DECISION_REQUEST`, `sourceDocumentId` = request id, and is listed in `transactions` with `linkType: CREATED`. `pendingDraft: true` while it is unposted. Posting it sets `EXECUTED`, `executedBy` = the user who posted. While the draft exists, challenge, revise and withdraw return `409`; delete the draft first.
- **Answers without a draft** (`TEXT`, `VALUE`, `CORRECTION`, accepted `data`, `OPTION` of a value choice): link the transactions that carried the answer out (`linkType: LINKED`) and `complete` with a note; status `EXECUTED`.
- **Revise** (`PUT`): `title`, `context`, `contextLinks`, `recommendation`, `recommendationNote`, `allowTypedValue`, `options`, optional `comment`. Type, subject and visibility are fixed. Allowed while waiting for an answer, after `REJECTED`, or after an answer that created no draft; an answered request becomes `REOPENED` and its answer is cleared.
- **Challenge**: `ANSWERED` or `REJECTED` → `REOPENED`, answer cleared, comment required.

## Response

`id`, `type`, `status`, `subject` (`type`, `id`, `ref`, `label`, `url`, `changed`), `title`, `context`, `contextLinks`, `recommendation`, `recommendationNote`, `visibility`, `allowTypedValue`, `options[]` (`key`, `label`, `description`, `recommended`, `journal` with `transactionDate`, `description`, `total`, `lines[]` (`accountId`, `accountCode`, `accountName`, `fiscalTreatment`, `debit`, `credit`), `value`, `data`), `answer` (`kind`, `option`, `value`, `text`, `answeredBy`, `answeredAt`; null when unanswered), `pendingDraft`, `executedBy`, `executedAt`, `transactions[]` (`transactionId`, `transactionNumber`, `status`, `description`, `transactionDate`, `linkType`), `events[]` (`type`, `typeLabel`, `content`, `payload`, `transactionId`, `createdBy`, `createdAt`), `createdBy`, `createdAt`.

Event types: `CREATED`, `ANSWERED` (payload: the option as executed), `DRAFT_CREATED`, `EXECUTED`, `CHALLENGED`, `REVISED` (payload: the new options), `COMMENT`, `RESULT_LINKED`, `WITHDRAWN`. The history is append-only (the database refuses UPDATE and DELETE).

List: `items[]` (`id`, `type`, `status`, `subjectType`, `subjectId`, `subjectRef`, `subjectLabel`, `title`, `visibility`, `answerKind`, `answerOption`, `answerValue`, `createdAt`), `totalElements`, `totalPages`, `page`, `size`. `page` and `size` (1–100) are required.

## Web

- `/decisions`: list with status and type filters; `/decisions/{id}`: context, options with journal lines and the fiscal treatment of each account, answer forms, preparer actions, history and comments.
- `/decisions/new`: form for all four types; "Ajukan ke konsultan" on a transaction page and on each tax-check line opens it with the subject filled in.

## Not in this part

Bundles with deadlines and owner tasks, the rulings register, amendment records for closed periods (options dated in a closed period are refused), the tax-check effect of each option, Telegram/email notifications and answers.
