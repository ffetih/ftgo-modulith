# FTGO as a modular monolith

A small food delivery application: order, pay, cook, deliver. One application and one database, but with modules that
really are separate.

The domain comes from the book *Microservices Patterns* by Chris Richardson and its
[ftgo-monolith](https://github.com/microservices-patterns/ftgo-monolith). The code here is new. The same domain as
microservices is in [ftgo-application](https://github.com/ffetih/ftgo-application).

## The modules

| Module | What it knows | May use |
|---|---|---|
| `consumer` | who orders | nothing |
| `restaurant` | restaurants and menus | nothing |
| `payment` | money, and the payment provider | nothing |
| `order` | the order and its states | `consumer`, `restaurant`, `payment` |
| `courier` | who delivers, and when | `order` |
| `tracking` | what the consumer sees while waiting | `order`, `payment`, `courier` |

Each module writes this into its `package-info.java`, and a test checks it. Each module also has its own schema in the
database.

`shared` is the only package that every module may use. It holds two small values, `Money` and `Address`, and no rules of
the business.

| Request | What it does |
|---|---|
| `POST /consumers` | a new consumer |
| `GET /consumers/{id}` | one consumer |
| `POST /restaurants` | a new restaurant with its menu |
| `GET /restaurants/{id}` | one restaurant with its menu |
| `PUT /restaurants/{id}/menu` | a new menu in place of the old one |
| `POST /orders` | a new order, with the prices of the menu |
| `GET /orders/{id}` | one order |
| `GET /payments/{orderId}` | the payment of one order |
| `POST /orders/{id}/accept` | the restaurant takes it, and says when it will be ready |
| `POST /orders/{id}/preparing` | the kitchen starts |
| `POST /orders/{id}/ready` | the kitchen is done |
| `POST /orders/{id}/cancel` | possible until the kitchen starts, the money goes back |
| `POST /couriers` | a new courier |
| `GET /couriers/{id}` | one courier |
| `POST /couriers/{id}/on-duty` | starts to work, and gets the next waiting delivery |
| `POST /couriers/{id}/off-duty` | stops to work, not possible with a delivery |
| `GET /deliveries/{orderId}` | the delivery of one order |
| `POST /deliveries/{orderId}/picked-up` | possible when the kitchen is done |
| `POST /deliveries/{orderId}/delivered` | the consumer has it, the courier is free again |
| `GET /tracking/{orderId}` | all that has happened with one order |
| `GET /tracking/{orderId}/stream` | the same, and again after every change (server-sent events) |

## How the modules talk

A module calls another one directly when it needs the answer now: `order` asks `restaurant` for the prices.

A module publishes an event when others may want to know, and does not care who. `order` says "accepted", and `courier`
looks for somebody who brings it. The event is saved together with the order. When the listener fails, it gets the event
again, about every 30 seconds.

## Money

The payment provider is not in our transaction, so the order waits for it:

1. `POST /orders` saves the order and the wish for a payment together, and answers `AWAITING_PAYMENT`.
2. After that, and without a transaction, `payment` asks the provider.
3. The answer comes as an event. The order is then `PLACED` or `PAYMENT_DECLINED`.

When the provider does not answer, we do not know if it has the money. So `payment` first announces the charge, saves
its id, and only then takes the money. After a lost answer it asks what became of this id. When somebody cancels in the
meantime, we wait for the answer and give the money back.

Some banks want to hear from the consumer that it is really him (3-D Secure):

1. `GET /payments/{orderId}` shows `NEEDS_CONFIRMATION` and a `confirmationUrl`. The browser goes there.
2. After that, two things can tell us: the browser comes back to `/payments/return`, and Stripe calls our webhook.
3. Both can be forged, late or lost. So they only tell us to ask Stripe, and only that answer counts.
4. After 15 minutes without an answer we close the payment. If the consumer was faster, we find it here at the latest.

There are three providers:

| | How to start | Cards |
|---|---|---|
| Demo, inside the application | `mvn spring-boot:run` | all are fine, only `declined` is not |
| A small fake of Stripe, over HTTP | `mvn spring-boot:test-run` | as with Stripe |
| Stripe, with your own test key | `STRIPE_SECRET_KEY=sk_test_... mvn spring-boot:run` | `pm_card_visa`, `pm_card_visa_chargeDeclined`, `pm_card_threeDSecure2Required` and [others](https://docs.stripe.com/testing) |

`mvn spring-boot:test-run` also starts its own PostgreSQL, and has a page of a fake bank. A live key of Stripe is refused.

For the webhooks of the real Stripe, run `stripe listen --all-snapshot --forward-to localhost:8080/payments/webhooks/stripe`
and start the application with the secret that it prints, as `STRIPE_WEBHOOK_SECRET`. It also works without webhooks.

## Live tracking

Open `http://localhost:8080/track.html?order=1`. The page changes by itself, from the payment to the door.

`tracking` only listens to the events of `order`, `payment` and `courier`, and none of them knows about it. It always
sends the whole story of an order and not only the news, so a browser that was away for a moment misses nothing.

There is no login in this example yet. Everybody can see every order.

## License

Apache License 2.0, see [LICENSE](LICENSE).
