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

`consumer`, `restaurant` and `order` are ready. The other modules are still empty.

| Request | What it does |
|---|---|
| `POST /consumers` | a new consumer |
| `GET /consumers/{id}` | one consumer |
| `POST /restaurants` | a new restaurant with its menu |
| `GET /restaurants/{id}` | one restaurant with its menu |
| `PUT /restaurants/{id}/menu` | a new menu in place of the old one |
| `POST /orders` | a new order, with the prices of the menu |
| `GET /orders/{id}` | one order |
| `POST /orders/{id}/accept` | the restaurant takes it, and says when it will be ready |
| `POST /orders/{id}/preparing` | the kitchen starts |
| `POST /orders/{id}/ready` | the kitchen is done |
| `POST /orders/{id}/cancel` | possible until the kitchen starts |

## Start

You need Java 25, Maven 3.6.3 or newer, and Docker.

```sh
mvn verify                    # all tests, they start their own PostgreSQL

docker compose up -d --wait   # PostgreSQL for the application
mvn spring-boot:run           # http://localhost:8080/actuator/health
```

After the tests, pictures of the modules are in `target/spring-modulith-docs`.

## License

Apache License 2.0, see [LICENSE](LICENSE).
