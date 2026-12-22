package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import pt.isep.labdsof.authusers.domain.TermsAcceptance;

/**
 * What the token says about the caller; claims the token lacks are null. {@code terms} and {@code issuedAt} (the
 * {@code iat}) are read only by {@code GET /me}, and {@code authenticatedAt} (the {@code auth_time}: when the user
 * last logged in, which a renewed token keeps) only by {@code DELETE /me}.
 */
public record Identity(UUID userId, String email, Boolean emailVerified, String name, TermsAcceptance terms,
    Instant issuedAt, Instant authenticatedAt) {

  public Identity {
    Objects.requireNonNull(userId, "userId");
  }

  public Identity(UUID userId, String email, Boolean emailVerified, String name) {
    this(userId, email, emailVerified, name, null);
  }

  public Identity(UUID userId, String email, Boolean emailVerified, String name, TermsAcceptance terms) {
    this(userId, email, emailVerified, name, terms, null);
  }

  public Identity(UUID userId, String email, Boolean emailVerified, String name, TermsAcceptance terms,
      Instant issuedAt) {
    this(userId, email, emailVerified, name, terms, issuedAt, null);
  }
}
