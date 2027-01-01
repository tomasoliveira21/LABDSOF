package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.InputFormat;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.Yaml;
import pt.isep.labdsof.reports.application.HelpRequestService;
import pt.isep.labdsof.reports.application.ReportService;
import pt.isep.labdsof.reports.domain.Actor;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.ReportType;

/** AC-6: the hand-written contracts match what Reports serves and sends (SDD rule R3, spec D14, D15). */
class ContractIT extends IntegrationTest {

  static final Path EVENTS = Path.of("contracts/events");

  @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;
  @Autowired HelpRequestService service;
  @Autowired ReportService reportService;

  @SuppressWarnings("unchecked")
  static Map<String, Map<String, Object>> paths() throws Exception {
    Map<String, Object> contract = new Yaml().load(Files.readString(Path.of("contracts/openapi.yaml")));
    return (Map<String, Map<String, Object>>) contract.get("paths");
  }

  /** "METHOD path" of the operations in the contract with the given x-farol-status. */
  @SuppressWarnings("unchecked")
  static Set<String> operations(String status) throws Exception {
    var operations = new HashSet<String>();
    paths().forEach((path, item) -> item.forEach((method, operation) -> {
      if (operation instanceof Map<?, ?> op && status.equals(((Map<String, Object>) op).get("x-farol-status"))) {
        operations.add(method.toUpperCase() + " " + path);
      }
    }));
    return operations;
  }

  @Test
  @DisplayName("194 AC-6 every endpoint Reports serves is in openapi.yaml as implemented, and the reverse")
  void servedMatchesContract() throws Exception {
    var served = new HashSet<String>();
    mappings.getHandlerMethods().forEach((info, handler) -> {
      if (((HandlerMethod) handler).getBeanType().getPackageName().startsWith("pt.isep.labdsof.reports")) {
        for (var method : info.getMethodsCondition().getMethods()) {
          for (var pattern : info.getPathPatternsCondition().getPatternValues()) {
            served.add(method.name() + " " + pattern);
          }
        }
      }
    });
    assertThat(served).containsExactlyInAnyOrderElementsOf(operations("implemented"));
  }

  @Test
  @DisplayName("US-27 AC-1 the live list declares no status filter")
  void noStatusFilter() throws Exception {
    Map<?, ?> contract = new Yaml().load(Files.readString(Path.of("contracts/openapi.yaml")));
    var shared = (Map<?, ?>) ((Map<?, ?>) contract.get("components")).get("parameters");
    var list = (Map<?, ?>) paths().get("/api/v1/events/{eventId}/help-requests").get("get");
    // A shared parameter ($ref) counts by the name of the component it points to
    var names = ((List<?>) list.get("parameters")).stream().map(p -> (Map<?, ?>) p)
        .map(p -> p.containsKey("$ref")
            ? (Map<?, ?>) shared.get(p.get("$ref").toString().replace("#/components/parameters/", "")) : p)
        .map(p -> p.get("name").toString().toLowerCase(Locale.ROOT)).toList();
    assertThat(names).contains("updatedsince", "mine").doesNotContain("status");
  }

  @Test
  @DisplayName("194 AC-6 openapi.yaml has the Sprint B endpoints of API outline §4 and no demo route")
  void sprintBEndpoints() throws Exception {
    var all = new HashSet<>(operations("implemented"));
    all.addAll(operations("planned"));
    assertThat(all).containsExactlyInAnyOrder(
        "GET /api/v1/status",
        "POST /api/v1/events/{eventId}/help-requests",
        "GET /api/v1/events/{eventId}/help-requests",
        "GET /api/v1/events/{eventId}/help-requests/{requestId}",
        "PATCH /api/v1/events/{eventId}/help-requests/{requestId}",
        "POST /api/v1/events/{eventId}/help-requests/{requestId}/acknowledge",
        "POST /api/v1/events/{eventId}/help-requests/{requestId}/route",
        "POST /api/v1/events/{eventId}/help-requests/{requestId}/accept-suggestion",
        "POST /api/v1/events/{eventId}/help-requests/{requestId}/close",
        "GET /api/v1/events/{eventId}/help-requests/{requestId}/history",
        "GET /api/v1/events/{eventId}/triage-status",
        "GET /api/v1/events/{eventId}/field-tasks",
        "POST /api/v1/events/{eventId}/field-tasks/{taskId}/accept",
        "POST /api/v1/events/{eventId}/field-tasks/{taskId}/answer",
        "POST /api/v1/events/{eventId}/field-tasks/{taskId}/resolve",
        "POST /api/v1/events/{eventId}/reports",
        "GET /api/v1/events/{eventId}/reports",
        "POST /api/v1/events/{eventId}/reports/{reportId}/confirm",
        "POST /api/v1/events/{eventId}/reports/{reportId}/reject",
        "POST /api/v1/events/{eventId}/reports/{reportId}/unconfirm",
        "POST /api/v1/events/{eventId}/reports/{reportId}/dispatch");
    assertThat(paths().keySet()).noneMatch(path -> path.contains("/demo/"));
  }

  @SuppressWarnings("unchecked")
  static Map<String, Object> child(Map<String, Object> parent, String key) {
    return (Map<String, Object>) parent.get(key);
  }

  @Test
  @DisplayName("US-05 D13 the contract declares the nullable text and point, and the history's actorKind")
  @SuppressWarnings("unchecked")
  void anonymisedViews() throws Exception {
    Map<String, Object> contract = new Yaml().load(Files.readString(Path.of("contracts/openapi.yaml")));
    var schemas = (Map<String, Map<String, Object>>) ((Map<String, Object>) contract.get("components")).get("schemas");
    for (var name : List.of("HelpRequestForControlRoom", "Report")) {
      var properties = (Map<String, Map<String, Object>>) schemas.get(name).get("properties");
      assertThat(properties.get("location")).as(name + ".location").containsEntry("nullable", true);
    }
    var control = (Map<String, Map<String, Object>>) schemas.get("HelpRequestForControlRoom").get("properties");
    assertThat(control.get("description")).containsEntry("nullable", true);

    var task = child(schemas.get("HelpRequestTarget"), "properties");
    assertThat(child(task, "location")).containsEntry("nullable", true);
    assertThat(child(task, "description")).containsEntry("nullable", true);

    var response = (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>) paths()
        .get("/api/v1/events/{eventId}/help-requests/{requestId}/history").get("get")).get("responses")).get("200");
    var history = child(child(child(child(response, "content"), "application/json"), "schema"), "properties");
    var entry = child(child(history, "items"), "items");
    assertThat((List<String>) entry.get("required")).contains("actorKind");
    var kind = ((Map<String, Map<String, Object>>) entry.get("properties")).get("actorKind");
    assertThat((List<String>) kind.get("enum")).containsExactly("Member", "DeletedMember", "System");
  }

  static JsonSchema schema(String file) {
    var config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();
    return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
        .getSchema(SchemaLocation.of(EVENTS.resolve(file).toAbsolutePath().toUri().toString()), config);
  }

  @Test
  @DisplayName("194 AC-6 the HelpRequestSubmitted the outbox sends matches its JSON Schema")
  void helpRequestSubmitted() {
    var event = UUID.randomUUID();
    member(event, "ana", Membership.Role.RegularUser);
    var request = service.submit(event, "ana", UUID.randomUUID(), "Friend fainted",
        new Location(3, 0.4, 0.7)).request();
    var body = jdbc.sql("SELECT body::text FROM outbox WHERE body->'payload'->>'requestId' = :id")
        .param("id", request.id().toString()).query(String.class).single();

    var schema = schema("help-request.submitted.schema.json");
    assertThat(schema.validate(body, InputFormat.JSON)).isEmpty();
    // The schema keeps help-request text out of the broker (M-5)
    var leaking = body.replace("\"payload\": {", "\"payload\": {\"description\": \"Friend fainted\", ");
    assertThat(leaking).isNotEqualTo(body);
    assertThat(schema.validate(leaking, InputFormat.JSON)).isNotEmpty();
  }

  @Test
  @DisplayName("US-50 AC-1 the ReportConfirmed the outbox sends matches its JSON Schema")
  void reportConfirmed() {
    var event = UUID.randomUUID();
    copies.upsertIfNewer(new EventState(event, EventState.Status.Published, 1));
    member(event, "ana", Membership.Role.EventAdmin);
    // Another member's report: one's own confirmation is not published (spec US-50 D11)
    member(event, "rui", Membership.Role.RegularUser);
    var report = reportService.submit(event, "rui", UUID.randomUUID(), ReportType.Hazard, new Location(3, 0.4, 0.7))
        .report();
    reportService.confirm(event, new Actor("ana", "Ana"), report.id());
    var body = jdbc.sql("SELECT body::text FROM outbox WHERE body->'payload'->>'reportId' = :id")
        .param("id", report.id().toString()).query(String.class).single();

    var schema = schema("report.confirmed.schema.json");
    assertThat(schema.validate(body, InputFormat.JSON)).isEmpty();
    // The map point stays in Reports (M-8), and Badges needs every field of §7.4
    for (var invalid : List.of(body.replace("\"payload\": {", "\"payload\": {\"location\": {\"x\": 0.4}, "),
        body.replace("\"reporterUserId\"", "\"reporter\""), body.replace("\"confirmed\": true", "\"confirmed\": false"),
        body.replace("\"version\": 2", "\"version\": 0"), body.replace("\"Hazard\"", "\"Litter\""))) {
      assertThat(invalid).isNotEqualTo(body);
      assertThat(schema.validate(invalid, InputFormat.JSON)).as(invalid).isNotEmpty();
    }
  }

  @Test
  @DisplayName("US-51 AC-1 the ReportUnconfirmed the outbox sends matches its JSON Schema")
  void reportUnconfirmed() {
    var event = UUID.randomUUID();
    copies.upsertIfNewer(new EventState(event, EventState.Status.Published, 1));
    member(event, "ana", Membership.Role.EventAdmin);
    var report = reportService.submit(event, "ana", UUID.randomUUID(), ReportType.Hazard, new Location(3, 0.4, 0.7))
        .report();
    reportService.confirm(event, new Actor("ana", "Ana"), report.id());
    reportService.unconfirm(event, new Actor("ana", "Ana"), report.id());
    var body = jdbc.sql("SELECT body::text FROM outbox WHERE body->'payload'->>'reportId' = :id "
        + "AND type = 'ReportUnconfirmed'").param("id", report.id().toString()).query(String.class).single();

    var schema = schema("report.unconfirmed.schema.json");
    assertThat(schema.validate(body, InputFormat.JSON)).isEmpty();
    // As ReportConfirmed: no map point (M-8), every field of §7.4, and it never says confirmed
    for (var invalid : List.of(body.replace("\"payload\": {", "\"payload\": {\"location\": {\"x\": 0.4}, "),
        body.replace("\"reporterUserId\"", "\"reporter\""), body.replace("\"confirmed\": false", "\"confirmed\": true"),
        body.replace("\"revokedAt\"", "\"confirmedAt\""), body.replace("\"version\": 3", "\"version\": 0"),
        body.replace("\"Hazard\"", "\"Litter\""))) {
      assertThat(invalid).isNotEqualTo(body);
      assertThat(schema.validate(invalid, InputFormat.JSON)).as(invalid).isNotEmpty();
    }
  }

  @Test
  @DisplayName("194 AC-6 the consumed MembershipChanged and TeamChanged match their JSON Schemas")
  void consumedEvents() {
    var envelope = """
        {"messageId":"%s","type":"%s","schemaVersion":1,"occurredAt":"2027-05-08T23:14:05Z",
         "producer":"%s","eventId":"%s","actorUserId":"","payload":%s}""";
    var membership = envelope.formatted(UUID.randomUUID(), "MembershipChanged", "auth-users", UUID.randomUUID(),
        "{\"userId\":\"u\",\"role\":\"RegularUser\",\"status\":\"Active\",\"teamIds\":[\"%s\"],\"version\":1}"
            .formatted(UUID.randomUUID()));
    var team = envelope.formatted(UUID.randomUUID(), "TeamChanged", "events", UUID.randomUUID(),
        "{\"teamId\":\"%s\",\"name\":\"Nursing\",\"permissions\":[{\"permission\":\"HelpRequests.Respond\"}],"
            .formatted(UUID.randomUUID())
            + "\"handledCategories\":[\"Health\"],\"deleted\":false,\"version\":2}");
    assertThat(schema("consumed/membership.changed.schema.json").validate(membership, InputFormat.JSON))
        .isEmpty();
    assertThat(schema("consumed/team.changed.schema.json").validate(team, InputFormat.JSON)).isEmpty();

    for (var invalid : List.of(membership.replace("RegularUser", "Owner"),
        membership.replace("\"version\":1", "\"version\":0"))) {
      assertThat(schema("consumed/membership.changed.schema.json").validate(invalid, InputFormat.JSON))
          .isNotEmpty();
    }
    assertThat(schema("consumed/team.changed.schema.json")
        .validate(team.replace("\"Health\"", "\"Theft\""), InputFormat.JSON)).isNotEmpty();
  }

  @Test
  @DisplayName("US-47 AC-1 the consumed EventChanged matches its JSON Schema")
  void consumedEventChanged() {
    // As Events sends it (EventEvents.payload): Reports reads the status, the end date and the version only
    var event = """
        {"messageId":"%s","type":"EventChanged","schemaVersion":1,"occurredAt":"2027-05-08T23:14:05Z",
         "producer":"events","eventId":"%s","actorUserId":"%s","payload":{"name":"Queima","organiserName":"FAP",
         "dates":{"start":"2027-05-01","end":"2027-05-08"},"status":"Published","version":2}}"""
        .formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    var schema = schema("consumed/event.changed.schema.json");
    assertThat(schema.validate(event, InputFormat.JSON)).isEmpty();
    for (var invalid : List.of(event.replace("Published", "Cancelled"), event.replace("\"version\":2", "\"version\":0"),
        event.replace(",\"version\":2", ""), event.replace("{\"start\":\"2027-05-01\",\"end\":\"2027-05-08\"}", "\"2027\""))) {
      assertThat(schema.validate(invalid, InputFormat.JSON)).as(invalid).isNotEmpty();
    }
  }

  @Test
  @DisplayName("US-05 D9 the consumed UserStatusChanged and UserDeleted match their JSON Schemas")
  void consumedUserEvents() {
    var envelope = """
        {"messageId":"%s","type":"%s","schemaVersion":1,"occurredAt":"2027-05-08T23:14:05Z",
         "producer":"auth-users","eventId":null,"actorUserId":"","payload":%s}""";
    var user = UUID.randomUUID();
    var status = envelope.formatted(UUID.randomUUID(), "UserStatusChanged",
        "{\"userId\":\"%s\",\"status\":\"Disabled\",\"version\":2}".formatted(user));
    var deleted = envelope.formatted(UUID.randomUUID(), "UserDeleted",
        "{\"userId\":\"%s\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":3}".formatted(user));
    var statusSchema = schema("consumed/user-status.changed.schema.json");
    var deletedSchema = schema("consumed/user.deleted.schema.json");
    assertThat(statusSchema.validate(status, InputFormat.JSON)).isEmpty();
    assertThat(deletedSchema.validate(deleted, InputFormat.JSON)).isEmpty();

    for (var invalid : List.of(status.replace(user.toString(), "not-a-uuid"), status.replace("Disabled", "Deleted"),
        status.replace("\"version\":2", "\"version\":0"), status.replace("auth-users", "events"),
        status.replace(",\"version\":2", ""))) {
      assertThat(statusSchema.validate(invalid, InputFormat.JSON)).as(invalid).isNotEmpty();
    }
    for (var invalid : List.of(deleted.replace(user.toString(), "not-a-uuid"),
        deleted.replace("2027-05-08T23:14:05Z\",\"version", "yesterday\",\"version"),
        deleted.replace("\"version\":3", "\"version\":0"), deleted.replace("auth-users", "events"),
        deleted.replace(",\"deletedAt\":\"2027-05-08T23:14:05Z\"", ""))) {
      assertThat(deletedSchema.validate(invalid, InputFormat.JSON)).as(invalid).isNotEmpty();
    }
  }
}
