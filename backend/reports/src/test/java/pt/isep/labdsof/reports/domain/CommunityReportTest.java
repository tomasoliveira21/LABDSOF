package pt.isep.labdsof.reports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** US-47 (#105): a community report as it is made (spec US-47 D1, D2). */
class CommunityReportTest {

  static final Instant NOW = Instant.parse("2027-05-08T23:14:05Z");
  static final Location POINT = new Location(3, 0.42, 0.77);

  @Test
  @DisplayName("US-47 AC-1 a new report is Pending and expires after the time of its type")
  void submit() {
    var id = UUID.randomUUID();
    var event = UUID.randomUUID();
    var client = UUID.randomUUID();

    var report = CommunityReport.submit(id, event, "ana", client, ReportType.QueueAtEntrance, POINT, NOW);

    assertThat(report.id()).isEqualTo(id);
    assertThat(report.eventId()).isEqualTo(event);
    assertThat(report.reporterId()).isEqualTo("ana");
    assertThat(report.clientRequestId()).isEqualTo(client);
    assertThat(report.type()).isEqualTo(ReportType.QueueAtEntrance);
    assertThat(report.location()).isEqualTo(POINT);
    assertThat(report.status()).isEqualTo(ReportStatus.Pending);
    assertThat(report.submittedAt()).isEqualTo(NOW);
    assertThat(report.updatedAt()).isEqualTo(NOW);
    assertThat(report.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
    assertThat(report.sameContent(ReportType.QueueAtEntrance, POINT)).isTrue();
    assertThat(report.sameContent(ReportType.CrowdedArea, POINT)).isFalse();
    assertThat(report.sameContent(ReportType.QueueAtEntrance, new Location(3, 0.42, 0.78))).isFalse();

    assertThatThrownBy(() -> CommunityReport.submit(id, event, " ", client, ReportType.Hazard, POINT, NOW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> CommunityReport.submit(id, event, "ana", client, null, POINT, NOW))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  @DisplayName("US-47 AC-1 the expiry of each type is the table decided on 15 December 2026")
  void expiryTable() {
    var minutes = new EnumMap<ReportType, Long>(ReportType.class);
    Arrays.stream(ReportType.values()).forEach(type -> minutes.put(type,
        type.expiresAt(NOW) == null ? null : Duration.between(NOW, type.expiresAt(NOW)).toMinutes()));

    assertThat(minutes).hasSize(7).containsAllEntriesOf(Map.of(
        ReportType.QueueAtEntrance, 30L, ReportType.CrowdedArea, 20L, ReportType.WcProblem, 60L,
        ReportType.NoWater, 60L, ReportType.TransportProblem, 30L))
        .containsEntry(ReportType.Hazard, null).containsEntry(ReportType.WrongInformation, null);
    assertThat(CommunityReport.submit(UUID.randomUUID(), UUID.randomUUID(), "ana", UUID.randomUUID(),
        ReportType.Hazard, POINT, NOW).expiresAt()).isNull();
  }
}
