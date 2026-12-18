package pt.isep.labdsof.reports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** US-47 (#105), US-50 (#108): a community report as it is made and decided (specs US-47 D1, D2; US-50 D3, D4). */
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

  /** A pending report of the type, as made at NOW. */
  static CommunityReport pending(ReportType type) {
    return CommunityReport.submit(UUID.randomUUID(), UUID.randomUUID(), "ana", UUID.randomUUID(), type, POINT, NOW);
  }

  static CommunityReport in(ReportStatus status) {
    var r = pending(ReportType.QueueAtEntrance);
    return new CommunityReport(r.id(), r.eventId(), r.reporterId(), r.clientRequestId(), r.type(), r.location(), status,
        r.submittedAt(), NOW.plusSeconds(5), r.expiresAt(), 2);
  }

  static void assertDecided(CommunityReport before, CommunityReport after, ReportStatus status, Instant at) {
    assertThat(before.version()).isEqualTo(1);
    assertThat(after).isEqualTo(new CommunityReport(before.id(), before.eventId(), before.reporterId(),
        before.clientRequestId(), before.type(), before.location(), status, before.submittedAt(), at,
        before.expiresAt(), 2));
  }

  @Test
  @DisplayName("US-50 AC-1 a pending report is confirmed with a new time and version")
  void confirm() {
    var report = pending(ReportType.QueueAtEntrance);
    var at = NOW.plusSeconds(60);
    assertDecided(report, report.confirm(at), ReportStatus.Confirmed, at);
  }

  @Test
  @DisplayName("US-50 AC-2 a pending report is rejected with a new time and version")
  void reject() {
    var report = pending(ReportType.QueueAtEntrance);
    var at = NOW.plusSeconds(60);
    assertDecided(report, report.reject(at), ReportStatus.Rejected, at);
  }

  @Test
  @DisplayName("US-50 AC-1 the same decision again changes nothing")
  void sameDecision() {
    // Long after the report would have expired: a late retry still reads the decision (D4)
    var late = NOW.plus(Duration.ofDays(1));
    var confirmed = in(ReportStatus.Confirmed);
    var rejected = in(ReportStatus.Rejected);
    assertThat(confirmed.confirm(late)).isSameAs(confirmed);
    assertThat(rejected.reject(late)).isSameAs(rejected);
  }

  @Test
  @DisplayName("US-50 AC-1 only a pending report can be decided")
  void onlyPending() {
    var at = NOW.plusSeconds(60);
    for (var status : ReportStatus.values()) {
      var report = in(status);
      if (status != ReportStatus.Pending && status != ReportStatus.Confirmed) {
        assertThatThrownBy(() -> report.confirm(at)).as(status.name()).isInstanceOf(RequestConflictException.class)
            .hasMessage("The report is already " + status);
      }
      if (status != ReportStatus.Pending && status != ReportStatus.Rejected) {
        assertThatThrownBy(() -> report.reject(at)).as(status.name()).isInstanceOf(RequestConflictException.class)
            .hasMessage("The report is already " + status);
      }
    }
  }

  @Test
  @DisplayName("US-50 AC-1 a pending report can be decided until its expiry")
  void untilExpiry() {
    var report = pending(ReportType.QueueAtEntrance);
    var last = report.expiresAt().minusMillis(1);
    assertThat(report.confirm(last).status()).isEqualTo(ReportStatus.Confirmed);
    for (var late : List.of(report.expiresAt(), report.expiresAt().plusMillis(1))) {
      assertThatThrownBy(() -> report.confirm(late)).isInstanceOf(RequestConflictException.class)
          .hasMessage("The report has expired");
      assertThatThrownBy(() -> report.reject(late)).isInstanceOf(RequestConflictException.class)
          .hasMessage("The report has expired");
    }
    // Hazard has no limit: until the team closes it (decision 2 of 15 December 2026)
    assertThat(pending(ReportType.Hazard).confirm(NOW.plus(Duration.ofDays(9))).status())
        .isEqualTo(ReportStatus.Confirmed);
  }

  @Test
  @DisplayName("US-51 AC-1 a confirmed report is unconfirmed with a new time and version")
  void unconfirm() {
    var report = pending(ReportType.QueueAtEntrance).confirm(NOW.plusSeconds(60));
    var at = NOW.plusSeconds(120);
    assertThat(report.unconfirm(at)).isEqualTo(new CommunityReport(report.id(), report.eventId(), report.reporterId(),
        report.clientRequestId(), report.type(), report.location(), ReportStatus.Unconfirmed, report.submittedAt(), at,
        report.expiresAt(), 3));
  }

  @Test
  @DisplayName("US-51 AC-1 unconfirming again changes nothing")
  void unconfirmAgain() {
    // Long after the report would have expired: a late retry still reads the change (D4)
    var unconfirmed = in(ReportStatus.Unconfirmed);
    assertThat(unconfirmed.unconfirm(NOW.plus(Duration.ofDays(1)))).isSameAs(unconfirmed);
  }

  @Test
  @DisplayName("US-51 AC-1 only a confirmed report before its expiry can be unconfirmed")
  void onlyConfirmed() {
    var at = NOW.plusSeconds(60);
    assertThatThrownBy(() -> in(ReportStatus.Pending).unconfirm(at)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is not confirmed");
    for (var status : List.of(ReportStatus.Rejected, ReportStatus.Expired, ReportStatus.Resolved)) {
      assertThatThrownBy(() -> in(status).unconfirm(at)).as(status.name())
          .isInstanceOf(RequestConflictException.class).hasMessage("The report is already " + status);
    }
    // No way back: an unconfirmed report is not confirmed again (D5)
    assertThatThrownBy(() -> in(ReportStatus.Unconfirmed).confirm(at)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is already Unconfirmed");

    var confirmed = in(ReportStatus.Confirmed);
    assertThat(confirmed.unconfirm(confirmed.expiresAt().minusMillis(1)).status())
        .isEqualTo(ReportStatus.Unconfirmed);
    for (var late : List.of(confirmed.expiresAt(), confirmed.expiresAt().plusMillis(1))) {
      assertThatThrownBy(() -> confirmed.unconfirm(late)).isInstanceOf(RequestConflictException.class)
          .hasMessage("The report has expired");
    }
    // Hazard has no limit
    var hazard = pending(ReportType.Hazard).confirm(NOW);
    assertThat(hazard.unconfirm(NOW.plus(Duration.ofDays(9))).status()).isEqualTo(ReportStatus.Unconfirmed);
  }
}
