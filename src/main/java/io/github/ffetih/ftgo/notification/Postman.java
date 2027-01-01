package io.github.ffetih.ftgo.notification;

import io.github.ffetih.ftgo.notification.StatementMail.State;
import io.github.ffetih.ftgo.report.Statements;
import io.github.ffetih.ftgo.restaurant.ContactCode;
import io.github.ffetih.ftgo.restaurant.ContactConfirmationNeeded;
import io.github.ffetih.ftgo.restaurant.Restaurants;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.AddressException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;

/**
 * Talks to the mail server. As with the payment provider there is no transaction here, or a slow server would keep a
 * connection of the database busy. If it does not work, the event comes again.
 */
@Component
class Postman {

  private static final Logger LOG = LoggerFactory.getLogger(Postman.class);

  private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US);

  private final StatementMailRepository repository;

  private final Statements statements;

  private final Restaurants restaurants;

  private final JavaMailSender sender;

  private final String from;

  Postman(StatementMailRepository repository, Statements statements, Restaurants restaurants,
      JavaMailSender sender, @Value("${ftgo.mail.from}") String from) {
    this.repository = repository;
    this.statements = statements;
    this.restaurants = restaurants;
    this.sender = sender;
    this.from = from;
  }

  @Async
  @TransactionalEventListener
  void on(SendRequested event) throws MessagingException {
    var mail = repository.get(event.mailId());
    if (mail.state() != State.WAITING) {
      return;
    }
    try {
      send(mail);
      repository.sent(mail.id(), Instant.now());
    } catch (AddressException e) {
      refused(mail, e);
    } catch (MailSendException e) {
      if (!isWrongAddress(e)) {
        throw e;
      }
      refused(mail, e);
    }
  }

  /** When the code is used or too old, there is nothing to send any more. */
  @Async
  @TransactionalEventListener
  void on(ContactConfirmationNeeded event) throws MessagingException {
    var contact = restaurants.contactCode(event.restaurantId(), event.codeId()).orElse(null);
    if (contact == null) {
      return;
    }
    try {
      send(contact, event);
    } catch (AddressException e) {
      LOG.warn("Nobody takes the code for restaurant {}", event.restaurantId(), e);
    } catch (MailSendException e) {
      if (!isWrongAddress(e)) {
        throw e;
      }
      LOG.warn("Nobody takes the code for restaurant {}", event.restaurantId(), e);
    }
  }

  private void send(ContactCode contact, ContactConfirmationNeeded event) throws MessagingException {
    var message = sender.createMimeMessage();
    var helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
    helper.setFrom(from);
    helper.setTo(contact.email());
    helper.setSubject("Your code for FTGO");
    // without the name of the restaurant: anybody can choose one, and then we would send his text to other people
    helper.setText("""
        Hello,

        a restaurant at FTGO wants to get its monthly statements at this address. The code is

        %s

        Write it under "Menu" on our page in the next hour. If it is not yours, you do not have to do anything.

        FTGO
        """.formatted(contact.code()));
    message.setHeader("Message-ID", "<" + event.codeId() + "@ftgo>");
    sender.send(message);
  }

  private void send(StatementMail mail) throws MessagingException {
    var month = MONTH.format(mail.month());
    var message = sender.createMimeMessage();
    var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
    helper.setFrom(from);
    helper.setTo(mail.recipient());
    helper.setSubject("Your statement for " + month);
    helper.setText("""
        Hello,

        here is the statement of %s for %s.

        You find it at any time under "Menu" on our page. There you can also change this address.

        FTGO
        """.formatted(mail.restaurantName(), month));
    helper.addAttachment("statement-%d-%s.pdf".formatted(mail.restaurantId(), mail.month()),
        new ByteArrayResource(statements.pdf(mail.restaurantId(), mail.month(), ZoneId.of(mail.zone()))),
        "application/pdf");
    // When we do not hear that it has arrived, we send it again. With the same id, a mailbox can see that.
    message.setHeader("Message-ID", "<" + mail.id() + "@ftgo>");
    sender.send(message);
  }

  /** The server says "never" for this address, and not only "not now". */
  private static boolean isWrongAddress(MailSendException e) {
    return Arrays.stream(e.getMessageExceptions()).anyMatch(it -> it instanceof SendFailedException failed
        && failed.getInvalidAddresses() != null && failed.getInvalidAddresses().length > 0);
  }

  private void refused(StatementMail mail, Exception e) {
    LOG.warn("Nobody takes the statement mail {} of restaurant {}", mail.id(), mail.restaurantId(), e);
    repository.refused(mail.id(), "The mail server does not know this address");
  }

}
