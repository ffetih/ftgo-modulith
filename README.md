# FTGO as a modular monolith

[![build](https://github.com/ffetih/ftgo-modulith/actions/workflows/build.yml/badge.svg)](https://github.com/ffetih/ftgo-modulith/actions/workflows/build.yml)

A small food delivery application: order, pay, cook, deliver. One application and one database, but with modules that
really are separate.

The domain comes from the book *Microservices Patterns* by Chris Richardson and its
[ftgo-monolith](https://github.com/microservices-patterns/ftgo-monolith). The code here is new. The same domain as
microservices is in [ftgo-application](https://github.com/ffetih/ftgo-application).

![The kitchen of a restaurant: new, accepted, in the kitchen and ready orders](docs/kitchen.png)

<img src="docs/order-and-courier.png" width="560" alt="The live order of the consumer, and the same delivery for the courier">

Java 25, Spring Boot 4, Spring Modulith, PostgreSQL, React. Payments with Stripe and 3-D Secure, login with OpenID
Connect.

## Start it

You need Java 25, Maven and Docker. Maven brings its own Node.js for the page.

```sh
mvn spring-boot:test-run
```

Open http://localhost:8094 in two windows, one of them private, and log in with a click on a name:

1. **rita** opens a restaurant with a menu.
2. **alice** orders something and stays on the page of her order.
3. **rita** accepts it and cooks, and the page of alice changes by itself.
4. **carl** starts to work and brings the food.
5. **alice** says how it was, and everybody sees it at the restaurant.
6. **rita** writes her mail address under "Menu" and sends herself the statement. It arrives at http://localhost:8096.
7. **amy** sees all of it in the office.

The page is in `web/` (React). To work on it, keep the application running, and in another terminal:
`cd web && npm run dev`. It is then on port 5173, and only with the fake login.

## The modules

| Module | What it knows | May use |
|---|---|---|
| `consumer` | who orders | nothing |
| `restaurant` | restaurants and menus | nothing |
| `payment` | money, and the payment provider | nothing |
| `order` | the order and its states | `consumer`, `restaurant`, `payment` |
| `courier` | who delivers, and when | `order` |
| `tracking` | what the consumer sees while waiting | `order`, `payment`, `courier` |
| `review` | how it was, after the food has arrived | `order`, `courier` |
| `report` | what the office sees: numbers, open orders, problems, statements | `order`, `payment`, `courier`, `restaurant` |
| `notification` | mails, and if they have arrived | `report`, `restaurant` |

```mermaid
flowchart LR
  order --> consumer
  order --> restaurant
  order --> payment
  courier -. asks and listens .-> order
  tracking -. asks and listens .-> order
  tracking -. listens .-> payment
  tracking -. listens .-> courier
  review -. asks .-> order
  review -. listens .-> courier
  report -. listens .-> order
  report -. listens .-> payment
  report -. listens .-> courier
  report -. asks .-> restaurant
  notification -. asks and listens .-> report
  notification -. asks .-> restaurant
```

There is never an arrow back, so `order` does not know that couriers exist. `review` and `report` came last, and they
show what that is good for: they have their own tables and only listen. Both needed one small change in `order`: a
question, "from which restaurant is this order of mine?", and an event that also says the restaurant and the total.

Every request, with a form to try it, is at http://localhost:8094/swagger-ui.html. Log in at the page first, and it works
as this user.

Each module writes this into its `package-info.java`, and a test checks it. Each module also has its own schema in the
database.

`shared` is the only package that every module may use. It holds two small values, `Money` and `Address`, and no rules of
the business.

| Request | Who | What it does |
|---|---|---|
| `GET /me` | everybody with a login | the name and the roles |
| `POST /consumers` | consumer | becomes a consumer |
| `GET /consumers/me` | consumer | `404` before that |
| `GET /consumers/{id}` | the same consumer | |
| `POST /restaurants` | restaurant | a new restaurant with its menu |
| `GET /restaurants` | everybody | all restaurants, without the menus |
| `GET /restaurants/mine` | restaurant | the own ones, with the menus |
| `GET /restaurants/{id}` | everybody | one restaurant with its menu |
| `PUT /restaurants/{id}/menu` | its owner | a new menu in place of the old one |
| `GET` and `PUT /restaurants/{id}/contact` | its owner | where the statements go, nobody else sees it |
| `POST /orders` | consumer | a new order, with the prices of the menu |
| `GET /orders` | consumer | the own orders, the newest first |
| `GET /orders?restaurantId=1` | its restaurant | the paid orders for the kitchen |
| `GET /orders/{id}` | its consumer, its restaurant | |
| `GET /payments/{orderId}` | who pays | |
| `POST /orders/{id}/accept` | its restaurant | takes it, and says when it will be ready |
| `POST /orders/{id}/preparing` | its restaurant | the kitchen starts |
| `POST /orders/{id}/ready` | its restaurant | the kitchen is done |
| `POST /orders/{id}/cancel` | its consumer, its restaurant | until the kitchen starts, the money goes back |
| `POST /couriers` | courier | becomes a courier |
| `GET /couriers/me` | courier | `404` before that |
| `GET /couriers/{id}` | the same courier | |
| `POST /couriers/{id}/on-duty` | the same courier | starts to work, and gets the next waiting delivery |
| `POST /couriers/{id}/off-duty` | the same courier | stops to work, not possible with a delivery |
| `GET /deliveries` | courier | the own deliveries, the newest first |
| `GET /deliveries/{orderId}` | its courier | |
| `POST /deliveries/{orderId}/picked-up` | its courier | possible when the kitchen is done |
| `POST /deliveries/{orderId}/delivered` | its courier | the consumer has it, the courier is free again |
| `GET /tracking?order=1&order=2` | consumer and restaurant | many at once, without those of others |
| `GET /tracking/{orderId}` | consumer and restaurant of the order | all that has happened with it |
| `GET /tracking/{orderId}/stream` | the same | and again after every change (server-sent events) |
| `POST /reviews` | consumer | one for each own order, after it has arrived |
| `GET /reviews/{orderId}` | the same consumer | the own review |
| `GET /reviews?restaurantId=1` | everybody | the newest reviews, without names |
| `GET /reviews/ratings?restaurant=1&restaurant=2` | everybody | the averages |
| `GET /reports/days?days=14&zone=Europe/Istanbul` | admin | orders, revenue and time to the door, for each day |
| `GET /reports/restaurants?days=30` | admin | the same for each restaurant |
| `GET /reports/couriers?days=30` | admin | what each courier has brought, and how long the food waited |
| `GET /reports/restaurants/{id}/statement?month=2026-12` | admin, its restaurant | what it has earned in a month, as PDF |
| `POST /reports/restaurants/{id}/statement/mail?month=2026-12` | admin, its restaurant | sends it, also again |
| `GET /reports/open-orders` | admin | for whom each order waits, and if it is late |
| `GET /reports/problems` | admin | refused refunds, and events that no listener could handle |
| `POST /reports/refused-refunds/{orderId}/done` | admin | somebody has taken care of it |
| `GET /notifications/statement-mails` | admin | the newest mails, and if they have arrived |

## Who may do what

Every request needs a login at an OpenID Connect provider. We know only the address of the issuer, and three things
decide:

1. **The token**: is it from our issuer, for our client, and still good? `SecurityConfiguration` checks it for all.
2. **The role**: `consumer`, `restaurant`, `courier` or `admin`. It stands next to every endpoint, and a test finds one without it.
3. **The owner**: is this my order? Only the module knows this. Somebody else's order is `404` and not `403`, so nobody
   learns which numbers exist.

There are two ways in, and after that the rules are the same:

| | What it sends | Where the token is |
|---|---|---|
| A program | the token, with every request | in the program |
| A browser | a session cookie that no script can read | on the server, the browser never sees it |

A browser also sends its cookie when another page asks for it. So every change needs a second value, which only our own
pages can read (CSRF). A request with a token does not need this. The roles are read at the login and stay as they are
until the session ends, 30 minutes after the last request.

The issuer is a tenant of [identity-provider](https://github.com/ffetih/identity-provider), which manages the users and
their roles.

### With the real identity provider

`mvn spring-boot:test-run` uses a fake: you click on a name, and nobody asks for a password. With the real one:

```sh
TENANT_SECRET=... scripts/identity-provider/setup.sh   # once: our clients, the roles, and who has them

set -a; . ./.env; set +a                               # the issuer and our secret, setup.sh wrote them
mvn spring-boot:test-run

export ALICE=$(scripts/identity-provider/login.py)     # the same for BOB and RITA
scripts/identity-provider/try.sh                       # who may do what, with real tokens
```

`setup.sh` uses only the Tenant API. It has no password of Keycloak, and no code here knows that Keycloak exists.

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

Some answers never change, for example that the amount is too small. Then we do not ask again: the payment is `DECLINED`.
When Stripe does not give money back, because the bank already argues about it, the payment is `REFUND_REFUSED`. That is
work for a person. An admin finds it under `GET /reports/problems`, and the consumer sees it at the order.

There are three providers:

| | How to start | Cards |
|---|---|---|
| Demo, inside the application | `mvn spring-boot:run` | all are fine, only `declined` is not |
| A small fake of Stripe, over HTTP | `mvn spring-boot:test-run` | as with Stripe |
| Stripe, with your own test key | `STRIPE_SECRET_KEY=sk_test_... mvn spring-boot:run` | `pm_card_visa`, `pm_card_visa_chargeDeclined`, `pm_card_threeDSecure2Required` and [others](https://docs.stripe.com/testing) |

`mvn spring-boot:test-run` also starts its own PostgreSQL, and has a page of a fake bank. A live key of Stripe is refused.

For the webhooks of the real Stripe, run `stripe listen --all-snapshot --forward-to localhost:8094/payments/webhooks/stripe`
and start the application with the secret that it prints, as `STRIPE_WEBHOOK_SECRET`. It also works without webhooks.

## Statements as PDF

A restaurant can download what it has earned in a month. [JasperReports](https://github.com/Jaspersoft/jasperreports)
draws it, and the design is in `src/main/resources/reports/statement.jrxml`. It can be opened with Jaspersoft Studio 7.

Jasper usually compiles Java code for a report. Here every expression in the file is only a name, and the texts come
ready from `StatementPdf`. So nothing has to be compiled, and the application needs no compiler.

### By mail

A restaurant that has told us its mail address gets the statement after the end of each month:

1. `report` looks every hour if a month is over, and says "ready" once for each restaurant. So it does not matter if the
   application was down on the first day.
2. `notification` hears it, and saves the mail together with the wish to send it.
3. After that, and without a transaction, it gets the file from `report` and talks to the mail server.

When the server has no time, we try again until it works. When it does not know the address, we stop, and an admin sees
it. If we do not hear the answer, the mail can come twice, but with the same `Message-ID`.

On your computer no mail leaves it: [Mailpit](https://mailpit.axllent.org) takes them all. With `test-run` it is at
http://localhost:8096, with `docker compose up` at http://localhost:8025. For a real server set `MAIL_HOST`, `MAIL_PORT`,
`MAIL_USERNAME`, `MAIL_PASSWORD` and `MAIL_FROM`.

## Live tracking

The page of an order changes by itself, from the payment to the door.

`tracking` only listens to the events of `order`, `payment` and `courier`, and none of them knows about it. It always
sends the whole story of an order and not only the news, so a browser that was away for a moment misses nothing.

A browser cannot send a token with server-sent events, but it always sends its cookie. That is one more reason for the
login on the server. With a token, the stream works too: `curl -N`.

## License

Apache License 2.0, see [LICENSE](LICENSE).
