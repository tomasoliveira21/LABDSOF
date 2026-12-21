package pt.isep.labdsof.authusers.adapters.in.scheduling;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.authusers.application.DeleteAccountService;

/**
 * Finishes the deletions Keycloak's absence, a crash or a failed last step left pending (US-05 D27). There is no last
 * attempt: giving up would keep an account the user asked to delete.
 */
@Component
@ConditionalOnProperty(name = "farol.account-deletion.retry-enabled", havingValue = "true")
public class AccountDeletionRetry {

  private final DeleteAccountService deletion;
  private final int batchSize;

  AccountDeletionRetry(DeleteAccountService deletion, @Value("${farol.account-deletion.batch-size}") int batchSize) {
    this.deletion = deletion;
    this.batchSize = batchSize;
  }

  /** One run; returns how many deletions ended. */
  @Scheduled(fixedDelayString = "${farol.account-deletion.poll-interval}")
  public int retryDue() {
    return deletion.retryDue(batchSize);
  }
}
