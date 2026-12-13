# Pizza Store

A take-home exercise: an order builder that lets a customer assemble a pizza order and watch the total update, and a separate order service that receives the order, tracks its status and allows changes or cancellation until the kitchen starts it.

## Project layout

| Module | What it is |
|---|---|
| `pricing-core` | Plain Java library: the menu, the order model and the pricing engine. Shared by the other two modules so the total the customer sees always matches what the restaurant charges. |
| `order-service` | Spring Boot REST API: the restaurant's order service. Stores orders and owns the order lifecycle. |
| `order-cli` | Menu-driven command-line app: the customer's order builder, plus a simulated kitchen. Shows a running total while the order is built and talks to the order service over HTTP. |

### Data model

![Data model](docs/data-model.drawio.svg)

### Order lifecycle

![Order lifecycle](docs/order-lifecycle.drawio.svg)

Both diagrams are draw.io files saved as SVG, so they render on GitHub and can still be opened and edited in draw.io or VS Code.

## How to run

Needs Java 21. The Gradle wrapper downloads everything else.

```bash
./gradlew test                                   # run all tests

./gradlew :order-service:bootRun                 # terminal 1: the order service on http://localhost:8080

./gradlew :order-cli:installDist                 # terminal 2: build the CLI once...
order-cli/build/install/order-cli/bin/order-cli  # ...and start it
```

The CLI talks to `http://localhost:8080` by default; pass another URL as its first argument to change it. (`./gradlew :order-cli:run` also works, but Gradle's progress output gets in the way of an interactive menu.)

**A quick demo** (the worked example from the brief):

1. `1` Add a pizza → `3` Large → toppings `1, 7` (pepperoni, bacon) → quantity `2`
2. `1` Add a pizza → `1` Small → Enter (no toppings) → Enter (quantity 1)
3. `4` Promo codes → `1` Add → `ILOVEPIZZA`
4. `5` Add a tip → `15%`. The running total is now **$36.98**.
5. `7` Place my order → a name. The service confirms the same total and returns the order ID.
6. `11` Kitchen: move an order forward → pick the order. It is now `STARTED`.
7. `10` Cancel my order → refused: the kitchen has started it.

## Order service API

The service runs at `http://localhost:8080`. Requests and responses are JSON.

| Method | Path | Who | What it does |
|---|---|---|---|
| `POST` | `/orders` | Customer | Create an order. Safe to retry. |
| `GET` | `/orders/{id}` | Customer | Get an order and its status. |
| `PUT` | `/orders/{id}` | Customer | Replace the items, promo codes and tip, while the order is `NOT_STARTED`. |
| `DELETE` | `/orders/{id}` | Customer | Cancel the order, while it is `NOT_STARTED`. |
| `POST` | `/orders/{id}/advance` | Restaurant | Move the order one status forward. |
| `GET` | `/orders` | Restaurant | List orders, newest first, optionally by status. |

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

### List orders: `GET /orders`

The restaurant's view of all orders (not authenticated; see Assumptions).

```http
GET /orders
GET /orders?status=NOT_STARTED
GET /orders?status=NOT_STARTED,STARTED,READY_FOR_PICKUP
```

`200 OK` and a JSON array of orders, newest first, at most the latest 100. `status` is optional and takes one or more statuses separated by commas. An unknown status gives `400 Bad Request`.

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

## The order CLI

A menu-driven app. It covers both sides: the customer builds and places orders, and a simulated kitchen moves them forward.

```
2 orders in progress · New order: 1 pizza, $5.33
What would you like to do?
  1. Add a pizza
  2. Remove a pizza
  3. Change a pizza (size, toppings or quantity)
  4. Promo codes
  5. Add a tip
  6. Review my order
  7. Place my order
  8. My orders (status of each order)
  9. Update my order
  10. Cancel my order
  11. Kitchen: move an order forward (restaurant side, simulated)
  12. Kitchen: list all orders (restaurant side)
  0. Quit
```

- **Building an order (1–6) is local.** Sizes and toppings are listed from `pricing-core`'s menu with their prices for the chosen size, so a new size or topping appears without changing the CLI. Every change is checked by `pricing-core` before it is applied (an unknown combination of promo codes, or more than 20 pizzas, is refused with the reason), and the order with its running total is printed after each change.
- **Placing an order (7)** sends it with an `Idempotency-Key`. If the service does not answer, choosing "Place my order" again is safe: the same key is reused until a placement succeeds, so the order cannot be placed twice.
- **My orders (8)** lists the orders placed in this session with their current status, refreshed from the service. An order from an earlier session can be looked up by its ID.
- **Update (9) and cancel (10)** work on an order in progress: with one, it is used straight away; with several, the customer picks one. An update is edited in a sub-menu and sent only on "Send my changes". With no order placed, "Update my order" edits the order being built instead.
- **The kitchen (11, 12)** sees every order in the restaurant, not only this session's. It lists the orders in progress with their full order IDs and moves the one it picks one step forward.

**Retries.** Every request times out after 3 seconds and is tried up to 3 times, waiting 0.5 s and then 1 s. Only a timeout, a connection error or a `5xx` is retried; a `4xx` is shown to the customer. Create, get, list, update and cancel are retried; `advance` is not (see "What was cut").

**Structure.** `OrderBuilder` (the model) holds the order being built and notifies its listeners after each change; `OrderPrinter` (the view) is one of them and prints the running total (Observer). `MenuController` (the controller) shows the menus and calls the builder or the service. `Prompt` reads answers and asks again when one is invalid. `OrderServiceClient` sends the HTTP requests and handles retries.

## Tests

`./gradlew test` runs 61 tests: 18 in `pricing-core`, 16 in `order-service` and 27 in `order-cli`.

### Invariants covered

**Pricing (`pricing-core`)**
- The worked example to the cent: $33.56 subtotal, $3.36 ILOVEPIZZA, $1.96 tax, 15% tip $4.82, total $36.98.
- The total is always the sum of its parts (subtotal − discount + tax + tip).
- Percentages round half-up to the cent, in one place (`Money.percent`).
- A dollar tip with more than two decimals is truncated (`36.99887` → `$36.99`); a percent tip can have any decimals.
- The tip is not taxed.
- SAVE5 applies only when the pre-tax total is strictly over $20.
- SAVE5 and ILOVEPIZZA are rejected together, in either order; codes are case-insensitive; unknown codes are rejected.
- At most 20 pizzas per order; an empty order can be quoted but not submitted; invalid input gives a clear message.
- **Extensibility:** a new size, a new topping category and a new promo work without changing the pricing engine.

**Order service API (`OrderApiTest`)**
- Create returns `201` with a `Location` header, and the server's totals match the worked example.
- A retry with the same `Idempotency-Key` returns `200` and the original order, unchanged, even with a different body.
- The `Idempotency-Key` header is required and must be a UUID.
- Unknown fields are rejected, including `name` on an update.
- Invalid orders are rejected by the server (`400`), not only by the client.
- Unknown order → `404`; malformed ID → `400`.
- An update recomputes the totals, and is rejected (`409`) once the kitchen has started.
- Cancel works only before the kitchen starts, and repeating it is harmless; a cancelled order cannot be updated.
- The lifecycle advances one step at a time and stops at `DELIVERED`.
- Money in responses is a string with exactly two decimals.
- The order list is newest first and filters by one or several statuses; an unknown status → `400`.

**Races (`OrderConcurrencyTest`)**
- 10 simultaneous creates with the same key → exactly one order in the database, and every caller gets it.
- Cancel racing the kitchen start → the kitchen wins and the cancel fails; the order is not cancelled.
- A same-price topping swap racing the kitchen start → the swap fails (this is what `@Lock(OPTIMISTIC_FORCE_INCREMENT)` adds on top of `@Version`).

The two race tests run their steps in a fixed order (the customer reads, the kitchen commits in another transaction, then the customer saves), so they do not depend on timing.

**The CLI's retries (`OrderServiceClientTest`, against a local HTTP server that misbehaves on purpose)**
- `500`, `500`, then `201` → the order is created, and all three attempts send the same `Idempotency-Key`.
- A request that times out is retried and succeeds on the second attempt.
- A `400` is not retried; `advance` is sent only once; the client gives up after three attempts.

**The CLI's behaviour (`MenuControllerTest`, scripted answers and a fake service)**
- The running total reaches the worked example ($36.98); topping prices are shown for the chosen size.
- Wrong answers are asked again; invalid changes (such as SAVE5 with ILOVEPIZZA) are refused and the order is unchanged; switching promo codes works by removing one first.
- A pizza's size, toppings or quantity can be changed, leaving the rest as it was.
- Placing again after no answer reuses the same `Idempotency-Key`; the next order gets a new key and asks for a name again.
- With several orders in progress, the customer picks which one to cancel; an update is sent only on "Send my changes".
- Update and cancel are refused once the kitchen has started; a delivered order stays in "My orders" but is no longer in progress.
- The kitchen can pick any order in progress, including one placed from another client, and only that order moves.

### Not covered

- Several instances of the service at once, and load or performance testing.
- A retried `advance` (a known gap; see "What was cut").
- The CLI against the real service end to end (it is tested against a fake service and a fake HTTP server; the real service was checked by hand).

## Assumptions

Where the brief leaves something open, these are the decisions made.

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

### Restaurant side

- **The restaurant is simulated** by two endpoints, `POST /orders/{id}/advance` and `GET /orders`, driven from the CLI's kitchen options. There is no timer: an order moves only when the kitchen moves it.
- **The restaurant endpoints are not authenticated.** In a real system they would be for restaurant staff only; here anyone who can reach the service can list every order or advance one.
- **The order list returns at most the latest 100 orders, newest first**, so a response cannot grow without limit. There is no paging.
- **The CLI remembers the orders placed in this session.** The customer never has to type an order ID unless they restart the CLI; then they can look an order up by the ID printed when it was placed.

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

- **A retried `advance` is not safe.** `advance` means "one step forward" without saying from where, so if the kitchen's reply is lost and it sends the request again, the order moves two steps (for example `STARTED` to `DELIVERED` instead of `READY_FOR_PICKUP`). The fix is to send the expected current status, `POST /orders/{id}/advance?from=STARTED`: if the order is already past it, the request is a repeat and returns the order without moving it. Left out because the kitchen is simulated by a person using the CLI on the same machine, where a lost reply is very unlikely.
- **Authentication.** The restaurant endpoints (`GET /orders`, `advance`) should be for staff only, and a customer should only see and change their own orders. Today the order ID (an unguessable UUID) is the only proof that an order is yours.
- **A short order code.** UUIDs are hard to read out or type. A short random code (for example `K7Q2XM`, unique and hard to guess) could be shown to the customer instead. A sequential number would be easy to type but guessable, so anyone could cancel someone else's order.
- **Paging** for the order list, instead of the latest 100.
- **The menu and promo rules in a configuration file**, so the restaurant can change prices or add a promo without a release. The code is ready for it: `Menu` and `PromoRegistry` are built from data.
- **Bulk and catering orders** above the 20-pizza limit.
- **A real kitchen**: orders moving on their own (a timer or a kitchen app) instead of by hand.
- **PostgreSQL** instead of in-memory H2, and running several instances of the service (the duplicate-create and version checks already rely on the database, so they would hold).

## AI usage note

I used Claude as a pair programmer: for design discussions (data model, API, concurrency), for generating code and tests one step at a time, and for drafting this README. 
I reviewed each step before moving on, simplified the approach, added orm and state machine diagrams. Ran the builds and tests myself.

An AI suggestion/s I changed: 
1.  Claude's first design used a client-generated UUID as the order's ID, doubling as the idempotency key. I didn't want clients choosing order IDs, so I asked for alternatives. We switched to server-generated IDs plus a separate Idempotency-Key header stored under a unique constraint, which is the pattern payment APIs use. 
2. Claude proposed keeping a name field in the update request only so it could be rejected. I removed it, and unknown fields are now rejected globally, which also catches typos like promocodes.

An invariant I verified myself :  The same-price topping swap racing the kitchen start must fail. I commented out @Lock(OPTIMISTIC_FORCE_INCREMENT) in OrderRepository, ran OrderConcurrencyTest, and saw the swap test fail (the sausage slipped in after the order started). I restored the lock and the test passed. So the test really detects the bug, and the lock is what fixes it.

I rejected the typed-command CLI for a menu and drove the usability and design myself. 
Upon testing CLI I found the "finished order stays current" and "can't place a second order" bugs by testing it myself.