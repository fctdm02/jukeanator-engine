# Idempotency on Add Funds (credit purchases)

## Context

`docs/todo.txt` item 2 asked for an `Idempotency-Key` header on the Add Funds/purchase endpoint
so a mobile retry can't double-charge a patron's card. The gap was real:
`UserServiceImpl.addFunds()` is `synchronized`, which only serializes concurrent calls within one
JVM -- it does nothing for a retry seconds or minutes later. The web/mobile client's
`submitPayment` (`app.js`) has no automatic retry; the actual risk is the patron tapping "Pay"
again after a timeout or dropped connection, which mints a *new* Braintree nonce and calls
`/add-funds` again even though the first attempt may already have charged the card and recorded
the purchase.

This extends a pattern the codebase already trusts rather than inventing a new one:
`FinancialLedgerService` dedupes mirrored sync records by a stable source key before inserting
(`AbstractLocationTransactionEntity.sourceTransactionId`,
`uq_location_mobile_credit_usage_source`, etc.) -- a nullable key column plus a unique
constraint, so a retried write is a safe no-op instead of a duplicate row.

## Decisions locked in

These are the parts most likely to look like bugs to someone unfamiliar with the reasoning --
read this before "fixing" any of them.

- **Transport**: `Idempotency-Key` is an HTTP request header (optional/nullable), not a body
  field -- matches the todo item's wording and keeps it a transport-level concern, consistent
  with `GetAppController`'s optional-header style (`@RequestHeader(value = ..., required =
  false)`).
- **Storage**: no new table and no TTL/purge job. The key rides as a new nullable column
  directly on `user_add_funds_transaction` -- the row it protects *is* the permanent audit
  record, so there's nothing to separately expire.
- **Scope of uniqueness**: per `(user_location_account_id, idempotency_key)`, mirroring
  `uq_location_mobile_credit_usage_source UNIQUE (location_id, source_sync_id)`. A key reused at
  a *different* location is simply not found there and is treated as a brand new purchase. This
  is a deliberate simplification, not a gap: a client mints one key per purchase attempt, and a
  purchase attempt is always for one location.
- **Replay semantics**: once a transaction with the given key is found, its *original* stored
  response is returned verbatim (same balance, credits, payment source, transaction id,
  timestamp) -- no new charge, no re-validation of the package or nonce, no new ledger write, and
  no new events. The last point is a deliberate side benefit: reusing `PurchaseCompletedEvent`'s
  path only on the real first success means a retried request can't trigger a duplicate purchase
  receipt email either.
- **Mismatched params on a reused key** (e.g. same key, different package or location nonce):
  always replay the original rather than rejecting -- never double-charging wins over strict
  validation here. This is the opposite of Stripe-style idempotency, where a mismatch is a 422.
  That strictness buys safety against a *buggy* client silently reusing a key across unrelated
  purchases, which isn't a real risk for this app's one first-party client. If a future agent
  adds other API clients, revisit this.
- **Backward compatibility**: no idempotency key sent -> behaves exactly as before (charges every
  call, as always). `UserService.addFunds(String, AddFundsRequest)` stays as a default method
  delegating to the 3-arg form with `null`, so none of the pre-existing call sites needed to
  change.

## What changed

- **Schema**: `src/main/resources/db/migration/mysql/V3__add_funds_idempotency_key.sql` adds
  `user_add_funds_transaction.idempotency_key` (nullable) with
  `uq_user_add_funds_transaction_idempotency_key UNIQUE (user_location_account_id,
  idempotency_key)`.
- **Domain**: `UserAddFundsTransactionEntity` carries the key (new trailing-arg constructor, old
  constructor kept delegating `null`); `UserLocationAccountEntity.
  findAddFundsTransactionByIdempotencyKey(String)` looks it up for replay.
- **Filesystem-repository round trip**: `UserAddFundsTransactionEntryDto` gained the field;
  `UserMapper` threads it both directions, so the key survives under
  `UserRepositoryFileSystemImpl` too, not just JPA.
- **Service**: `UserService.addFunds` is now a 3-arg method (`emailAddress, request,
  idempotencyKey`) with a default 2-arg overload for backward compatibility.
  `UserServiceImpl.addFunds` checks for a replay match right after resolving `locationId` (before
  package/nonce validation or any charge), and threads the key into
  `recordAddFundsTransaction(...)` on the real success path.
- **Controller**: `UserController.addFunds` reads `@RequestHeader(value = "Idempotency-Key",
  required = false)`.
- **Frontend**: `app.js`'s `showPaymentMethodSheet` mints `crypto.randomUUID()` once per
  sheet-open (alongside the existing `paying` guard) and sends it as `Idempotency-Key` on every
  `submitPayment` call within that sheet instance -- so a retry after a failure reuses the same
  key, and a fresh sheet-open gets a fresh one.

## Tests

- `UserServiceTest`: same key sent twice charges only once and returns an identical response;
  a different (or absent) key charges every time; the same key reused at a different location is
  treated as a new purchase.
- `UserControllerTest`: the `Idempotency-Key` header is forwarded to the service.
- `UserMapperVerificationTest`: the key survives a dto -> entity -> dto round trip.

## Follow-ups and open items

- **The `app.js` change is not yet verified against a running server.** No JS test harness exists
  for this file, and exercising the real payment sheet needs master mode (Add Funds is
  master-only) with real Braintree sandbox credentials plus a healthy JPA/MySQL dev database --
  none of which were available in the environment this was written in. Before shipping, run the
  app in master mode with Braintree sandbox credentials, open the payment sheet, and confirm via
  browser devtools that (a) a retried "Pay" tap within one sheet sends the same `Idempotency-Key`
  header and (b) a fresh sheet-open sends a different one.
- If this app ever grows a second API client, revisit the "always replay on mismatch" decision
  above -- it was chosen for a single first-party client, not as a permanent policy.
