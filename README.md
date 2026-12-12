# Pizza Store

A take-home exercise: an order builder that lets a customer assemble a pizza order and watch the total update, and a separate order service that receives the order, tracks its status and allows changes or cancellation until the kitchen starts it.

## Project layout

| Module | What it is |
|---|---|
| `pricing-core` | Plain Java library: the menu, the order model and the pricing engine. Shared by the other two modules so the total the customer sees always matches what the restaurant charges. |
| `order-service` | Spring Boot REST API: the restaurant's order service. Stores orders and owns the order lifecycle. |
| `order-cli` | Command-line order builder: the customer's app. Shows a running total and talks to the order service over HTTP. |

Design diagrams are in [`docs/`](docs/): the data model (`data-model.drawio`) and the order lifecycle (`order-lifecycle.drawio`).

## How to run

_To do._

## Order service API

_To do._

## Assumptions

Where the brief leaves something open, these are the decisions made. (More to come.)

### Promo codes

- **An order can have more than one promo code.** The brief says SAVE5 "cannot be combined with" ILOVEPIZZA, which implies other combinations can exist.
- **Each promo lists the codes it cannot be combined with (a deny-list).** SAVE5 lists ILOVEPIZZA and ILOVEPIZZA lists SAVE5. A pair is rejected if either promo lists the other, so a conflict only has to be written on one side to take effect. A new promo combines with every other promo unless it, or another promo, says otherwise.
- **Conflicting codes are rejected with a clear message**, for example "SAVE5 cannot be combined with ILOVEPIZZA." The order is not changed.
- **The same code twice is rejected** ("ILOVEPIZZA is already applied").
- **Codes are not case-sensitive** (`ilovepizza` works). Unknown codes are rejected with a clear message.
- **Discounts are applied in the order the customer entered the codes.** With today's two codes this never matters, because they cannot be combined. If stacking promos were added, a priority on each promo could fix the order instead.

## Design write-up

### Pricing core

#### How money is represented

- **Amounts of money are whole cents stored in a `long`.** For example, $12.34 is stored as `1234`. Whole numbers are exact, so adding and multiplying amounts never introduces rounding errors. A `long` of cents also cannot hold a fraction of a cent, which matches the rule that every amount shown to the customer is in dollars and whole cents. It maps directly to the `BIGINT` columns in the database.
- **Rates and percentages are `BigDecimal`, created from strings.** Values such as 8% (`0.08`), 11% (`0.11`), 6.5% tax (`0.065`) or a customer's 17.5% tip (`0.175`) are fractions, not cents, so they cannot be stored in a `long`. `new BigDecimal("0.175")` is exactly 0.175.
- **Multiplying an amount by a rate is the only place rounding happens.** The multiplication is done in `BigDecimal` (exact), and the result is rounded once, half-up, back to whole cents. Every percentage in the system (topping prices, discounts, tax, percentage tips) goes through this one method, so rounding is consistent everywhere.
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

## AI usage note

_To do._
