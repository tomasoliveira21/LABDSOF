package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import pt.isep.labdsof.reports.domain.Category;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;

/**
 * #251 (US-23 AC-2, part 1): a help request's location says where it came from and, for the phone's position, its
 * accuracy; the control room and the field team see both, the requester's view has no location at all (spec US-23
 * AC-2 §5). Every test uses its own event and accounts.
 */
class PhoneLocationIT extends IntegrationTest {

  final UUID event = UUID.randomUUID();
  final UUID nursing = UUID.randomUUID();
  final String rita = "participant-" + UUID.randomUUID();
  final String operator = "operator-" + UUID.randomUUID();
  final String nurse = "nurse-" + UUID.randomUUID();

  void event() {
    var controlRoom = UUID.randomUUID();
    copies.upsertIfNewer(new EventState(event, EventState.Status.Published, 1));
    copies.upsertIfNewer(RouteRequestIT.team(controlRoom, event, "Control room", Category.Other, false, 1,
        Permission.HELP_REQUESTS_TRIAGE));
    copies.upsertIfNewer(RouteRequestIT.team(nursing, event, "Nursing", Category.Health, false, 1,
        Permission.HELP_REQUESTS_RESPOND));
    member(event, rita, Role.RegularUser);
    member(event, operator, Role.RegularUser, controlRoom);
    member(event, nurse, Role.RegularUser, nursing);
  }

  String requests() {
    return "/api/v1/events/" + event + "/help-requests";
  }

  static String body(UUID clientRequestId, String location) {
    return """
        {"clientRequestId":"%s","location":%s,"description":"Friend fainted"}
        """.formatted(clientRequestId, location);
  }

  long stored() {
    return jdbc.sql("SELECT count(*) FROM help_request WHERE event_id = :event").param("event", event)
        .query(Long.class).single();
  }

  @Test
  @DisplayName("US-23 AC-2 the control room and the field team see the source and the accuracy")
  void seen() throws Exception {
    event();
    var phone = post(requests(), JWKS.valid(rita), body(UUID.randomUUID(),
        "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"source\":\"Gps\",\"accuracyMetres\":12}"));
    assertThat(phone.statusCode()).as(phone.body()).isEqualTo(201);
    // The requester's own view never carries the location (US-23 AC-3)
    assertThat(phone.body()).doesNotContain("location").doesNotContain("accuracyMetres");
    String phoneId = JsonPath.read(phone.body(), "$.id");
    var map = post(requests(), JWKS.valid(rita), submitBody(UUID.randomUUID(), "Lost my friend"));
    assertThat(map.statusCode()).isEqualTo(201);
    String mapId = JsonPath.read(map.body(), "$.id");

    var detail = get(requests() + "/" + phoneId, JWKS.valid(operator));
    assertThat(JsonPath.<Map<String, Object>>read(detail.body(), "$.location"))
        .containsEntry("source", "Gps").containsEntry("accuracyMetres", 12).containsEntry("x", 0.42);
    // Without a source it is a map point, as every request before #251
    var marked = get(requests() + "/" + mapId, JWKS.valid(operator));
    assertThat(JsonPath.<Map<String, Object>>read(marked.body(), "$.location"))
        .containsEntry("source", "Map").containsEntry("accuracyMetres", null);
    var queue = get(requests(), JWKS.valid(operator));
    assertThat(JsonPath.<List<Object>>read(queue.body(), "$.items[?(@.id == '" + phoneId
        + "')].location.accuracyMetres")).containsExactly(12);
    assertThat(jdbc.sql("SELECT location_source || ' ' || location_accuracy_metres FROM help_request WHERE id = :id")
        .param("id", UUID.fromString(phoneId)).query(String.class).single()).isEqualTo("Gps 12");

    // The field team that goes there sees them too
    var routed = post(requests() + "/" + phoneId + "/route", JWKS.valid(operator),
        "{\"teamId\":\"" + nursing + "\"}");
    assertThat(routed.statusCode()).isEqualTo(200);
    var tasks = get("/api/v1/events/" + event + "/field-tasks", JWKS.valid(nurse));
    assertThat(JsonPath.<Map<String, Object>>read(tasks.body(), "$.items[0].target.location"))
        .containsEntry("source", "Gps").containsEntry("accuracyMetres", 12);
  }

  @Test
  @DisplayName("US-23 AC-2 a wrong accuracy or source is refused with 400")
  void refused() throws Exception {
    event();
    for (var location : List.of(
        "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"source\":\"Gps\"}",
        "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"source\":\"Gps\",\"accuracyMetres\":51}",
        "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"source\":\"Gps\",\"accuracyMetres\":0}",
        "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"source\":\"Map\",\"accuracyMetres\":12}",
        "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"accuracyMetres\":12}",
        "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"source\":\"Wifi\"}",
        "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"source\":\"Gps\",\"accuracyMetres\":12.5}",
        "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"latitude\":41.178,\"longitude\":-8.608}")) {
      var answer = post(requests(), JWKS.valid(rita), body(UUID.randomUUID(), location));
      assertThat(answer.statusCode()).as(location).isEqualTo(400);
    }
    assertThat(stored()).isZero();
    // A community report's location is a map point only
    var report = post("/api/v1/events/" + event + "/reports", JWKS.valid(rita), """
        {"type":"CrowdedArea","location":{"mapVersion":3,"x":0.42,"y":0.77,"source":"Gps","accuracyMetres":12},
         "clientRequestId":"%s"}""".formatted(UUID.randomUUID()));
    assertThat(report.statusCode()).isEqualTo(400);
  }

  @Test
  @DisplayName("US-23 AC-2 the database refuses a phone location without its accuracy")
  void constraint() throws Exception {
    event();
    assertThat(post(requests(), JWKS.valid(rita), submitBody(UUID.randomUUID(), "Friend fainted")).statusCode())
        .isEqualTo(201);
    // No source is for a deleted account's request only (D13)
    for (var bad : List.of("'Gps', NULL", "'Gps', 0", "'Gps', 51", "'Map', 12", "'Wifi', NULL", "NULL, NULL",
        "NULL, 12")) {
      var update = jdbc.sql("UPDATE help_request SET (location_source, location_accuracy_metres) = ROW(" + bad
          + ") WHERE event_id = :event").param("event", event);
      assertThatThrownBy(update::update).as(bad).isInstanceOf(DataIntegrityViolationException.class);
    }
  }

  @Test
  @DisplayName("US-23 AC-2 a retry with another source is a conflict")
  void retry() throws Exception {
    event();
    var id = UUID.randomUUID();
    var gps = "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"source\":\"Gps\",\"accuracyMetres\":12}";
    assertThat(post(requests(), JWKS.valid(rita), body(id, gps)).statusCode()).isEqualTo(201);
    assertThat(post(requests(), JWKS.valid(rita), body(id, gps)).statusCode()).isEqualTo(200);
    assertThat(post(requests(), JWKS.valid(rita), body(id, gps.replace("12", "13"))).statusCode())
        .isEqualTo(409);
    assertThat(post(requests(), JWKS.valid(rita), submitBody(id, "Friend fainted")).statusCode()).isEqualTo(409);
    assertThat(stored()).isEqualTo(1);
  }

  @Test
  @DisplayName("US-23 AC-2 a deleted account's request keeps neither the source nor the accuracy")
  void anonymised() throws Exception {
    event();
    // Auth & Users' user IDs are UUIDs, which the UserDeleted message is checked against
    var gone = UUID.randomUUID().toString();
    member(event, gone, Role.RegularUser);
    var phone = post(requests(), JWKS.valid(gone), body(UUID.randomUUID(),
        "{\"mapVersion\":3,\"x\":0.42,\"y\":0.77,\"source\":\"Gps\",\"accuracyMetres\":12}"));
    assertThat(phone.statusCode()).as(phone.body()).isEqualTo(201);
    var id = UUID.fromString(JsonPath.read(phone.body(), "$.id"));

    // Where the phone was is part of the location, which goes with the account (spec US-05 D12; this spec D13)
    deleteAccount(gone, Instant.parse("2026-12-22T10:00:00Z"));

    assertThat(jdbc.sql("""
        SELECT requester_deleted_at IS NOT NULL AS anonymised, location_source, location_accuracy_metres
        FROM help_request WHERE id = :id
        """).param("id", id).query().singleRow())
        .containsEntry("anonymised", true).containsEntry("location_source", null)
        .containsEntry("location_accuracy_metres", null);
    var detail = get(requests() + "/" + id, JWKS.valid(operator));
    assertThat(JsonPath.<Object>read(detail.body(), "$.location")).isNull();
  }
}
