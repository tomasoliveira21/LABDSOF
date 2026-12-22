package pt.isep.labdsof.authusers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import pt.isep.labdsof.authusers.application.AccountDeletions;
import pt.isep.labdsof.authusers.application.DeleteAccountService;
import pt.isep.labdsof.authusers.application.DeleteAccountService.Outcome;

/** US-05 D27: the deletions that could not finish in the request, on a real PostgreSQL. */
class AccountDeletionRetryIT extends IntegrationTest {

  @Autowired DeleteAccountService service;
  @Autowired AccountDeletions deletions;

  private final UUID rita = UUID.randomUUID();
  private final UUID sofia = UUID.randomUUID();

  @BeforeEach
  void keycloakWorksAndNothingIsDue() {
    Infrastructure.KEYCLOAK.reset();
    jdbc.sql("UPDATE user_account SET deletion_next_attempt_at = NULL").update();
  }

  /** An account whose deletion Keycloak's absence left pending, and due now. */
  private void pending(UUID user) {
    seedAccount(user, "Rita Participante");
    Infrastructure.KEYCLOAK.usersAnswer(503);
    assertThat(service.delete(user, Instant.now())).isEqualTo(Outcome.PENDING);
    Infrastructure.KEYCLOAK.reset();
    due(user);
  }

  /** By this process's clock, which is the one the job compares with; the container's can be ahead of it. */
  private void due(UUID user) {
    jdbc.sql("UPDATE user_account SET deletion_next_attempt_at = :now WHERE user_id = :u")
        .param("now", Timestamp.from(Instant.now())).param("u", user).update();
  }

  private Map<String, Object> row(UUID user) {
    return jdbc.sql("SELECT status, deletion_attempts FROM user_account WHERE user_id = :u").param("u", user)
        .query().listOfRows().stream().findFirst().orElse(Map.of());
  }

  private long deletedEvents(UUID user) {
    return jdbc.sql("SELECT count(*) FROM outbox WHERE type = 'UserDeleted' AND body -> 'payload' ->> 'userId' = :u")
        .param("u", user.toString()).query(Long.class).single();
  }

  @Test
  @DisplayName("US-05 AC-7 the deletion backs off while Keycloak is away and finishes when it is back")
  void finishesWhenKeycloakIsBack() {
    pending(rita);
    Infrastructure.KEYCLOAK.usersAnswer(503);

    assertThat(service.retryDue(10)).isZero();
    assertThat(row(rita)).isEqualTo(Map.of("status", "DeletionPending", "deletion_attempts", 2));
    assertThat(service.retryDue(10)).as("not due yet").isZero();
    assertThat(Infrastructure.KEYCLOAK.deletedUsers()).hasSize(1);

    Infrastructure.KEYCLOAK.reset();
    due(rita);
    assertThat(service.retryDue(10)).isEqualTo(1);
    assertThat(row(rita)).isEmpty();
    assertThat(deletedEvents(rita)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-05 D26 when the last step fails after Keycloak deleted the user, the job finishes the deletion")
  void aFailedLastStepIsFinished() {
    seedAccount(rita, "Rita Participante");
    jdbc.sql("""
        CREATE FUNCTION refuse_tombstone() RETURNS trigger AS
        'BEGIN RAISE EXCEPTION ''refused by the test''; END' LANGUAGE plpgsql
        """).update();
    jdbc.sql("CREATE TRIGGER refuse BEFORE INSERT ON user_tombstone EXECUTE FUNCTION refuse_tombstone()").update();
    try {
      assertThat(service.delete(rita, Instant.now())).isEqualTo(Outcome.PENDING);
    } finally {
      jdbc.sql("DROP FUNCTION refuse_tombstone() CASCADE").update();
    }
    assertThat(row(rita)).isEqualTo(Map.of("status", "DeletionPending", "deletion_attempts", 1));
    assertThat(deletedEvents(rita)).isZero();

    Infrastructure.KEYCLOAK.usersAnswer(404);
    due(rita);
    assertThat(service.retryDue(10)).isEqualTo(1);
    assertThat(row(rita)).isEmpty();
    assertThat(deletedEvents(rita)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-05 D27 an account another instance holds is skipped, not waited for")
  void anAccountAnotherInstanceHoldsIsSkipped() {
    pending(rita);
    pending(sofia);

    new TransactionTemplate(transactions).executeWithoutResult(status -> {
      var held = deletions.claimDue(1, Instant.now()).getFirst().userId();
      int finished = onAnotherThread(() -> service.retryDue(10));

      assertThat(finished).isEqualTo(1);
      assertThat(Infrastructure.KEYCLOAK.deletedUsers())
          .containsExactly((held.equals(rita) ? sofia : rita).toString());
    });
  }

  private static int onAnotherThread(Callable<Integer> work) {
    try (var executor = Executors.newSingleThreadExecutor()) {
      return executor.submit(work).get(20, TimeUnit.SECONDS);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  @DisplayName("US-05 D27 the job leaves alone the deletion a request is working on, so Keycloak is asked once")
  void theJobLeavesARequestInProgressAlone() throws Exception {
    seedAccount(rita, "Rita Participante");
    Infrastructure.KEYCLOAK.usersAnswerAfter(Duration.ofSeconds(1));

    try (var executor = Executors.newSingleThreadExecutor()) {
      var request = executor.submit(() -> service.delete(rita, Instant.now()));
      await().until(() -> !Infrastructure.KEYCLOAK.deletedUsers().isEmpty());
      assertThat(service.retryDue(10)).isZero();
      assertThat(request.get(20, TimeUnit.SECONDS)).isEqualTo(Outcome.DELETED);
    }

    assertThat(Infrastructure.KEYCLOAK.deletedUsers()).containsExactly(rita.toString());
    assertThat(deletedEvents(rita)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-05 D27 the job and a repeated request finishing at once write one UserDeleted")
  void theJobAndARequestAtOnceWriteOneEvent() throws Exception {
    pending(rita);

    try (var executor = Executors.newFixedThreadPool(2)) {
      var results = executor.invokeAll(List.<Callable<Object>>of(
          () -> service.delete(rita, null), () -> service.retryDue(10)));
      assertThat(results.get(0).get(20, TimeUnit.SECONDS)).isEqualTo(Outcome.DELETED);
      results.get(1).get(20, TimeUnit.SECONDS);
    }

    assertThat(row(rita)).isEmpty();
    assertThat(deletedEvents(rita)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-05 D27 a restarted service finishes by itself what it left pending")
  void aRestartedServiceFinishesByItself() {
    pending(rita);

    try (var restarted = Infrastructure.startAuthUsers(Map.of("farol.account-deletion.retry-enabled", "true",
        "farol.account-deletion.poll-interval", "200ms"))) {
      await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(row(rita)).isEmpty());
    }

    assertThat(deletedEvents(rita)).isEqualTo(1);
  }
}
