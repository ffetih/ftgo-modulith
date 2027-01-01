package io.github.ffetih.ftgo.notification;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
class StatementMailController {

  private final StatementMailRepository repository;

  StatementMailController(StatementMailRepository repository) {
    this.repository = repository;
  }

  @Operation(summary = "The newest 50 mails with a statement, and if they have arrived")
  @GetMapping("/notifications/statement-mails")
  @PreAuthorize("hasRole('admin')")
  List<StatementMail> list() {
    return repository.newest();
  }

}
