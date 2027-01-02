package pt.isep.labdsof.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.map;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

/** US-59 over HTTP, with signed tokens and the real database. */
@ExtendWith(OutputCaptureExtension.class)
class EntranceStatusIT extends IntegrationTest {

  private static final String LONG = "{\"state\":\"LongQueue\"}";
  private static final String CLOSED = "{\"state\":\"Closed\"}";

  private ApiClient api() {
    return new ApiClient(port);
  }

  private static String token(UUID user) {
    return "Bearer " + JWKS.valid(user.toString());
  }

  private static String points(Object eventId, int version) {
    return "/api/v1/events/" + eventId + "/map-versions/" + version + "/points-of-interest";
  }

  private HttpResponse<String> set(Object eventId, int version, Object poiId, UUID user, String body) {
    return api().send("PUT", points(eventId, version) + "/" + poiId + "/entrance-status",
        user == null ? null : token(user), body);
  }

  private UUID event() {
    return insertEvent("Published", null, "code-" + UUID.randomUUID());
  }

  private UUID place(UUID eventId, UUID admin, String type, String name) {
    var response = api().send("POST", points(eventId, 1), token(admin), "{\"type\":\"" + type + "\",\"name\":\""
        + name + "\",\"position\":{\"x\":0.25,\"y\":0.5}}");
    assertThat(response.statusCode()).isEqualTo(201);
    return UUID.fromString((String) ApiClient.json(response).get("poiId"));
  }

  /** The points a member sees on the current map, by name. */
  @SuppressWarnings("unchecked") // ApiClient.json reads the answer as untyped maps
  private Map<String, Object> seen(UUID eventId, UUID user, String name) {
    var response = api().send("GET", "/api/v1/events/" + eventId + "/map-versions/current", token(user));
    assertThat(response.statusCode()).isEqualTo(200);
    return ((List<Map<String, Object>>) ApiClient.json(response).get("pointsOfInterest")).stream()
        .filter(point -> name.equals(point.get("name"))).findFirst().orElseThrow();
  }

  private UUID member(UUID eventId, Role role, Set<UUID> teams) {
    var user = UUID.randomUUID();
    member(eventId, user, role, Status.Active, 1, teams);
    return user;
  }

  /** A live team of the event with one permission, and a member of it. */
  private UUID teamMember(UUID eventId, String permission) {
    var teamId = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO team (team_id, event_id, name, handled_categories, version, created_at, created_by,
                          updated_at, updated_by)
        VALUES (:team, :event, :name, '{}', 1, now(), :by, now(), :by)
        """).param("team", teamId).param("event", eventId).param("name", "Equipa " + teamId)
        .param("by", UUID.randomUUID()).update();
    jdbc.sql("""
        INSERT INTO team_permission (event_id, team_id, permission, report_types)
        VALUES (:event, :team, :permission, '{}')
        """).param("event", eventId).param("team", teamId).param("permission", permission).update();
    return member(eventId, Role.RegularUser, Set.of(teamId));
  }

  /** A published event with one uploaded map version and its EventAdmin. */
  private UUID mapped(UUID eventId) {
    var admin = member(eventId, Role.EventAdmin, Set.of());
    assertThat(upload(eventId, admin).statusCode()).isEqualTo(201);
    return admin;
  }

  private HttpResponse<String> upload(UUID eventId, UUID user) {
    return api().upload("/api/v1/events/" + eventId + "/map-versions", JWKS.valid(user.toString()),
        ApiClient.Part.file(png()));
  }

  private static byte[] png() {
    var bytes = new ByteArrayOutputStream();
    try {
      ImageIO.write(new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), "png", bytes);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return bytes.toByteArray();
  }

  @Test
  @DisplayName("US-59 AC-1 Gate 2 set to long queue is saved with the time, for that entrance only")
  void setAndRead(CapturedOutput output) {
    var event = event();
    var admin = mapped(event);
    var gate = place(event, admin, "Entrance", "Porta 2");
    place(event, admin, "Entrance", "Porta 3");
    var ines = teamMember(event, "Entrances.Update");
    var rita = member(event, Role.RegularUser, Set.of());

    var response = set(event, 1, gate, ines, LONG);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    var status = seen(event, rita, "Porta 2").get("entranceStatus");
    assertThat(ApiClient.json(response)).containsEntry("poiId", gate.toString()).containsKey("entranceStatus");
    // The member who set it is in the row and in the log, never in the answer (D5)
    assertThat(status).asInstanceOf(map(String.class, Object.class))
        .containsOnlyKeys("state", "updatedAt").containsEntry("state", "LongQueue")
        .hasEntrySatisfying("updatedAt", at -> assertThat(Duration.between(Instant.parse((String) at), Instant.now()))
            .isLessThan(Duration.ofMinutes(1)));
    assertThat(seen(event, rita, "Porta 3")).doesNotContainKey("entranceStatus");
    assertThat(jdbc.sql("SELECT entrance_state_by FROM point_of_interest WHERE poi_id = :id").param("id", gate)
        .query(UUID.class).single()).isEqualTo(ines);
    assertThat(output.getOut().lines().filter(line -> line.contains("Set the status of an entrance (US-59)")))
        .singleElement().asString().contains(ines.toString(), gate.toString(), "LongQueue").doesNotContain("Porta 2");
  }

  @Test
  @DisplayName("US-59 D2 the last status stands, and neither it nor a rename gets in the way of the other")
  void theLastOneStands() {
    var event = event();
    var admin = mapped(event);
    var gate = place(event, admin, "Entrance", "Porta 2");

    assertThat(set(event, 1, gate, admin, LONG).statusCode()).isEqualTo(200);
    assertThat(set(event, 1, gate, admin, CLOSED).statusCode()).isEqualTo(200);
    var renamed = api().send("PATCH", points(event, 1) + "/" + gate, token(admin), "{\"name\":\"Porta Norte\"}");

    assertThat(renamed.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(renamed).get("entranceStatus")).asString().contains("Closed");
    assertThat(seen(event, admin, "Porta Norte").get("entranceStatus")).asString().contains("Closed");
    // Placed and renamed: the two statuses are not a version of the point, and publish nothing (D3)
    assertThat(jdbc.sql("SELECT version FROM point_of_interest WHERE poi_id = :id").param("id", gate)
        .query(Long.class).single()).isEqualTo(2);
    assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE type = 'PointOfInterestChanged' "
        + "AND body->'payload'->>'poiId' = :id").param("id", gate.toString()).query(Long.class).single()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-59 D4 a new map version keeps the status and its time, and the old version takes no more")
  void aNewMapKeepsTheStatus() {
    var event = event();
    var admin = mapped(event);
    var gate = place(event, admin, "Entrance", "Porta 2");
    place(event, admin, "Stage", "Palco");
    assertThat(set(event, 1, gate, admin, LONG).statusCode()).isEqualTo(200);
    var before = seen(event, admin, "Porta 2").get("entranceStatus");

    assertThat(upload(event, admin).statusCode()).isEqualTo(201);

    assertThat(seen(event, admin, "Porta 2").get("entranceStatus")).isEqualTo(before);
    assertThat(seen(event, admin, "Palco")).doesNotContainKey("entranceStatus");
    ApiClient.assertProblem(set(event, 1, gate, admin, CLOSED), 404);
  }

  @Test
  @DisplayName("US-59 AC-1 only Entrances.Update of this event sets a status, and only on an entrance that is there")
  void whoAndWhere() {
    var event = event();
    var admin = mapped(event);
    var gate = place(event, admin, "Entrance", "Porta 2");
    var stage = place(event, admin, "Stage", "Palco");
    var other = event();
    var otherAdmin = mapped(other);
    var removed = place(event, admin, "Entrance", "Porta 9");
    assertThat(api().send("DELETE", points(event, 1) + "/" + removed, token(admin)).statusCode()).isEqualTo(204);

    assertThat(set(event, 1, gate, null, LONG).statusCode()).isEqualTo(401);
    ApiClient.assertProblem(set(event, 1, gate, member(event, Role.RegularUser, Set.of()), LONG), 403);
    ApiClient.assertProblem(set(event, 1, gate, teamMember(event, "Map.Edit"), LONG), 403);
    ApiClient.assertProblem(set(event, 1, gate, otherAdmin, LONG), 404);
    ApiClient.assertProblem(set(other, 1, gate, otherAdmin, LONG), 404);
    for (var id : List.of(stage, removed, UUID.randomUUID())) {
      ApiClient.assertProblem(set(event, 1, id, admin, LONG), 404);
    }
    assertThat(seen(event, admin, "Porta 2")).doesNotContainKey("entranceStatus");
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "{\"state\":null}", "{\"state\":\"Huge\"}", "{\"state\":\"\"}", "not json",
      "{\"state\":\"Closed\",\"updatedAt\":\"2027-05-02T10:00:00Z\"}"})
  @DisplayName("US-59 AC-1 a body with no state, an unknown one or a time of its own is a 400")
  void badBodies(String body) {
    var event = event();
    var admin = mapped(event);
    var gate = place(event, admin, "Entrance", "Porta 2");

    ApiClient.assertProblem(set(event, 1, gate, admin, body), 400);
    assertThat(seen(event, admin, "Porta 2")).doesNotContainKey("entranceStatus");
  }

  @Test
  @DisplayName("US-59 D6 a suspended event takes no status")
  void suspended() {
    var event = event();
    var admin = mapped(event);
    var gate = place(event, admin, "Entrance", "Porta 2");
    jdbc.sql("UPDATE event SET status = 'Suspended', previous_status = 'Published' WHERE event_id = :id")
        .param("id", event).update();

    ApiClient.assertProblem(set(event, 1, gate, admin, LONG), 409);
  }

  @ParameterizedTest
  @ValueSource(strings = {"entrance_state = 'Closed'", "entrance_state = 'Huge', entrance_state_at = now(), entrance_state_by = event_id",
      "type = 'Stage', entrance_state = 'Closed', entrance_state_at = now(), entrance_state_by = event_id"})
  @DisplayName("US-59 AC-1 V10 refuses a status without its time and author, an unknown one, or one that is not of an entrance")
  void theDatabaseRefuses(String change) {
    var event = event();
    var gate = place(event, mapped(event), "Entrance", "Porta 2");

    assertThatThrownBy(() ->
        jdbc.sql("UPDATE point_of_interest SET " + change + " WHERE poi_id = :id").param("id", gate).update())
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("point_of_interest_entrance_state");
  }
}
