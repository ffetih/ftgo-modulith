package io.github.ffetih.ftgo.payment;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Behaves like the small part of Stripe that we use, and can also do what the real one does only on a bad day. */
public class FakeStripe implements AutoCloseable {

  public static final String WEBHOOK_SECRET = "whsec_fake";

  /** What goes wrong with the next request that moves money. The money has moved in both cases. */
  enum Trouble { NONE, NO_ANSWER, ERROR_500 }

  private final HttpServer server;

  private final HttpClient http = HttpClient.newHttpClient();

  private final Map<String, Intent> intents = new ConcurrentHashMap<>();

  private final AtomicInteger numbers = new AtomicInteger();

  private volatile Trouble next = Trouble.NONE;

  private volatile String webhookUrl;

  private FakeStripe(HttpServer server) {
    this.server = server;
  }

  public static FakeStripe start() {
    try {
      var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      var stripe = new FakeStripe(server);
      server.createContext("/", stripe::handle);
      server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
      server.start();
      return stripe;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  public String url() {
    return "http://localhost:" + server.getAddress().getPort();
  }

  @Override
  public void close() {
    server.stop(0);
  }

  /** Where to tell that the bank has answered. With null nobody is told, as if the message was lost. */
  public void sendWebhooksTo(String url) {
    webhookUrl = url;
  }

  void nextTime(Trouble trouble) {
    next = trouble;
  }

  Intent intent(String id) {
    return intents.get(id);
  }

  private void handle(HttpExchange exchange) throws IOException {
    var form = parse(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    var path = exchange.getRequestURI().getPath().split("/");
    var post = exchange.getRequestMethod().equals("POST");
    var key = exchange.getRequestHeaders().getFirst("Authorization");

    if (path.length > 2 && path[1].equals("bank")) {
      bank(exchange, intents.get(path[2]), path.length > 3 ? path[3] : null);
    } else if (key == null || !key.startsWith("Bearer sk_test_")) {
      answer(exchange, 401, error("invalid_request_error", null, null));
    } else if (post && path.length == 3 && path[2].equals("payment_intents")
        && Long.parseLong(form.get("amount")) < 50) {
      answer(exchange, 400, error("invalid_request_error", "amount_too_small", "amount"));
    } else if (post && path.length == 3 && path[2].equals("payment_intents")) {
      var id = "pi_" + numbers.incrementAndGet();
      var intent = new Intent(id, Long.parseLong(form.get("amount")), form.get("currency"));
      intents.put(id, intent);
      answer(exchange, 200, intent.toJson());
    } else if (post && path.length == 5 && path[4].equals("confirm")) {
      confirm(exchange, intents.get(path[3]), form.get("payment_method"), form.get("return_url"));
    } else if (post && path.length == 5 && path[4].equals("cancel")) {
      cancel(exchange, intents.get(path[3]));
    } else if (post && path.length == 3 && path[2].equals("refunds")) {
      refund(exchange, intents.get(form.get("payment_intent")));
    } else if (!post && path.length == 4 && intents.containsKey(path[3])) {
      answer(exchange, 200, intents.get(path[3]).toJson());
    } else {
      answer(exchange, 404, error("invalid_request_error", "resource_missing", null));
    }
  }

  private void confirm(HttpExchange exchange, Intent intent, String card, String returnUrl) throws IOException {
    synchronized (intent) {
      if (!intent.status.equals("requires_payment_method")) {
        answer(exchange, 400, error("invalid_request_error", "payment_intent_unexpected_state", null));
      } else if (!card.startsWith("pm_card_")) {
        answer(exchange, 400, error("invalid_request_error", "resource_missing", "payment_method"));
      } else if (card.contains("threeDSecure")) {
        intent.attempts++;
        intent.status = "requires_action";
        intent.bankUrl = url() + "/bank/" + intent.id;
        intent.returnUrl = returnUrl;
        intent.declineAfterwards = card.contains("Declined");
        answerWithTrouble(exchange, 200, intent.toJson());
      } else if (card.contains("Declined")) {
        intent.attempts++;
        intent.lastError = "card_declined";
        answerWithTrouble(exchange, 402, error("card_error", intent.lastError, null));
      } else {
        intent.attempts++;
        intent.status = "succeeded";
        answerWithTrouble(exchange, 200, intent.toJson());
      }
    }
  }

  private void cancel(HttpExchange exchange, Intent intent) throws IOException {
    synchronized (intent) {
      if (intent.status.equals("succeeded") || intent.status.equals("canceled")) {
        answer(exchange, 400, error("invalid_request_error", "payment_intent_unexpected_state", null));
      } else {
        intent.status = "canceled";
        answer(exchange, 200, intent.toJson());
      }
    }
  }

  /** The page of the bank, for a person in the browser. After the answer it sends the person back to the shop. */
  private void bank(HttpExchange exchange, Intent intent, String answer) throws IOException {
    if (answer == null) {
      exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
      send(exchange, 200, """
          <!doctype html>
          <title>Fake bank</title>
          <body style="font-family: sans-serif; text-align: center; margin-top: 4em">
          <h1>Fake bank</h1>
          <p>Do you want to pay %s.%02d %s?</p>
          <p><a href="/bank/%4$s/yes">Yes, it is me</a> &nbsp; <a href="/bank/%4$s/no">No</a></p>
          """.formatted(intent.amount / 100, intent.amount % 100, intent.currency, intent.id));
      return;
    }
    synchronized (intent) {
      if (intent.status.equals("requires_action")) {
        if (answer.equals("yes") && !intent.declineAfterwards) {
          intent.status = "succeeded";
        } else {
          intent.status = "requires_payment_method";
          intent.lastError = answer.equals("yes") ? "card_declined" : "payment_intent_authentication_failure";
        }
        sendWebhook(intent);
      }
    }
    exchange.getResponseHeaders().set("Location", intent.returnUrl + "?payment_intent=" + intent.id);
    exchange.sendResponseHeaders(302, -1);
    exchange.close();
  }

  private void sendWebhook(Intent intent) {
    if (webhookUrl == null) {
      return;
    }
    var type = intent.status.equals("succeeded") ? "payment_intent.succeeded" : "payment_intent.payment_failed";
    var body = "{\"id\": \"evt_1\", \"type\": \"%s\", \"data\": {\"object\": %s}}".formatted(type, intent.toJson());
    var time = String.valueOf(Instant.now().getEpochSecond());
    var signature = StripeSignature.sign(time, body.getBytes(StandardCharsets.UTF_8), WEBHOOK_SECRET);
    http.sendAsync(HttpRequest.newBuilder(URI.create(webhookUrl))
        .header("Content-Type", "application/json")
        .header("Stripe-Signature", "t=" + time + ",v1=" + signature)
        .POST(HttpRequest.BodyPublishers.ofString(body))
        .build(), HttpResponse.BodyHandlers.discarding());
  }

  private void refund(HttpExchange exchange, Intent intent) throws IOException {
    synchronized (intent) {
      if (intent.disputed) {
        answer(exchange, 400, error("invalid_request_error", "charge_disputed", null));
      } else if (intent.refunds > 0) {
        answer(exchange, 400, error("invalid_request_error", "charge_already_refunded", null));
      } else {
        intent.refunds++;
        answerWithTrouble(exchange, 200, "{\"id\": \"re_1\", \"object\": \"refund\", \"status\": \"succeeded\"}");
      }
    }
  }

  private void answerWithTrouble(HttpExchange exchange, int status, String body) throws IOException {
    var trouble = next;
    next = Trouble.NONE;
    switch (trouble) {
      case NONE -> answer(exchange, status, body);
      case NO_ANSWER -> exchange.close();
      case ERROR_500 -> answer(exchange, 500, error("api_error", null, null));
    }
  }

  private static void answer(HttpExchange exchange, int status, String body) throws IOException {
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    send(exchange, status, body);
  }

  private static void send(HttpExchange exchange, int status, String body) throws IOException {
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(status, bytes.length);
    try (var out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }

  private static String error(String type, String code, String param) {
    return "{\"error\": {\"type\": %s, \"code\": %s, \"param\": %s}}".formatted(json(type), json(code), json(param));
  }

  private static String json(String value) {
    return value == null ? "null" : "\"" + value + "\"";
  }

  private static Map<String, String> parse(String form) {
    var fields = new HashMap<String, String>();
    for (var field : form.split("&")) {
      var parts = field.split("=", 2);
      if (parts.length == 2) {
        fields.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
            URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
      }
    }
    return fields;
  }

  static class Intent {

    final String id;

    final long amount;

    final String currency;

    volatile String status = "requires_payment_method";

    volatile String lastError;

    volatile String bankUrl;

    volatile String returnUrl;

    volatile boolean declineAfterwards;

    volatile int attempts;

    volatile int refunds;

    /** The consumer has told his bank that he did not want this. */
    volatile boolean disputed;

    Intent(String id, long amount, String currency) {
      this.id = id;
      this.amount = amount;
      this.currency = currency;
    }

    String toJson() {
      var error = lastError == null ? "null" : "{\"code\": " + json(lastError) + "}";
      var action = status.equals("requires_action")
          ? "{\"type\": \"redirect_to_url\", \"redirect_to_url\": {\"url\": " + json(bankUrl) + "}}"
          : "null";
      return """
          {"id": %s, "object": "payment_intent", "status": %s, "last_payment_error": %s, "next_action": %s}"""
          .formatted(json(id), json(status), error, action);
    }

  }

}
