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

  static CommunityReport anonymised(UUID client, Location location, ReportStatus status) {
    return new CommunityReport(UUID.randomUUID(), UUID.randomUUID(), null, client, ReportType.Hazard, location,
        status, NOW, NOW, null, 2);
  }

  @Test
  @DisplayName("US-05 D13 an anonymised report has no reporter, point or client id, in any status")
  void anonymisedReport() {
    for (var status : ReportStatus.values()) {
      var report = anonymised(null, null, status);
      assertThat(report.isAnonymised()).isTrue();
      assertThat(report.reporterId()).isNull();
      assertThat(report.location()).isNull();
      assertThat(report.clientRequestId()).isNull();
    }
    assertThat(CommunityReport.submit(UUID.randomUUID(), UUID.randomUUID(), "ana", UUID.randomUUID(),
        ReportType.Hazard, POINT, NOW).isAnonymised()).isFalse();
  }

  @Test
  @DisplayName("US-05 D13 a report is whole or anonymised")
  void wholeOrAnonymised() {
    var id = UUID.randomUUID();
    var event = UUID.randomUUID();
    var client = UUID.randomUUID();
    assertThatThrownBy(() -> anonymised(client, null, ReportStatus.Expired))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("a report is whole or anonymised");
    assertThatThrownBy(() -> anonymised(null, POINT, ReportStatus.Expired))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("a report is whole or anonymised");
    // With a reporter the existing checks still apply
    assertThatThrownBy(() -> new CommunityReport(id, event, "ana", null,
        ReportType.Hazard, POINT, ReportStatus.Pending, NOW, NOW, null, 1))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new CommunityReport(id, event, "ana", client,
        ReportType.Hazard, null, ReportStatus.Pending, NOW, NOW, null, 1))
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
    assertThat(report.unconfirm(at, false)).isEqualTo(new CommunityReport(report.id(), report.eventId(),
        report.reporterId(), report.clientRequestId(), report.type(), report.location(), ReportStatus.Unconfirmed, report.submittedAt(), at,
        report.expiresAt(), 3));
  }

  @Test
  @DisplayName("US-51 AC-1 unconfirming again changes nothing")
  void unconfirmAgain() {
    // Long after the report would have expired: a late retry still reads the change (D4)
    var unconfirmed = in(ReportStatus.Unconfirmed);
    assertThat(unconfirmed.unconfirm(NOW.plus(Duration.ofDays(1)), false)).isSameAs(unconfirmed);
  }

  @Test
  @DisplayName("US-51 AC-1 only a confirmed report can be unconfirmed, also after its expiry")
  void onlyConfirmed() {
    var at = NOW.plusSeconds(60);
    assertThatThrownBy(() -> in(ReportStatus.Pending).unconfirm(at, false)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is not confirmed");
    for (var status : List.of(ReportStatus.Rejected, ReportStatus.Expired, ReportStatus.Resolved)) {
      assertThatThrownBy(() -> in(status).unconfirm(at, false)).as(status.name())
          .isInstanceOf(RequestConflictException.class).hasMessage("The report is already " + status);
    }
    // No way back: an unconfirmed report is not confirmed again (D5)
    assertThatThrownBy(() -> in(ReportStatus.Unconfirmed).confirm(at)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is already Unconfirmed");

    // Before, at and after its expiry: a false report found late still loses its credit (D3)
    var confirmed = in(ReportStatus.Confirmed);
    var expiry = confirmed.expiresAt();
    for (var when : List.of(expiry.minusMillis(1), expiry, expiry.plusMillis(1))) {
      assertThat(confirmed.unconfirm(when, false).status()).isEqualTo(ReportStatus.Unconfirmed);
    }
    // Hazard has no limit
    var hazard = pending(ReportType.Hazard).confirm(NOW);
    assertThat(hazard.unconfirm(NOW.plus(Duration.ofDays(9)), false).status()).isEqualTo(ReportStatus.Unconfirmed);
  }

  @Test
  @DisplayName("US-49 AC-2 an expired report is unconfirmed only if it was confirmed")
  void unconfirmExpired() {
    var expired = in(ReportStatus.Expired);
    var at = NOW.plus(Duration.ofHours(3));
    // Confirmed before its time was up: a false report found late still loses its credit (D4)
    assertThat(expired.unconfirm(at, true)).isEqualTo(new CommunityReport(expired.id(), expired.eventId(),
        expired.reporterId(), expired.clientRequestId(), expired.type(), expired.location(), ReportStatus.Unconfirmed,
        expired.submittedAt(), at, expired.expiresAt(), 3));
    // Never confirmed: nothing to withdraw
    assertThatThrownBy(() -> expired.unconfirm(at, false)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is already Expired");
    // The flag only opens Expired: the other statuses keep their answers
    var pending = in(ReportStatus.Pending);
    assertThatThrownBy(() -> pending.unconfirm(at, true)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is not confirmed");
    var rejected = in(ReportStatus.Rejected);
    assertThatThrownBy(() -> rejected.unconfirm(at, true))
        .isInstanceOf(RequestConflictException.class).hasMessage("The report is already Rejected");
    assertThat(in(ReportStatus.Confirmed).unconfirm(at, true).status()).isEqualTo(ReportStatus.Unconfirmed);
  }

  @Test
  @DisplayName("US-49 AC-2 a report is on the map while confirmed and before its expiry, and expires at it")
  void expiry() {
    var confirmed = in(ReportStatus.Confirmed);
    var expiry = confirmed.expiresAt();
    assertThat(confirmed.isOnMapAt(expiry.minusMillis(1))).isTrue();
    assertThat(confirmed.isOnMapAt(expiry)).isFalse();
    for (var status : List.of(ReportStatus.Pending, ReportStatus.Rejected, ReportStatus.Expired,
        ReportStatus.Resolved, ReportStatus.Unconfirmed)) {
      assertThat(in(status).isOnMapAt(NOW)).as(status.name()).isFalse();
    }
    var hazard = pending(ReportType.Hazard).confirm(NOW);
    assertThat(hazard.isOnMapAt(NOW.plus(Duration.ofDays(9)))).isTrue();

    // Pending or Confirmed, from its expiry on: Expired, one version later (D3)
    assertThat(confirmed.expire(expiry.minusMillis(1))).isSameAs(confirmed);
    var at = expiry.plusSeconds(20);
    assertThat(confirmed.expire(at)).isEqualTo(new CommunityReport(confirmed.id(), confirmed.eventId(),
        confirmed.reporterId(), confirmed.clientRequestId(), confirmed.type(), confirmed.location(),
        ReportStatus.Expired, confirmed.submittedAt(), at, expiry, 3));
    assertThat(in(ReportStatus.Pending).expire(expiry).status()).isEqualTo(ReportStatus.Expired);
    for (var status : List.of(ReportStatus.Rejected, ReportStatus.Expired, ReportStatus.Resolved,
        ReportStatus.Unconfirmed)) {
      var other = in(status);
      assertThat(other.expire(at)).as(status.name()).isSameAs(other);
    }
    assertThat(hazard.expire(NOW.plus(Duration.ofDays(9)))).isSameAs(hazard);
  }

  @Test
  @DisplayName("US-52 AC-1 only a pending report before its expiry can be checked")
  void checkable() {
    var expiry = NOW.plusSeconds(60);
    for (var status : ReportStatus.values()) {
      var report = new CommunityReport(UUID.randomUUID(), UUID.randomUUID(), "ana", UUID.randomUUID(),
          ReportType.QueueAtEntrance, POINT, status, NOW, NOW, expiry, 1);
      if (status == ReportStatus.Pending) {
        report.requireCheckableAt(expiry.minusMillis(1));
        assertThatThrownBy(() -> report.requireCheckableAt(expiry))
            .isInstanceOf(RequestConflictException.class).hasMessage("The report has expired");
      } else {
        assertThatThrownBy(() -> report.requireCheckableAt(NOW)).isInstanceOf(RequestConflictException.class)
            .hasMessage("The report is already " + status);
      }
    }
    // A Hazard has no expiry
    CommunityReport.submit(UUID.randomUUID(), UUID.randomUUID(), "ana", UUID.randomUUID(), ReportType.Hazard, POINT,
        NOW).requireCheckableAt(NOW.plus(Duration.ofDays(3)));
  }

  @Test
  @DisplayName("US-53 AC-1 only a confirmed report before its expiry can be fixed")
  void fixable() {
    var expiry = NOW.plusSeconds(60);
    for (var status : ReportStatus.values()) {
      var report = new CommunityReport(UUID.randomUUID(), UUID.randomUUID(), "ana", UUID.randomUUID(),
          ReportType.WcProblem, POINT, status, NOW, NOW, expiry, 2);
      if (status == ReportStatus.Confirmed) {
        var at = expiry.minusMillis(1);
        report.requireFixableAt(at);
        assertThat(report.resolve(at)).isEqualTo(new CommunityReport(report.id(), report.eventId(), "ana",
            report.clientRequestId(), ReportType.WcProblem, POINT, ReportStatus.Resolved, NOW, at, expiry, 3));
        assertThatThrownBy(() -> report.requireFixableAt(expiry)).isInstanceOf(RequestConflictException.class)
            .hasMessage("The report has expired");
        assertThat(report.resolve(expiry).status()).isEqualTo(ReportStatus.Resolved);
      } else {
        assertThatThrownBy(() -> report.requireFixableAt(NOW)).as(status.name())
            .isInstanceOf(RequestConflictException.class).hasMessage(status == ReportStatus.Pending
                ? "The report is not confirmed" : "The report is already " + status);
      }
    }
    // A Hazard has no expiry
    pending(ReportType.Hazard).confirm(NOW).requireFixableAt(NOW.plus(Duration.ofDays(3)));
  }

  @Test
  @DisplayName("US-53 AC-1 an expired report is resolved while it has its content")
  void resolvedAfterExpiry() {
    var confirmed = pending(ReportType.WcProblem).confirm(NOW);
    var expired = confirmed.expire(confirmed.expiresAt());
    var at = confirmed.expiresAt().plusSeconds(300);
    var resolved = expired.resolve(at);
    assertThat(resolved).isEqualTo(new CommunityReport(expired.id(), expired.eventId(), expired.reporterId(),
        expired.clientRequestId(), expired.type(), expired.location(), ReportStatus.Resolved, expired.submittedAt(), at,
        expired.expiresAt(), expired.version() + 1));
    assertThat(resolved.resolve(at.plusSeconds(1))).isSameAs(resolved);
    var anonymised = new CommunityReport(expired.id(), expired.eventId(), null, null, expired.type(), null,
        ReportStatus.Expired, expired.submittedAt(), at, expired.expiresAt(), expired.version());
    assertThatThrownBy(() -> anonymised.resolve(at)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is already Expired");
    for (var status : List.of(ReportStatus.Pending, ReportStatus.Rejected, ReportStatus.Unconfirmed)) {
      var report = new CommunityReport(expired.id(), expired.eventId(), "ana", UUID.randomUUID(), expired.type(),
          POINT, status, NOW, NOW, expired.expiresAt(), 2);
      assertThatThrownBy(() -> report.resolve(at)).isInstanceOf(RequestConflictException.class)
          .hasMessage("The report is already " + status);
    }
  }
}
