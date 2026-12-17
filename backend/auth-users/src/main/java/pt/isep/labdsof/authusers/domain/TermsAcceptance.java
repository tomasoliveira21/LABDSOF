package pt.isep.labdsof.authusers.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/** The version of the terms a user accepted at sign-up and when (US-03 D7, D8). */
public record TermsAcceptance(String version, Instant acceptedAt) {

  private static final Pattern VERSION = Pattern.compile("[0-9A-Za-z.-]{1,32}");

  public TermsAcceptance {
    Objects.requireNonNull(version, "version");
    Objects.requireNonNull(acceptedAt, "acceptedAt");
    if (!isValidVersion(version)) {
      throw new IllegalArgumentException("terms version must be 1 to 32 letters, digits, dots or hyphens");
    }
    if (!acceptedAt.isAfter(Instant.EPOCH)) {
      throw new IllegalArgumentException("terms acceptance time must be after the epoch");
    }
  }

  public static boolean isValidVersion(String version) {
    return version != null && VERSION.matcher(version).matches();
  }
}
