package pt.isep.labdsof.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

/**
 * #251 (US-23 AC-2, part 1): the three reference points of a map version over HTTP with signed tokens and the real
 * database (spec US-23 AC-2 §5): what the PUT answers, what it leaves in {@code map_reference_point}, what every
 * member reads with the map, and what it logs.
 */
@ExtendWith(OutputCaptureExtension.class)
class ReferencePointsIT extends IntegrationTest {

  static final String THREE = """
      {"referencePoints":[
        {"position":{"x":0.1,"y":0.1},"latitude":41.1780,"longitude":-8.6080},
        {"position":{"x":0.9,"y":0.1},"latitude":41.1780,"longitude":-8.6056},
        {"position":{"x":0.1,"y":0.9},"latitude":41.1762,"longitude":-8.6080}]}""";

  private ApiClient api() {
    return new ApiClient(port);
  }

  private static String token(UUID user) {
    return "Bearer " + JWKS.valid(user.toString());
  }

  private static String path(Object eventId, Object version) {
    return "/api/v1/events/" + eventId + "/map-versions/" + version + "/reference-points";
  }

  private HttpResponse<String> set(Object eventId, Object version, UUID user, String body) {
    return api().send("PUT", path(eventId, version), user == null ? null : token(user), body);
  }

  private Map<String, Object> current(UUID eventId, UUID user) {
    var response = api().send("GET", "/api/v1/events/" + eventId + "/map-versions/current", token(user));
    assertThat(response.statusCode()).isEqualTo(200);
    return ApiClient.json(response);
  }

  @SuppressWarnings("unchecked") // ApiClient.json reads the answer as untyped maps; this field is a list of them
  private static List<Map<String, Object>> points(Map<String, Object> mapVersion) {
    return (List<Map<String, Object>>) mapVersion.get("referencePoints");
  }

  private long stored(UUID eventId) {
    return jdbc.sql("SELECT count(*) FROM map_reference_point WHERE event_id = :event").param("event", eventId)
        .query(Long.class).single();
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
  @DisplayName("US-23 AC-2 a member with Map.Edit sets the three reference points and every member reads them")
  void setAndRead(CapturedOutput output) {
    var event = insertEvent("Published", null, "code-" + UUID.randomUUID());
    mapped(event);
    var editor = teamMember(event, "Map.Edit");
    var rita = member(event, Role.RegularUser, Set.of());
    assertThat(points(current(event, rita))).isEmpty();

    var response = set(event, 1, editor, THREE);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(ApiClient.json(response).get("version")).isEqualTo(1);
    assertThat(points(ApiClient.json(response))).hasSize(3);
    var read = points(current(event, rita));
    assertThat(read).extracting(point -> point.get("latitude"), point -> point.get("longitude"))
        .containsExactly(org.assertj.core.groups.Tuple.tuple(41.178, -8.608),
            org.assertj.core.groups.Tuple.tuple(41.178, -8.6056),
            org.assertj.core.groups.Tuple.tuple(41.1762, -8.608));
    assertThat(read.get(1).get("position")).isEqualTo(Map.of("x", 0.9, "y", 0.1));
    // Set again, in another order: the new three replace the old
    var again = set(event, 1, editor, THREE.replace("-8.6056", "-8.6057"));
    assertThat(again.statusCode()).isEqualTo(200);
    assertThat(points(current(event, rita)).get(1).get("longitude")).isEqualTo(-8.6057);
    assertThat(stored(event)).isEqualTo(3);
    // One line per write, with the version and no coordinate (D7)
    assertThat(output.getOut()).contains("Set the reference points of a map version (#251)")
        .doesNotContain("41.178").doesNotContain("8.605");
  }

  @Test
  @DisplayName("US-23 AC-2 a new map version starts without reference points")
  void newVersion() {
    var event = insertEvent("Published", null, "code-" + UUID.randomUUID());
    var admin = mapped(event);
    assertThat(set(event, 1, admin, THREE).statusCode()).isEqualTo(200);

    assertThat(upload(event, admin).statusCode()).isEqualTo(201);

    var map = current(event, admin);
    assertThat(map.get("version")).isEqualTo(2);
    assertThat(points(map)).isEmpty();
    assertThat(jdbc.sql("SELECT count(*) FROM map_reference_point WHERE event_id = :event AND map_version = 1")
        .param("event", event).query(Long.class).single()).isEqualTo(3);
  }

  @Test
  @DisplayName("US-23 AC-2 a wrong set of points is refused and nothing changes")
  void refused() {
    var event = insertEvent("Published", null, "code-" + UUID.randomUUID());
    var admin = mapped(event);
    var onALine = THREE.replace("\"x\":0.1,\"y\":0.9", "\"x\":0.5,\"y\":0.1");
    var two = THREE.substring(0, THREE.lastIndexOf(",\n")) + "]}";
    var four = THREE.replace("]}", ",{\"position\":{\"x\":0.5,\"y\":0.5},\"latitude\":41.17,\"longitude\":-8.6}]}");
    for (var body : List.of(onALine, two, four, "{\"referencePoints\":[]}", "{}", "not json",
        "{\"referencePoints\":[null,null,null]}",
        THREE.replace("41.1762", "91"), THREE.replace("\"x\":0.9", "\"x\":1.5"),
        THREE.replace("-8.6080}", "-8.6080,\"altitude\":12}"))) {
      ApiClient.assertProblem(set(event, 1, admin, body), 400);
    }
    // The three that cannot place a phone have a detail of their own, not a point of interest's
    var mirrored = THREE.replace("41.1762,\"longitude\":-8.6080", "41.1780,\"longitude\":-8.6056")
        .replaceFirst("41.1780,\"longitude\":-8.6056", "41.1762,\"longitude\":-8.6080");
    var close = THREE.replace("0.9", "0.12");
    for (var body : List.of(onALine, mirrored, close)) {
      var answer = set(event, 1, admin, body);
      ApiClient.assertProblem(answer, 400);
      assertThat(ApiClient.json(answer).get("detail")).asString().startsWith("Invalid reference points: ");
    }
    assertThat(stored(event)).isZero();
  }

  @Test
  @DisplayName("US-23 AC-2 only Map.Edit sets the points, on the current version of an open event")
  void onlyMapEdit() {
    var event = insertEvent("Published", null, "code-" + UUID.randomUUID());
    var admin = mapped(event);
    assertThat(upload(event, admin).statusCode()).isEqualTo(201);
    var other = insertEvent("Published", null, "code-" + UUID.randomUUID());
    var otherAdmin = mapped(other);

    // An older version, one that never existed, and another event's map are the same 404
    ApiClient.assertProblem(set(event, 1, admin, THREE), 404);
    ApiClient.assertProblem(set(event, 9, admin, THREE), 404);
    ApiClient.assertProblem(set(event, 2, otherAdmin, THREE), 404);
    ApiClient.assertProblem(set(event, 2, member(event, Role.RegularUser, Set.of()), THREE), 403);
    ApiClient.assertProblem(set(event, 2, teamMember(event, "Transport.Edit"), THREE), 403);
    assertThat(set(event, 2, null, THREE).statusCode()).isEqualTo(401);
    jdbc.sql("UPDATE event SET status = 'Closed' WHERE event_id = :id").param("id", event).update();
    ApiClient.assertProblem(set(event, 2, admin, THREE), 409);
    assertThat(stored(event)).isZero();
    assertThat(stored(other)).isZero();
  }
}
