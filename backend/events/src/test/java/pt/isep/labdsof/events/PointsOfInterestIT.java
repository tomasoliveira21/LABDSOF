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
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

/**
 * The three point-of-interest operations over HTTP with signed tokens and the real database (US-20): what each one
 * answers, what it leaves in {@code point_of_interest}, what it publishes and what it writes to the log.
 *
 * <p>The use case's own rules are pinned by {@code PointServiceTest} and the guarded statements by
 * {@code JdbcVenueMapsIT}; what only this test can show is the web layer's half — the status codes and Problem
 * Details of {@code ProblemDetailsAdvice}, the generated models' validation, and that a refusal of one shape is
 * indistinguishable from a refusal of another.
 */
@ExtendWith(OutputCaptureExtension.class)
class PointsOfInterestIT extends IntegrationTest {

  private static final String FIRST_AID = "{\"type\":\"FirstAid\",\"name\":\"Posto medico\","
      + "\"position\":{\"x\":0.25,\"y\":0.5}}";

  private ApiClient api() {
    return new ApiClient(port);
  }

  private static String path(Object eventId, Object version) {
    return "/api/v1/events/" + eventId + "/map-versions/" + version + "/points-of-interest";
  }

  private static String path(Object eventId, Object version, Object poiId) {
    return path(eventId, version) + "/" + poiId;
  }

  private UUID published() {
    return insertEvent("Published", null, "code-" + UUID.randomUUID());
  }

  private UUID admin(UUID eventId) {
    var user = UUID.randomUUID();
    member(eventId, user, Role.EventAdmin, Status.Active, 1);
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
    var user = UUID.randomUUID();
    member(eventId, user, Role.RegularUser, Status.Active, 1, Set.of(teamId));
    return user;
  }

  /** A map version of the event, written straight to the table: this story never uploads one, it edits its points. */
  private void mapVersion(UUID eventId, int version) {
    jdbc.sql("""
        INSERT INTO venue_map_version (event_id, version, image_file, source_content_type, source_size_bytes,
                                       uploaded_at, uploaded_by)
        VALUES (:event, :version, :file, 'image/png', 2048, now(), :by)
        """).param("event", eventId).param("version", version)
        .param("file", eventId + "/" + version + ".png").param("by", UUID.randomUUID()).update();
  }

  /** An event, a map version and an EventAdmin of it: the starting point of nearly every case below. */
  private UUID mapped(UUID eventId) {
    mapVersion(eventId, 1);
    return admin(eventId);
  }

  private HttpResponse<String> place(Object eventId, Object version, UUID user, String body) {
    return api().send("POST", path(eventId, version), token(user), body);
  }

  private HttpResponse<String> change(Object eventId, Object version, Object poiId, UUID user, String body) {
    return api().send("PATCH", path(eventId, version, poiId), token(user), body);
  }

  private HttpResponse<String> remove(Object eventId, Object version, Object poiId, UUID user) {
    return api().send("DELETE", path(eventId, version, poiId), token(user));
  }

  private static String token(UUID user) {
    return "Bearer " + JWKS.valid(user.toString());
  }

  /** The poiId of a point placed through the API, so the PATCH and the DELETE have something live to aim at. */
  private UUID placed(UUID eventId, UUID user) {
    var response = place(eventId, 1, user, FIRST_AID);
    assertThat(response.statusCode()).isEqualTo(201);
    return UUID.fromString((String) ApiClient.json(response).get("poiId"));
  }

  private record Row(String name, double x, double y, long version, boolean deleted) {}

  private Row row(UUID poiId) {
    return jdbc.sql("""
        SELECT name, x, y, version, deleted_at IS NOT NULL AS deleted
        FROM point_of_interest WHERE poi_id = :id
        """).param("id", poiId)
        .query((rs, number) -> new Row(rs.getString("name"), rs.getDouble("x"), rs.getDouble("y"),
            rs.getLong("version"), rs.getBoolean("deleted")))
        .single();
  }

  /** The PointOfInterestChanged payloads the outbox holds for one point, oldest first. */
  @SuppressWarnings("unchecked")
  private List<Map<String, Object>> publishedFor(UUID poiId) {
    return jdbc.sql("SELECT body::text FROM outbox WHERE type = 'PointOfInterestChanged' "
        + "AND body->'payload'->>'poiId' = :poi ORDER BY id").param("poi", poiId.toString())
        .query(String.class).list().stream()
        .map(body -> (Map<String, Object>) ApiClient.readJson(body).get("payload")).toList();
  }

  private int publishedCount(UUID eventId) {
    return jdbc.sql("SELECT count(*) FROM outbox WHERE type = 'PointOfInterestChanged' "
        + "AND body->>'eventId' = :event").param("event", eventId.toString()).query(Integer.class).single();
  }

  private List<String> liveNames(UUID eventId, int version) {
    return jdbc.sql("""
        SELECT name FROM point_of_interest
        WHERE event_id = :event AND map_version = :version AND deleted_at IS NULL ORDER BY name
        """).param("event", eventId).param("version", version).query(String.class).list();
  }

  @Test
  @DisplayName("US-20 AC-1 a member with Map.Edit places a first aid point and it is stored at that position")
  void mapEditPlacesAFirstAidPoint() {
    var event = published();
    mapVersion(event, 1);
    var pedro = teamMember(event, "Map.Edit");

    var response = place(event, 1, pedro, FIRST_AID);

    assertThat(response.statusCode()).isEqualTo(201);
    var body = ApiClient.json(response);
    assertThat(body.keySet()).containsExactlyInAnyOrder("poiId", "type", "name", "position");
    assertThat(body).containsEntry("type", "FirstAid").containsEntry("name", "Posto medico")
        .containsEntry("position", Map.of("x", 0.25, "y", 0.5));
    var poiId = UUID.fromString((String) body.get("poiId"));
    assertThat(row(poiId)).isEqualTo(new Row("Posto medico", 0.25, 0.5, 1, false));
    assertThat(jdbc.sql("SELECT updated_by FROM point_of_interest WHERE poi_id = :id").param("id", poiId)
        .query(UUID.class).single()).isEqualTo(pedro);
    assertThat(publishedFor(poiId)).singleElement().satisfies(payload -> {
      assertThat(payload).containsEntry("poiId", poiId.toString()).containsEntry("mapVersion", 1)
          .containsEntry("type", "FirstAid").containsEntry("name", "Posto medico")
          .containsEntry("position", Map.of("x", 0.25, "y", 0.5))
          .containsEntry("deleted", false).containsEntry("version", 1);
    });
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"Entrance", "Stage", "Wc", "FirstAid", "Information", "TransportStop", "Other"})
  @DisplayName("US-20 AC-1 an EventAdmin places a point of every type of the contract")
  void everyTypeOfTheContractCanBePlaced(String type) {
    var event = published();
    var sofia = mapped(event);

    var response = place(event, 1, sofia, FIRST_AID.replace("FirstAid", type));

    assertThat(response.statusCode()).isEqualTo(201);
    assertThat(ApiClient.json(response)).containsEntry("type", type);
    assertThat(jdbc.sql("SELECT type FROM point_of_interest WHERE event_id = :id").param("id", event)
        .query(String.class).single()).isEqualTo(type);
  }

  @Test
  @DisplayName("US-20 AC-2 a point is moved, renamed and both, each one version later and each published")
  void aPointIsMovedAndRenamed() {
    var event = published();
    var sofia = mapped(event);
    var poiId = placed(event, sofia);

    var moved = change(event, 1, poiId, sofia, "{\"position\":{\"x\":0.75,\"y\":0.1}}");
    var renamed = change(event, 1, poiId, sofia, "{\"name\":\"Posto norte\"}");
    var both = change(event, 1, poiId, sofia, "{\"name\":\"Posto sul\",\"position\":{\"x\":0,\"y\":1}}");

    assertThat(List.of(moved.statusCode(), renamed.statusCode(), both.statusCode())).containsOnly(200);
    assertThat(ApiClient.json(moved)).containsEntry("position", Map.of("x", 0.75, "y", 0.1))
        .containsEntry("name", "Posto medico");
    assertThat(ApiClient.json(renamed)).containsEntry("name", "Posto norte")
        .containsEntry("position", Map.of("x", 0.75, "y", 0.1));
    assertThat(ApiClient.json(both)).containsEntry("name", "Posto sul")
        .containsEntry("position", Map.of("x", 0.0, "y", 1.0));
    // The type never changes, whatever the change was (D8)
    assertThat(ApiClient.json(both)).containsEntry("type", "FirstAid");
    assertThat(row(poiId)).isEqualTo(new Row("Posto sul", 0, 1, 4, false));
    assertThat(publishedFor(poiId)).hasSize(4)
        .extracting(payload -> payload.get("version")).containsExactly(1, 2, 3, 4);
  }

  @Test
  @DisplayName("US-20 AC-2 a point is removed as a soft delete and PointOfInterestChanged carries deleted")
  void aRemovedPointIsASoftDelete() {
    var event = published();
    var sofia = mapped(event);
    var poiId = placed(event, sofia);

    var response = remove(event, 1, poiId, sofia);

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
    // The row stays: a row that simply vanished publishes nothing Transports can apply (D4)
    assertThat(row(poiId)).isEqualTo(new Row("Posto medico", 0.25, 0.5, 2, true));
    assertThat(liveNames(event, 1)).isEmpty();
    assertThat(publishedFor(poiId)).hasSize(2).last().satisfies(payload ->
        assertThat(payload).containsEntry("deleted", true).containsEntry("version", 2)
            .containsEntry("name", "Posto medico"));
  }

  @Test
  @DisplayName("US-20 AC-2 a second removal of the same point is the 404 of a point that is not live")
  void aSecondRemovalIsNotFound() {
    var event = published();
    var sofia = mapped(event);
    var poiId = placed(event, sofia);
    assertThat(remove(event, 1, poiId, sofia).statusCode()).isEqualTo(204);

    ApiClient.assertProblem(remove(event, 1, poiId, sofia), 404);
    ApiClient.assertProblem(change(event, 1, poiId, sofia, "{\"name\":\"Depois\"}"), 404);
    assertThat(row(poiId).version()).isEqualTo(2);
    assertThat(publishedFor(poiId)).hasSize(2);
  }

  @Test
  @DisplayName("US-20 AC-1 a member without Map.Edit may not place, move or remove a point")
  void aMemberWithoutMapEditMayNotWrite() {
    var event = published();
    var sofia = mapped(event);
    var poiId = placed(event, sofia);
    var triage = teamMember(event, "HelpRequests.Triage");
    var rita = UUID.randomUUID();
    member(event, rita, Role.RegularUser, Status.Active, 1);

    for (var user : List.of(triage, rita)) {
      ApiClient.assertProblem(place(event, 1, user, FIRST_AID), 403);
      ApiClient.assertProblem(change(event, 1, poiId, user, "{\"name\":\"Nao\"}"), 403);
      ApiClient.assertProblem(remove(event, 1, poiId, user), 403);
    }
    assertThat(liveNames(event, 1)).containsExactly("Posto medico");
    assertThat(publishedCount(event)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-20 AC-1 a RegularUser cannot see a draft, so every operation on its map is not found")
  void aRegularUserCannotSeeADraft() {
    var event = insertEvent("Draft", null, null);
    mapVersion(event, 1);
    var sofia = admin(event);
    var poiId = placed(event, sofia);
    // A RegularUser who holds Map.Edit through a team: the permission is there, the event is not visible
    var pedro = teamMember(event, "Map.Edit");

    // A draft is not visible to a participant, so the refusal is the 404 of an unknown event, never a 403 (D6)
    ApiClient.assertProblem(place(event, 1, pedro, FIRST_AID), 404);
    ApiClient.assertProblem(change(event, 1, poiId, pedro, "{\"name\":\"Nao\"}"), 404);
    ApiClient.assertProblem(remove(event, 1, poiId, pedro), 404);
    assertThat(liveNames(event, 1)).containsExactly("Posto medico");
  }

  @Test
  @DisplayName("US-20 AC-1 an unknown event, a non-member, another event's admin, a FarolAdmin and a removed "
      + "member are all the same 404")
  void everyRefusalIsTheSame404() {
    var event = published();
    var sofia = mapped(event);
    var poiId = placed(event, sofia);
    var otherAdmin = mapped(published());
    var removed = UUID.randomUUID();
    member(event, removed, Role.EventAdmin, Status.Removed, 1);
    var farolAdmin = UUID.randomUUID();
    jdbc.sql("INSERT INTO global_role_copy (user_id, role, granted, version) VALUES (:u, 'FarolAdmin', true, 1)")
        .param("u", farolAdmin).update();

    ApiClient.assertProblem(place(UUID.randomUUID(), 1, sofia, FIRST_AID), 404);
    for (var user : List.of(UUID.randomUUID(), otherAdmin, removed, farolAdmin)) {
      ApiClient.assertProblem(place(event, 1, user, FIRST_AID), 404);
      ApiClient.assertProblem(change(event, 1, poiId, user, "{\"name\":\"Nao\"}"), 404);
      ApiClient.assertProblem(remove(event, 1, poiId, user), 404);
    }
    assertThat(liveNames(event, 1)).containsExactly("Posto medico");
    assertThat(publishedCount(event)).isEqualTo(1);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"Suspended, Published", "Closed,"})
  @DisplayName("US-20 AC-1 a suspended or closed event takes no point change")
  void aSuspendedOrClosedEventTakesNoChange(String status, String previous) {
    var open = published();
    var sofia = mapped(open);
    var poiId = placed(open, sofia);
    jdbc.sql("UPDATE event SET status = :status, previous_status = :previous WHERE event_id = :id")
        .param("status", status).param("previous", previous).param("id", open).update();

    var placing = place(open, 1, sofia, FIRST_AID);
    var changing = change(open, 1, poiId, sofia, "{\"name\":\"Nao\"}");
    var removing = remove(open, 1, poiId, sofia);

    for (var response : List.of(placing, changing, removing)) {
      ApiClient.assertProblem(response, 409);
      assertThat(ApiClient.json(response).get("detail")).isEqualTo("This event is not open to changes.");
    }
    assertThat(liveNames(open, 1)).containsExactly("Posto medico");
    assertThat(publishedCount(open)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-20 AC-1 Transport.Edit places, changes and removes a TransportStop and no other type (D3)")
  void transportEditIsEnoughForAStopOnly() {
    var event = published();
    mapVersion(event, 1);
    var carla = teamMember(event, "Transport.Edit");

    var stop = place(event, 1, carla, FIRST_AID.replace("FirstAid", "TransportStop"));

    assertThat(stop.statusCode()).isEqualTo(201);
    var poiId = UUID.fromString((String) ApiClient.json(stop).get("poiId"));
    ApiClient.assertProblem(place(event, 1, carla, FIRST_AID), 403);
    ApiClient.assertProblem(place(event, 1, carla, FIRST_AID.replace("FirstAid", "Stage")), 403);
    var firstAid = placed(event, admin(event));
    ApiClient.assertProblem(change(event, 1, firstAid, carla, "{\"name\":\"Nao\"}"), 403);
    ApiClient.assertProblem(remove(event, 1, firstAid, carla), 403);
    assertThat(row(firstAid)).isEqualTo(new Row("Posto medico", 0.25, 0.5, 1, false));

    assertThat(change(event, 1, poiId, carla, "{\"name\":\"Paragem norte\"}").statusCode()).isEqualTo(200);
    assertThat(remove(event, 1, poiId, carla).statusCode()).isEqualTo(204);
    assertThat(row(poiId)).isEqualTo(new Row("Paragem norte", 0.25, 0.5, 3, true));
    assertThat(publishedCount(event)).isEqualTo(4);
  }

  @Test
  @DisplayName("US-20 AC-1 only the current map version takes writes: an older or unknown one is the same 404")
  void onlyTheCurrentVersionTakesWrites() {
    var event = published();
    var sofia = mapped(event);
    var onVersionOne = placed(event, sofia);
    mapVersion(event, 2);

    // Version 1 exists, and still holds its own point, but is no longer the current one (D1)
    ApiClient.assertProblem(place(event, 1, sofia, FIRST_AID), 404);
    ApiClient.assertProblem(change(event, 1, onVersionOne, sofia, "{\"name\":\"Nao\"}"), 404);
    ApiClient.assertProblem(remove(event, 1, onVersionOne, sofia), 404);
    ApiClient.assertProblem(place(event, 3, sofia, FIRST_AID), 404);
    ApiClient.assertProblem(place(event, 99, sofia, FIRST_AID), 404);
    assertThat(row(onVersionOne).version()).isEqualTo(1);
    assertThat(place(event, 2, sofia, FIRST_AID).statusCode()).isEqualTo(201);
  }

  @Test
  @DisplayName("US-20 AC-1 an event with no map version at all answers 404 on all three operations")
  void anEventWithNoMapTakesNoPoint() {
    var event = published();
    var sofia = admin(event);

    ApiClient.assertProblem(place(event, 1, sofia, FIRST_AID), 404);
    ApiClient.assertProblem(change(event, 1, UUID.randomUUID(), sofia, "{\"name\":\"Nao\"}"), 404);
    ApiClient.assertProblem(remove(event, 1, UUID.randomUUID(), sofia), 404);
    assertThat(publishedCount(event)).isZero();
  }

  @Test
  @DisplayName("US-20 AC-2 a poiId of another event, of another version, or unknown is the same 404")
  void aPoiIdThatIsNotLiveHereIsNotFound() {
    var event = published();
    var sofia = mapped(event);
    var mine = placed(event, sofia);
    var otherEvent = published();
    var otherAdmin = mapped(otherEvent);
    var theirs = placed(otherEvent, otherAdmin);

    for (var poiId : List.of(theirs, UUID.randomUUID())) {
      ApiClient.assertProblem(change(event, 1, poiId, sofia, "{\"name\":\"Nao\"}"), 404);
      ApiClient.assertProblem(remove(event, 1, poiId, sofia), 404);
    }
    assertThat(row(theirs)).isEqualTo(new Row("Posto medico", 0.25, 0.5, 1, false));
    assertThat(row(mine).version()).isEqualTo(1);
  }

  @ParameterizedTest(name = "[{index}] a name of {0} characters")
  @ValueSource(ints = {1, 100})
  @DisplayName("US-20 AC-1 a name of exactly 1 and of exactly 100 characters is accepted")
  void theNameBoundsAreAccepted(int length) {
    var event = published();
    var sofia = mapped(event);
    var name = "n".repeat(length);

    var response = place(event, 1, sofia, FIRST_AID.replace("Posto medico", name));

    assertThat(response.statusCode()).isEqualTo(201);
    assertThat(ApiClient.json(response)).containsEntry("name", name);
  }

  @Test
  @DisplayName("US-20 AC-1 a name that is only whitespace is refused by the domain with 400")
  void aNameOfOnlyWhitespaceIsRefused() {
    var event = published();
    var sofia = mapped(event);

    // Long enough for the contract's minLength, empty once trimmed: the one name the domain has to refuse itself
    var response = place(event, 1, sofia, FIRST_AID.replace("Posto medico", "   "));

    ApiClient.assertProblem(response, 400);
    assertThat(ApiClient.json(response).get("detail")).isEqualTo("Invalid point of interest.");
    assertThat(liveNames(event, 1)).isEmpty();
    assertThat(publishedCount(event)).isZero();
  }

  @ParameterizedTest(name = "[{index}] x = {0}, y = {1}")
  @CsvSource({"0, 0", "1, 1", "0, 1", "1, 0", "0.5, 0.5"})
  @DisplayName("US-20 AC-1 the coordinate bounds of 0 and 1 are both inside the map")
  void theCoordinateBoundsAreAccepted(double x, double y) {
    var event = published();
    var sofia = mapped(event);

    var response = place(event, 1, sofia,
        FIRST_AID.replace("\"x\":0.25,\"y\":0.5", "\"x\":" + x + ",\"y\":" + y));

    assertThat(response.statusCode()).isEqualTo(201);
    assertThat(ApiClient.json(response)).containsEntry("position", Map.of("x", x, "y", y));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"{\"type\":\"FirstAid\",\"position\":{\"x\":0.25,\"y\":0.5}}",
      "{\"name\":\"Posto\",\"position\":{\"x\":0.25,\"y\":0.5}}",
      "{\"type\":\"Bogus\",\"name\":\"Posto\",\"position\":{\"x\":0.25,\"y\":0.5}}",
      "{\"type\":\"FIRST_AID\",\"name\":\"Posto\",\"position\":{\"x\":0.25,\"y\":0.5}}",
      "{\"type\":\"FirstAid\",\"name\":\"Posto\"}",
      "{\"type\":\"FirstAid\",\"name\":\"Posto\",\"position\":{\"x\":0.25}}",
      "{\"type\":\"FirstAid\",\"name\":\"Posto\",\"position\":{\"x\":1.5,\"y\":0.5}}",
      "{\"type\":\"FirstAid\",\"name\":\"Posto\",\"position\":{\"x\":0.25,\"y\":-0.1}}",
      "{\"type\":\"FirstAid\",\"name\":\"\",\"position\":{\"x\":0.25,\"y\":0.5}}",
      "{\"type\":\"FirstAid\",\"name\":\"Posto\",\"position\":{\"x\":0.25,\"y\":0.5},\"poiId\":\"x\"}"})
  @DisplayName("US-20 AC-1 a body the contract does not allow is 400 and places nothing")
  void aBodyOutsideTheContractIsRefused(String body) {
    var event = published();
    var sofia = mapped(event);

    ApiClient.assertProblem(place(event, 1, sofia, body), 400);
    assertThat(liveNames(event, 1)).isEmpty();
    assertThat(publishedCount(event)).isZero();
  }

  @Test
  @DisplayName("US-20 AC-2 a PATCH with neither name nor position is 400, costs no version and publishes nothing")
  void aChangeThatAsksForNothingIsRefused() {
    var event = published();
    var sofia = mapped(event);
    var poiId = placed(event, sofia);

    var response = change(event, 1, poiId, sofia, "{}");

    ApiClient.assertProblem(response, 400);
    assertThat(ApiClient.json(response).get("detail")).isEqualTo("Invalid point of interest.");
    assertThat(row(poiId).version()).isEqualTo(1);
    assertThat(publishedFor(poiId)).hasSize(1);
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"{\"name\":\"Posto\",\"type\":\"Wc\"}", "{\"type\":\"Wc\"}",
      "{\"name\":\"Posto\",\"version\":2}", "{\"position\":{\"x\":0.5,\"y\":0.5},\"deleted\":true}",
      "{\"name\":\"\"}", "{\"position\":{\"y\":0.5}}", "{\"position\":{\"x\":2,\"y\":0.5}}"})
  @DisplayName("US-20 AC-2 a change the contract does not allow is 400 and changes nothing")
  void aChangeOutsideTheContractIsRefused(String body) {
    var event = published();
    var sofia = mapped(event);
    var poiId = placed(event, sofia);

    ApiClient.assertProblem(change(event, 1, poiId, sofia, body), 400);
    assertThat(row(poiId)).isEqualTo(new Row("Posto medico", 0.25, 0.5, 1, false));
    assertThat(publishedFor(poiId)).hasSize(1);
  }

  @Test
  @DisplayName("US-20 AC-2 a change that sets the name it already has is a write: one version later, one event")
  void settingTheSameNameIsStillAWrite() {
    var event = published();
    var sofia = mapped(event);
    var poiId = placed(event, sofia);

    var response = change(event, 1, poiId, sofia, "{\"name\":\"Posto medico\"}");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(row(poiId)).isEqualTo(new Row("Posto medico", 0.25, 0.5, 2, false));
    assertThat(publishedFor(poiId)).hasSize(2);
  }

  /**
   * Two members changing one point at once never lose a write. What they each get is **not** fixed: the version a
   * write carries is the one the use case read inside its own transaction (D2), so two requests that happen to
   * overlap give one {@code 200} and one {@code 409}, and two that happen to serialise give two {@code 200}s —
   * which is correct, because the second one really did read the first one's result. Asserting the `409` here
   * would be asserting the scheduler; this asserts the invariant instead, and the `409` itself is pinned
   * deterministically by {@code JdbcVenueMapsIT} (the statement) and {@code ProblemDetailsAdviceTest} (the
   * answer). A lost update would break this test in either timing.
   */
  @Test
  @DisplayName("US-20 D2 two changes of one point at once never lose a write: one version and one event per "
      + "change that succeeded")
  void twoChangesAtOnceNeverLoseAWrite() throws Exception {
    var event = published();
    var sofia = mapped(event);
    var pedro = teamMember(event, "Map.Edit");
    var poiId = placed(event, sofia);

    List<HttpResponse<String>> answers;
    try (var executor = Executors.newFixedThreadPool(2)) {
      answers = executor.invokeAll(List.<Callable<HttpResponse<String>>>of(
          () -> change(event, 1, poiId, sofia, "{\"name\":\"Sofia muda\"}"),
          () -> change(event, 1, poiId, pedro, "{\"name\":\"Pedro muda\"}"))).stream()
          .map(future -> {
            try {
              return future.get(30, TimeUnit.SECONDS);
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          }).toList();
    }

    assertThat(answers).extracting(HttpResponse::statusCode).allSatisfy(status ->
        assertThat(status).isIn(200, 409));
    var stored = answers.stream().filter(answer -> answer.statusCode() == 200).count();
    assertThat(stored).isPositive();
    for (var refused : answers.stream().filter(answer -> answer.statusCode() == 409).toList()) {
      ApiClient.assertProblem(refused, 409);
      assertThat(ApiClient.json(refused).get("detail"))
          .isEqualTo("This point changed meanwhile; read it again.");
    }
    // One version and one PointOfInterestChanged per change that succeeded, on top of the placement's
    assertThat(row(poiId).version()).isEqualTo(1 + stored);
    assertThat(publishedFor(poiId)).hasSize((int) (1 + stored));
    assertThat(row(poiId).name()).isIn("Sofia muda", "Pedro muda");
  }

  @Test
  @DisplayName("US-20 AC-1 an upload after a point is placed copies the live points, and the old version keeps "
      + "its own")
  void anUploadAfterAPointCopiesTheLivePoints() {
    var event = published();
    var sofia = admin(event);
    assertThat(upload(event, sofia).statusCode()).isEqualTo(201);
    var kept = placed(event, sofia);
    var removed = placed(event, sofia);
    assertThat(remove(event, 1, removed, sofia).statusCode()).isEqualTo(204);
    assertThat(change(event, 1, kept, sofia, "{\"name\":\"Posto norte\"}").statusCode()).isEqualTo(200);

    var second = upload(event, sofia);

    assertThat(second.statusCode()).isEqualTo(201);
    assertThat(ApiClient.json(second)).containsEntry("version", 2);
    // The new version starts with a copy of what was live, and only that (US-19 D8)
    assertThat(liveNames(event, 2)).containsExactly("Posto norte");
    assertThat(liveNames(event, 1)).containsExactly("Posto norte");
    // And the copy is a point of its own: version 2 now takes the writes, version 1 none
    var copy = jdbc.sql("SELECT poi_id FROM point_of_interest WHERE event_id = :id AND map_version = 2")
        .param("id", event).query(UUID.class).single();
    assertThat(copy).isNotEqualTo(kept);
    ApiClient.assertProblem(change(event, 1, kept, sofia, "{\"name\":\"Nao\"}"), 404);
    assertThat(change(event, 2, copy, sofia, "{\"name\":\"Posto sul\"}").statusCode()).isEqualTo(200);
    assertThat(liveNames(event, 1)).containsExactly("Posto norte");
  }

  @Test
  @DisplayName("US-20 AC-1 each write is recorded with its correlation id, and the point's name never is")
  void eachWriteIsRecordedWithoutTheName(CapturedOutput output) {
    var event = published();
    var sofia = mapped(event);
    var secret = "Bar do Ze " + UUID.randomUUID();
    var correlationId = UUID.randomUUID().toString();

    var response = api().send("POST", path(event, 1), token(sofia),
        FIRST_AID.replace("Posto medico", secret), "X-Correlation-Id", correlationId);

    assertThat(response.statusCode()).isEqualTo(201);
    var poiId = UUID.fromString((String) ApiClient.json(response).get("poiId"));
    assertThat(logLines(output)).anySatisfy(line -> {
      assertThat(line.get("message")).isEqualTo("Changed a point of interest (US-20)");
      assertThat(line).containsEntry("userId", sofia.toString()).containsEntry("eventId", event.toString())
          .containsEntry("mapVersion", 1).containsEntry("poiId", poiId.toString())
          .containsEntry("type", "FirstAid").containsEntry("action", "placed")
          .containsEntry("correlationId", correlationId);
      assertThat(line).doesNotContainKey("name");
    });
    // An EventAdmin writes the name freely and it may well name a person or a business (M-10)
    assertThat(output.getAll()).doesNotContain(secret);
  }

  @Test
  @DisplayName("US-20 AC-2 the move and the removal are recorded with the action they were")
  void theMoveAndTheRemovalAreRecorded(CapturedOutput output) {
    var event = published();
    var sofia = mapped(event);
    var poiId = placed(event, sofia);

    assertThat(change(event, 1, poiId, sofia, "{\"name\":\"Posto norte\"}").statusCode()).isEqualTo(200);
    assertThat(remove(event, 1, poiId, sofia).statusCode()).isEqualTo(204);

    var mine = logLines(output).stream()
        .filter(line -> poiId.toString().equals(line.get("poiId"))).toList();
    assertThat(mine).extracting(line -> line.get("action")).containsExactly("placed", "changed", "removed");
    assertThat(mine).allSatisfy(line -> assertThat(line.get("level")).isEqualTo("INFO"));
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

}
