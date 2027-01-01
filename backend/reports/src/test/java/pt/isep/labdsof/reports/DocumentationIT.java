package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** AC-8: the documentation follows the change, and the spec's test names are real (SDD rule R5). */
class DocumentationIT {

  static final Path ROOT = Path.of("../..").toAbsolutePath().normalize();
  static final Path SPEC = ROOT.resolve("Docs/specs/194-reports-postgres-outbox.md");

  @Test
  @DisplayName("194 AC-8 the changelog, the documentation index and local delivery mention #194")
  void documentsUpdated() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Reports on PostgreSQL with an outbox (#194, Bruno Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/README.md"))).contains("from #194, Reports");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/local-delivery.md")))
        .contains("#194").doesNotContain("Reports still has the `demo` profile");
    assertThat(SPEC).exists();
  }

  @Test
  @DisplayName("194 AC-8 every test the spec names exists, and every AC has a test")
  void specNamesRealTests() throws Exception {
    specNamesRealTests(SPEC, "194", 20, 8);
  }

  @Test
  @DisplayName("US-26 the changelog has the story, every test its spec names exists, and every AC has a test")
  void us26SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Live list of help requests (US-26, #73, Bruno Lopes)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-26-live-help-request-list.md"), "US-26", 15, 2);
  }

  @Test
  @DisplayName("229 AC-1 the changelog and local delivery have the AI suggestion, and every test its spec names exists")
  void us34SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("AI triage suggestion (US-34 part, #229, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/local-delivery.md"))).contains("FAROL_AI_URL");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-34-ai-triage-suggestion.md"), "229", 20, 3);
  }

  @Test
  @DisplayName("US-36 AC-1 the changelog and the SC5 note have the story, and every test its spec names exists")
  void us36SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Requests without AI (US-36, #83, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Product/product-vision.md")))
        .contains("21 November 2026 (#83, US-36): SC5 has its automated test");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-36-requests-without-ai.md"), "US-36", 20, 3);
  }

  @Test
  @DisplayName("US-35 AC-1 the changelog and the domain model have the story, and every test its spec names exists")
  void us35SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Accept or change the AI suggestion (US-35, #82, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/domain-model.md")))
        .contains("21 November 2026 (#82, US-35)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-35-accept-or-change-suggestion.md"), "US-35", 20, 2);
  }

  @Test
  @DisplayName("US-23 AC-4 the changelog, ADR-013 and the record have the L-2 decision, and every test its spec names exists")
  void us23SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Ask for help on the map (US-23, #71, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/adr/0013-api-gateway.md")))
        .contains("24 November 2026 (#71, US-23): L-2 is enforced by Reports");
    assertThat(ROOT.resolve("Docs/Meetings/2026-11-24-help-request-rate-limit.md")).exists();
    // The values AskForHelpIT tests are the production ones
    assertThat(Files.readString(Path.of("src/main/resources/application.properties")))
        .contains("farol.help-requests.limit=5").contains("farol.help-requests.limit-window=10m");
    // AC-2 is Sprint C: AC-1 is checked by the loop, AC-3 and AC-4 here
    var spec = ROOT.resolve("Docs/specs/US-23-ask-for-help.md");
    specNamesRealTests(spec, "US-23", 18, 1);
    assertThat(Files.readString(spec)).contains("`US-23 AC-3 ").contains("`US-23 AC-4 ");
  }

  @Test
  @DisplayName("US-34 AC-2 the changelog has the default team, and every test its spec names exists")
  void us34DefaultTeamSpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Propose the event's team for the AI category (US-34 AC-2, #81, Bruno de Abreu Lopes)");
    // Only AC-2 here (AC-1 and AC-3 were delivered under #229's names); at least 15 AC-2 names, each a real test
    specNamesRealTests(ROOT.resolve("Docs/specs/US-34-default-team.md"), "US-34", 15, 0);
  }

  @Test
  @DisplayName("US-24 AC-1 the changelog has the story, and every test its spec names exists")
  void us24SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Follow my help request (US-24, #72, Bruno de Abreu Lopes)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-24-follow-help-request.md"), "US-24", 15, 2);
  }

  @Test
  @DisplayName("US-28 AC-2 the changelog and the API outline have the story, and every test its spec names exists")
  void us28SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Set priority and status, with history (US-28, #75, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("22 November 2026 (#75, US-28)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-28-priority-status-history.md"), "US-28", 15, 2);
  }

  @Test
  @DisplayName("US-29 AC-2 the changelog and the API outline have the story, and every test its spec names exists")
  void us29SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Route a request to a team (US-29, #76, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("25 November 2026 (#76, US-29)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-29-route-help-request.md"), "US-29", 20, 3);
  }

  @Test
  @DisplayName("US-30 AC-1 the changelog and the API outline have the story, and every test its spec names exists")
  void us30SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Close a request (US-30, #77, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("24 November 2026 (#77, US-30)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-30-close-help-request.md"), "US-30", 15, 1);
  }

  @Test
  @DisplayName("US-27 AC-1 the changelog and the API outline have the story, and every test its spec names exists")
  void us27SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Help requests on the map (US-27, #74, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("29 November 2026 (#74, US-27)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-27-help-requests-on-map.md"), "US-27", 5, 1);
  }

  @Test
  @DisplayName("US-31 AC-1 the changelog and the API outline have the story, and every test its spec names exists")
  void us31SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Field team sees routed requests (US-31, #78, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("28 November 2026 (#78, US-31)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-31-field-team-tasks.md"), "US-31", 14, 2);
  }

  @Test
  @DisplayName("US-32 AC-1 the changelog and the API outline have the story, and every test its spec names exists")
  void us32SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Accept a request (US-32, #79, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("30 November 2026 (#79, US-32)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-32-accept-field-task.md"), "US-32", 20, 2);
  }

  @Test
  @DisplayName("US-33 AC-1 the changelog and the API outline have the story, and every test its spec names exists")
  void us33SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Mark a request resolved (US-33, #80, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("30 November 2026 (#80, US-33)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-33-resolve-field-task.md"), "US-33", 20, 1);
  }

  @Test
  @DisplayName("US-47 AC-1 the record, features and the changelog have the story, and every test its spec names exists")
  void us47SpecNamesRealTests() throws Exception {
    var minutes = "Meetings/2026-12-15-sprint-c-planning.md";
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Report a problem on the map (US-47, #105, Bruno de Abreu Lopes)").contains(minutes);
    assertThat(Files.readString(ROOT.resolve("Docs/" + minutes))).contains("## Applied");
    assertThat(Files.readString(ROOT.resolve("Docs/Product/features.md")))
        .contains("The expiry times above were **decided on 15 December 2026**")
        .contains("~~Report types and expiry times (§6.1): team decision~~ Closed on 15 December 2026")
        .doesNotContain("The expiry times above are still open");
    assertThat(Files.readString(ROOT.resolve("Docs/README.md"))).contains("](" + minutes + ")");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("15 December 2026 (#105, US-47)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-47-report-a-problem.md"), "US-47", 20, 2);
  }

  @Test
  @DisplayName("US-50 AC-1 the changelog and the API outline have the story, and every test its spec names exists")
  void us50SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Confirm or reject a report (US-50, #108, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("17 December 2026 (#108, US-50)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-50-confirm-or-reject-report.md"), "US-50", 20, 3);
  }

  @Test
  @DisplayName("US-51 AC-1 the changelog and the API outline have the story, and every test its spec names exists")
  void us51SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Unconfirm a report (US-51, #109, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("18 December 2026 (#109, US-51)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-51-unconfirm-a-report.md"), "US-51", 16, 1);
  }

  @Test
  @DisplayName("US-23 AC-2 the changelog and the API outline have the phone's location, and every test its spec names exists")
  void phoneLocationSpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("The phone's location, part 1 (US-23 AC-2, #251, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("22 December 2026 (#251, US-23 AC-2)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-23-AC-2-phone-location.md"), "US-23", 14, 2,
        ROOT.resolve("backend/events/src/test/java"));
  }

  @Test
  @DisplayName("278 AC-1 the changelog and the API outline have the hand-back, and every test its spec names exists")
  void handBackSpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Hand back a field task when its member leaves the team (#278, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md"))).contains("(#278, 22 December 2026)");
    specNamesRealTests(ROOT.resolve("Docs/specs/278-hand-back-field-task.md"), "278", 8, 1);
  }

  @Test
  @DisplayName("US-49 AC-1 the changelog and the API outline have the story, and every test its spec names exists")
  void us49SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Confirmed reports on the map (US-49, #107, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("22 December 2026 (#107, US-49)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-49-confirmed-reports-on-the-map.md"), "US-49", 14, 2);
  }

  @Test
  @DisplayName("282 AC-1 the changelog and the NFRs have the SLIs, and every test its spec names exists")
  void slisSpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Help-request SLIs, part 1 of #282 (#282, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Product/non-functional-requirements.md")))
        .contains("22 December 2026 (#282 part 1)");
    specNamesRealTests(ROOT.resolve("Docs/specs/282-help-request-slis.md"), "282", 2, 1);
  }

  @Test
  @DisplayName("US-48 AC-1 the changelog, the API outline and the settings have the story, and every test its spec names exists")
  void us48SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Report rate limit (US-48, #106, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("18 December 2026 (#106, US-48)");
    // The values ReportLimitIT tests are the production ones
    assertThat(Files.readString(Path.of("src/main/resources/application.properties")))
        .contains("farol.reports.limit=5").contains("farol.reports.limit-window=10m");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-48-report-rate-limit.md"), "US-48", 7, 1);
  }

  @Test
  @DisplayName("US-52 AC-1 the changelog and the API outline have the story, and every test its spec names exists")
  void us52SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Check a report on site (US-52, #110, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("28 December 2026 (#110, US-52)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-52-check-a-report-on-site.md"), "US-52", 28, 2);
  }

  @Test
  @DisplayName("US-53 AC-1 the changelog and the API outline have the story, and every test its spec names exists")
  void us53SpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Fix a report (US-53, #111, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/api-outline.md")))
        .contains("29 December 2026 (#111, US-53)");
    specNamesRealTests(ROOT.resolve("Docs/specs/US-53-fix-a-report.md"), "US-53", 19, 1);
  }

  @Test
  @DisplayName("346 AC-1 the assessment, the NFRs and the changelog have the rule, and every test its spec names exists")
  void retentionSpecNamesRealTests() throws Exception {
    assertThat(Files.readString(ROOT.resolve("CHANGELOG.md")))
        .contains("Retention after the event (#346, Bruno de Abreu Lopes)");
    assertThat(Files.readString(ROOT.resolve("Docs/Technical/security-and-privacy-assessment.md")))
        .contains("30 days after the event's end date").doesNotContain("Until the event closes, plus")
        .doesNotContain("still await the Reports job");
    assertThat(Files.readString(ROOT.resolve("Docs/Product/non-functional-requirements.md"))).contains("(#346)");
    specNamesRealTests(ROOT.resolve("Docs/specs/346-retention-after-the-event.md"), "346", 16, 4,
        ROOT.resolve("backend/events/src/test/java"));
  }

  /** {@code otherTests}: the test folders of the other services a spec also names tests of (#251: Events). */
  static void specNamesRealTests(Path spec, String prefix, int atLeast, int criteria, Path... otherTests)
      throws Exception {
    var tests = new StringBuilder();
    for (var root : Stream.concat(Stream.of(Path.of("src/test/java")), Stream.of(otherTests)).toList()) {
      try (var files = Files.walk(root)) {
        tests.append(files.filter(f -> f.toString().endsWith(".java")).map(f -> {
          try {
            return Files.readString(f);
          } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
          }
        }).collect(Collectors.joining("\n")));
      }
    }
    var named = Pattern.compile("`(" + prefix + " AC-\\d [^`]+)`").matcher(Files.readString(spec));
    int count = 0;
    while (named.find()) {
      assertThat(tests).as(named.group(1)).contains("\"" + named.group(1) + "\"");
      count++;
    }
    assertThat(count).isGreaterThanOrEqualTo(atLeast);
    for (int ac = 1; ac <= criteria; ac++) {
      assertThat(tests).as("AC-" + ac).contains("@DisplayName(\"" + prefix + " AC-" + ac + " ");
    }
  }
}
