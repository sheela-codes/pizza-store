# Pizza Store

A take-home exercise: an order builder that lets a customer assemble a pizza order and watch the total update, and a separate order service that receives the order, tracks its status and allows changes or cancellation until the kitchen starts it.

## Project layout

| Module | What it is |
|---|---|
| `pricing-core` | Plain Java library: the menu, the order model and the pricing engine. Shared by the other two modules so the total the customer sees always matches what the restaurant charges. |
| `order-service` | Spring Boot REST API: the restaurant's order service. Stores orders and owns the order lifecycle. |
| `order-cli` | Command-line order builder: the customer's app. Shows a running total and talks to the order service over HTTP. |

### Data model

![Data model](docs/data-model.drawio.svg)

### Order lifecycle

![Order lifecycle](docs/order-lifecycle.drawio.svg)

Both diagrams are draw.io files saved as SVG, so they render on GitHub and can still be opened and edited in draw.io or VS Code.

## How to run

_To do._

## Order service API

The service runs at `http://localhost:8080`. Requests and responses are JSON.

| Method | Path | Who | What it does |
|---|---|---|---|
| `POST` | `/orders` | Customer | Create an order. Safe to retry. |
| `GET` | `/orders/{id}` | Customer | Get an order and its status. |
| `PUT` | `/orders/{id}` | Customer | Replace the items, promo codes and tip, while the order is `NOT_STARTED`. |
| `DELETE` | `/orders/{id}` | Customer | Cancel the order, while it is `NOT_STARTED`. |
| `POST` | `/orders/{id}/advance` | Restaurant | Move the order one status forward. |

### Create an order: `POST /orders`

```http
POST /orders
Idempotency-Key: 4b8e2f6a-1c3d-4e5f-8a9b-0c1d2e3f4a5b
Content-Type: application/json
```
```json
{
  "name": "Sheela",
  "items": [
    { "size": "large", "quantity": 2, "toppings": ["pepperoni", "bacon"] },
    { "size": "small", "quantity": 1, "toppings": [] }
  ],
  "promoCodes": ["ILOVEPIZZA"],
  "tipType": "PERCENT",
  "tipValue": "15"
}
```

- `Idempotency-Key` is required: a UUID the client generates once per order and sends again, unchanged, on every retry of that create. It makes the request safe to retry.
- The server generates the order's `id` and returns it in the response.
- The client never sends totals. The server computes them.

| Result | Status |
|---|---|
| Created | `201 Created`, a `Location: /orders/{id}` header and the order |
| An order with this `Idempotency-Key` already exists (a retry) | `200 OK` and the existing order, unchanged |
| Invalid input, or the `Idempotency-Key` header is missing or not a UUID | `400 Bad Request` and an error |

### Get an order: `GET /orders/{id}`

`200 OK` and the order, `404 Not Found`, or `400 Bad Request` if the ID is not a valid UUID.

### Update an order: `PUT /orders/{id}`

The same body as create, without `name` (it cannot change), and with no `Idempotency-Key` header (a repeated update gives the same result anyway). The update replaces the items, promo codes and tip, and the server recomputes the totals.

| Result | Status |
|---|---|
| Updated | `200 OK` and the order |
| The order has started, been delivered or been cancelled | `409 Conflict` |
| The kitchen started the order at the same moment | `409 Conflict` |
| Invalid input, or the body contains a `name` | `400 Bad Request` |
| Not found | `404 Not Found` |

### Cancel an order: `DELETE /orders/{id}`

No body. The order is marked `CANCELLED`; nothing is deleted, so `GET` still returns it.

| Result | Status |
|---|---|
| Cancelled | `200 OK` and the order |
| Already cancelled (for example, a retried cancel) | `200 OK` and the order |
| The order has started or been delivered | `409 Conflict` |
| Not found | `404 Not Found` |

### Advance an order: `POST /orders/{id}/advance`

No body. Moves the order `NOT_STARTED` → `STARTED` → `READY_FOR_PICKUP` → `DELIVERED`, one step per call. This simulates the restaurant.

| Result | Status |
|---|---|
| Moved one step | `200 OK` and the order |
| Already `DELIVERED` or `CANCELLED` | `409 Conflict` |
| Not found | `404 Not Found` |

### The order in every response

```json
{
  "id": "9f1c2b7e-4a3d-4c8e-9b1a-2d6f0e5a7c31",
  "name": "Sheela",
  "status": "NOT_STARTED",
  "items": [
    { "size": "large", "quantity": 2, "toppings": ["pepperoni", "bacon"],
      "unitPrice": "14.28", "lineTotal": "28.56" },
    { "size": "small", "quantity": 1, "toppings": [],
      "unitPrice": "5.00", "lineTotal": "5.00" }
  ],
  "promoCodes": ["ILOVEPIZZA"],
  "subtotal": "33.56",
  "discount": "3.36",
  "tax": "1.96",
  "tip": "4.82",
  "total": "36.98",
  "createdAt": "2026-12-12T23:10:04Z",
  "updatedAt": "2026-12-12T23:10:04Z"
}
```

Amounts are decimal strings with exactly two decimals, so no client has to parse money as a floating-point number.

### Errors

Every error has the same shape: a code for programs and a message that can be shown to the customer.

```json
{
  "error": "ORDER_ALREADY_STARTED",
  "message": "Order 9f1c2b7e has already started and can no longer be changed."
}
```

| Code | Status | When |
|---|---|---|
| `INVALID_ORDER` | 400 | Invalid input, an unknown field, a missing or malformed `Idempotency-Key`, or an ID that is not a UUID |
| `ORDER_NOT_FOUND` | 404 | No order with this ID |
| `ORDER_ALREADY_STARTED` | 409 | Update or cancel after the kitchen started the order |
| `ORDER_CANCELLED` | 409 | Update of a cancelled order |
| `ORDER_CANNOT_ADVANCE` | 409 | Advance from `DELIVERED` or `CANCELLED` |
| `ORDER_CHANGED_CONCURRENTLY` | 409 | Someone else changed the order at the same moment; get it and try again |
| `INTERNAL_ERROR` | 500 | An unexpected server error; details are only in the server log |

## Assumptions

Where the brief leaves something open, these are the decisions made. (More to come.)

### Promo codes

- **An order can have more than one promo code.** The brief says SAVE5 "cannot be combined with" ILOVEPIZZA, which implies other combinations can exist.
- **Each promo lists the codes it cannot be combined with (a deny-list).** SAVE5 lists ILOVEPIZZA and ILOVEPIZZA lists SAVE5. A pair is rejected if either promo lists the other, so a conflict only has to be written on one side to take effect. A new promo combines with every other promo unless it, or another promo, says otherwise.
- **Conflicting codes are rejected with a clear message**, for example "SAVE5 cannot be combined with ILOVEPIZZA." The order is not changed.
- **The same code twice is rejected** ("ILOVEPIZZA is already applied").
- **Codes are not case-sensitive** (`ilovepizza` works). Unknown codes are rejected with a clear message.
- **Discounts are applied in the order the customer entered the codes.** With today's two codes this never matters, because they cannot be combined. If stacking promos were added, a priority on each promo could fix the order instead.

### Tips

- **The tip is given as `tipType` and `tipValue`.** `tipType` is `NONE`, `DOLLARS` or `PERCENT`; `tipValue` is a string such as `"5.00"` or `"17.5"`.
- **No `tipType`, or `NONE`, means no tip.** A `tipValue` with `NONE` is rejected.
- **`DOLLARS` or `PERCENT` without a `tipValue` means a tip of 0.**
- **A dollar tip** must be between $0 and $1,000. Digits after the second decimal place are dropped (truncated), so `36.99887` becomes $36.99: the customer is never charged more than they typed. The order builder shows the adjusted amount straight away, and the order service applies the same rule because both use `pricing-core`.
- **A percentage tip** can have any number of decimals and must be between 0% and 100%. It is calculated on the total after tax, and the resulting amount is rounded half-up to the cent like every other percentage. The tip itself is not taxed.
- **Only the tip amount is stored** (`tip_cents`). The type and value are part of the request, not the database.

### Updates, cancellation and retries

- **An update (PUT) replaces the items, promo codes and tip.** Only the name is fixed. The server recomputes all totals, so a percentage tip follows the new total.
- **Updates and cancellation are only allowed while the order is `NOT_STARTED`.**
- **Cancelling marks the order `CANCELLED`** instead of deleting it, so the customer can still look it up. Cancelling an order that is already cancelled succeeds, so a retried cancel is harmless.
- **A retried create returns the original order.** The server generates the order's ID; the client sends an `Idempotency-Key` (a UUID it generates once per order) and sends the same key on every retry. The key is stored with the order under a unique constraint, so a retry finds the existing order instead of creating a second one, even when the retry arrives while the first request is still running. If a request reuses a key with different contents, the original order is returned unchanged.
- **Duplicates are detected by the key, not by the order's contents.** Matching on contents (same name and items within a few minutes) was considered and rejected: it would block a customer who really wants the same order twice, and let through a retry whose contents had been edited.
- **The name cannot be changed, and unknown fields are rejected.** An update has no `name` field; sending one (or any misspelled field, such as `promocodes`) gives `400` instead of being silently ignored.
- **A change racing another change: exactly one wins.** Every order has a `version` number that goes up on each save, and a save only succeeds if the version is still the one that was read (`@Version`, optimistic locking). If the kitchen starts the order while the customer cancels it, one succeeds and the other gets `409 ORDER_CHANGED_CONCURRENTLY`. Orders are loaded for a change with `OPTIMISTIC_FORCE_INCREMENT`, so the check also happens when only the toppings change (for example pepperoni swapped for sausage, at the same price), which would otherwise change nothing in the `orders` row.
- **`DELIVERED` means handed to the customer**, whether by pickup or delivery. `DELIVERED` and `CANCELLED` are final.

### Storage

- **Orders are stored in H2, an SQL database that runs inside the order service, kept in memory.** Nothing needs to be installed, and every run starts with an empty database. Orders are lost when the service restarts. The brief allows in-memory storage.
- **It is still a real SQL database**, so the guarantees come from the database itself: the unique constraint on `idempotency_key` prevents duplicate orders, and the `version` column (optimistic locking) settles an update or cancel racing with the kitchen.
- **Toppings and promo codes may come back in a different order when an order is read.** Their tables have no position column. Line items keep their order (they are sorted by their sequential ID), and pricing is unaffected because totals are computed once, on create or update, and stored.
- **Switching to a file or to PostgreSQL is a configuration change** (the connection URL and a driver dependency); the Java code stays the same.

## Design write-up

### Pricing core

#### How money is represented

- **Amounts of money are whole cents stored in a `long`.** For example, $12.34 is stored as `1234`. Whole numbers are exact, so adding and multiplying amounts never introduces rounding errors. A `long` of cents also cannot hold a fraction of a cent, which matches the rule that every amount shown to the customer is in dollars and whole cents. It maps directly to the `BIGINT` columns in the database.
- **Rates and percentages are `BigDecimal`, created from strings.** Values such as 8% (`0.08`), 11% (`0.11`), 6.5% tax (`0.065`) or a customer's 17.5% tip (`0.175`) are fractions, not cents, so they cannot be stored in a `long`. `new BigDecimal("0.175")` is exactly 0.175.
- **Multiplying an amount by a rate is the only place rounding happens.** The multiplication is done in `BigDecimal` (exact), and the result is rounded once, half-up, back to whole cents. Every percentage in the system (topping prices, discounts, tax, percentage tips) goes through this one method, so rounding is consistent everywhere. The one deliberate exception is a dollar tip typed with more than two decimals: the extra digits are truncated rather than rounded, so the customer is never charged more than they entered.
- **`double` is never used for money or rates.** `double` stores numbers in binary and cannot represent most decimals exactly. The error is tiny, but with half-up rounding it can flip a result that should land exactly on a half cent:

  | Calculation | `double` result | Rounded | Correct |
  |---|---|---|---|
  | 17.5% tip on $1.80 (exactly 31.5¢) | 31.499999999999996 | 31¢ | **32¢** |
  | 14.5% tip on $1.00 (exactly 14.5¢) | 14.499999999999998 | 14¢ | **15¢** |

  The restaurant's fixed rates happen to work with `double` for typical amounts, but customers can type any tip percentage, so `BigDecimal` is used to be correct for every rate rather than checking cases one by one.
- **Alternatives considered.** `int` cents would also be exact here (up to about $21 million); `long` was chosen to match the database's `BIGINT`. `BigDecimal` dollars with two decimal places would also be correct, but every multiplication would need its own `setScale(2, HALF_UP)`, and `BigDecimal.equals` treats `2.0` and `2.00` as different.

#### Why records

Types that are just data (`Money`, `LineItem`, `Order`, `Quote`, `Tip` and the promo types) are Java records.

- **Immutable.** A record's fields are final and it has no setters, so an amount, an order or a quote cannot change halfway through a calculation, and they are safe to share between threads in the service.
- **Equality by value.** `Money.ofCents(500).equals(Money.ofCents(500))` is true, which is what pricing and tests need. A plain class would compare object identity unless `equals` and `hashCode` were written by hand.
- **Less code, fewer bugs.** The constructor, accessors, `equals`, `hashCode` and `toString` are generated, so there is nothing hand-written to get wrong.
- **Clear intent.** `record` tells the reader the type is plain data.

Classes that do work (`Menu`, `PricingEngine`, the promo registry) are ordinary classes. The JPA entities in `order-service` are also ordinary classes, because JPA needs to create an empty object, fill in its fields and change them later (for example the status and version), which records do not allow. The service converts between the `pricing-core` records and its entities.

### What was cut, and what comes next

- **A retried `advance` is not safe.** `advance` means "one step forward" without saying from where, so if the kitchen's reply is lost and it sends the request again, the order moves two steps (for example `STARTED` to `DELIVERED` instead of `READY_FOR_PICKUP`). The fix is to send the expected current status, `POST /orders/{id}/advance?from=STARTED`: if the order is already past it, the request is a repeat and returns the order without moving it. Left out because the kitchen is simulated by a person typing a CLI command on the same machine, where a lost reply is very unlikely.

## AI usage note

_To do._
