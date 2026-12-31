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

Today the modules are empty. This is the frame.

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
