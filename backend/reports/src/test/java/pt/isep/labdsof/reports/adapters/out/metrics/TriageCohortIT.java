package pt.isep.labdsof.reports.adapters.out.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.isep.labdsof.reports.IntegrationTest;

class TriageCohortIT extends IntegrationTest {

  @Autowired TriageCohortMetrics cohort;

  @Test
  @DisplayName("269 cohort includes all mature submissions and uses the immutable suggestion storage time")
  void measuresTheMatureWindow() {
    var now = Instant.parse("2001-01-01T01:00:30Z");
    var start = now.minusSeconds(3630);
    var end = now.minusSeconds(30);
    assertThat(cohort.measure(now.minusSeconds(7200))).isEqualTo(new TriageCohortMetrics.Counts(0, 0));

    insert(start.minusSeconds(1), "Suggested", start.plusSeconds(5));  // before the cohort
    insert(start, "Accepted", start.plusSeconds(30));                 // first second and exactly on time
    insert(start.plusSeconds(20), "Changed", start.plusSeconds(25));   // a later operator edit
    insert(start.plusSeconds(30), "Suggested", start.plusSeconds(61)); // late
    insert(start.plusSeconds(40), "Pending", null);                    // no suggestion
    insert(end, "Suggested", end.plusSeconds(5));                      // still immature

    assertThat(cohort.measure(now)).isEqualTo(new TriageCohortMetrics.Counts(4, 2));
  }

  private void insert(Instant submitted, String state, Instant stored) {
    var id = UUID.randomUUID();
    var event = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO help_request
          (id, event_id, requester_id, client_request_id, description, map_version, x, y, status, submitted_at,
           updated_at, version)
        VALUES (:id, :event, 'synthetic', :id, 'synthetic fixture', 1, 0.5, 0.5, 'Submitted', :submitted, :submitted, 1)
        """).param("id", id).param("event", event).param("submitted", Timestamp.from(submitted)).update();
    jdbc.sql("""
        INSERT INTO triage_suggestion
          (request_id, event_id, state, suggested_category, suggested_priority, suggested_reason, updated_at,
           suggestion_stored_at)
        VALUES (:id, :event, :state, 'Health', 'High', 'synthetic reason', :decision, :stored)
        """).param("id", id).param("event", event).param("state", state)
        .param("decision", Timestamp.from(submitted.plusSeconds(120)))
        .param("stored", stored == null ? null : Timestamp.from(stored)).update();
  }
}
