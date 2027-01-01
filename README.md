# FTGO as a modular monolith

[![build](https://github.com/ffetih/ftgo-modulith/actions/workflows/build.yml/badge.svg)](https://github.com/ffetih/ftgo-modulith/actions/workflows/build.yml)

A small food delivery application: order, pay, cook, deliver. One application and one database, but with modules that
really are separate.

The domain comes from the book *Microservices Patterns* by Chris Richardson and its
[ftgo-monolith](https://github.com/microservices-patterns/ftgo-monolith). The code here is new. The same domain as
microservices is in [ftgo-application](https://github.com/ffetih/ftgo-application).

![The kitchen of a restaurant: new, accepted, in the kitchen and ready orders](docs/modules/ROOT/images/kitchen.png)

<img src="docs/modules/ROOT/images/order-and-courier.png" width="560" alt="The live order of the consumer, and the same delivery for the courier">

Java 25, Spring Boot 4, Spring Modulith, PostgreSQL, React. Payments with Stripe and 3-D Secure, login with OpenID
Connect. It runs twice in Kubernetes, and Argo CD brings each new version.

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
6. **rita** writes her mail address under "Menu". The code for it arrives at http://localhost:8096, and then also her
   statement.
7. **amy** sees all of it in the office.

What happened inside after each click is at http://localhost:8097, in Jaeger.

With the real login, the real Stripe or your own database:
[Start it](https://ffetih.github.io/ftgo-modulith/start.html).

## How it is made

```mermaid
flowchart BT
  order --> consumer
  order --> restaurant
  order --> payment
  courier --> order
  tracking --> order
  tracking --> payment
  tracking --> courier
  review --> order
  review --> courier
  report --> order
  report --> payment
  report --> courier
  report --> restaurant
  notification --> report
  notification --> restaurant
```

A line goes to the module that is used. There is never a way back, so `order` does not know that couriers
exist. Each module has its own schema in the database, and a test checks that no module uses code of another one that it
may not use.

The [documentation](https://ffetih.github.io/ftgo-modulith) tells the rest:

- [The modules](https://ffetih.github.io/ftgo-modulith/architecture/modules.html), and
  [the way of an order](https://ffetih.github.io/ftgo-modulith/architecture/order-journey.html) through them
- [Events](https://ffetih.github.io/ftgo-modulith/architecture/events.html), and why none gets lost without Kafka
- [Money](https://ffetih.github.io/ftgo-modulith/architecture/money.html), when the bank asks back or does not answer
- [Login and rights](https://ffetih.github.io/ftgo-modulith/architecture/login.html)
- [Settings and problems](https://ffetih.github.io/ftgo-modulith/operations.html)
- [Where the time goes](https://ffetih.github.io/ftgo-modulith/traces.html), one order in Jaeger
- [Three people in a browser](https://ffetih.github.io/ftgo-modulith/browser-tests.html), tested with Playwright
- [All requests](https://ffetih.github.io/ftgo-modulith/api.html), and with a form to try them at
  http://localhost:8094/swagger-ui.html
- [On Kubernetes](https://ffetih.github.io/ftgo-modulith/kubernetes.html), twice and with Argo CD
- [Why it is like this](https://ffetih.github.io/ftgo-modulith/decisions/0001-one-application.html), ten decisions

It is made from `docs/`: `cd docs && npm ci && npm run build`, and open `docs/build/site/index.html`.

## License

Apache License 2.0, see [LICENSE](LICENSE).
