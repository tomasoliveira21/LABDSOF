package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import pt.isep.labdsof.authusers.domain.TermsAcceptance;

/**
 * What the token says about the caller; claims the token lacks are null. {@code terms} and {@code issuedAt} (the
 * {@code iat}) are read only by {@code GET /me}.
 */
public record Identity(UUID userId, String email, Boolean emailVerified, String name, TermsAcceptance terms,
    Instant issuedAt) {

  public Identity {
    Objects.requireNonNull(userId, "userId");
  }

  public Identity(UUID userId, String email, Boolean emailVerified, String name) {
    this(userId, email, emailVerified, name, null);
  }

  public Identity(UUID userId, String email, Boolean emailVerified, String name, TermsAcceptance terms) {
    this(userId, email, emailVerified, name, terms, null);
  }
}
