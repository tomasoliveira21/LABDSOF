package pt.isep.labdsof.authusers.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TermsAcceptanceTest {

  private static final Instant WHEN = Instant.parse("2026-12-16T10:00:00Z");

  @ParameterizedTest
  @ValueSource(strings = {"2026-12-16", "1", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "v1.2-Z"})
  @DisplayName("US-03 D7 a version of 1 to 32 letters, digits, dots and hyphens is valid")
  void validVersions(String version) {
    assertThat(TermsAcceptance.isValidVersion(version)).isTrue();
    var terms = new TermsAcceptance(version, WHEN);
    assertThat(terms.version()).isEqualTo(version);
    assertThat(terms.acceptedAt()).isEqualTo(WHEN);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "2026 12", "2026/12"})
  @DisplayName("US-03 D7 a version that is empty, longer than 32 or has other characters is refused")
  void invalidVersions(String version) {
    assertThat(TermsAcceptance.isValidVersion(version)).isFalse();
    assertThatThrownBy(() -> new TermsAcceptance(version, WHEN)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("US-03 D7 a null version or time is refused")
  void nullsAreRefused() {
    assertThat(TermsAcceptance.isValidVersion(null)).isFalse();
    assertThatThrownBy(() -> new TermsAcceptance(null, WHEN)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new TermsAcceptance("2026-12-16", null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  @DisplayName("US-03 D7 a time at or before the epoch is refused")
  void epochIsRefused() {
    assertThatThrownBy(() -> new TermsAcceptance("2026-12-16", Instant.EPOCH))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new TermsAcceptance("2026-12-16", Instant.EPOCH.minusSeconds(1)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(new TermsAcceptance("2026-12-16", Instant.EPOCH.plusSeconds(1)).acceptedAt())
        .isEqualTo(Instant.ofEpochSecond(1));
  }
}
