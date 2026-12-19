package pt.isep.labdsof.authusers.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UserAccountTest {

  private static final UUID USER = UUID.fromString("11111111-2222-3333-4444-555555555555");
  private static final Instant NOW = Instant.parse("2026-11-17T10:00:00.123456789Z");

  @Test
  @DisplayName("191 AC-5 a missing name falls back to the part of the e-mail before @")
  void missingNameFallsBackToEmailLocalPart() {
    assertThat(UserAccount.displayNameFrom(null, "ana.silva@farol.test")).isEqualTo("ana.silva");
  }

  @ParameterizedTest(name = "name [{0}]")
  @ValueSource(strings = {"", "   ", " \t"})
  @DisplayName("191 AC-5 a blank name falls back to the part of the e-mail before @")
  void blankNameFallsBackToEmailLocalPart(String name) {
    assertThat(UserAccount.displayNameFrom(name, "ana.silva@farol.test")).isEqualTo("ana.silva");
  }

  @Test
  @DisplayName("191 AC-5 the name claim is trimmed")
  void nameIsTrimmed() {
    assertThat(UserAccount.displayNameFrom("  Ana Silva  ", "x@farol.test")).isEqualTo("Ana Silva");
  }

  @Test
  @DisplayName("191 AC-5 a name longer than 100 characters is cut to 100, one of 100 is kept")
  void longNameIsCutToHundred() {
    var hundred = "a".repeat(100);
    assertThat(UserAccount.displayNameFrom(hundred, "x@farol.test")).isEqualTo(hundred);
    assertThat(UserAccount.displayNameFrom(hundred + "b", "x@farol.test")).isEqualTo(hundred);
    assertThat(UserAccount.displayNameFrom("b".repeat(500), "x@farol.test")).isEqualTo("b".repeat(100));
    assertThat(UserAccount.displayNameFrom("a".repeat(99), "x@farol.test")).isEqualTo("a".repeat(99));
  }

  @Test
  @DisplayName("191 AC-5 the cut counts characters, not UTF-16 units, so an emoji is never split")
  void cutCountsCodePoints() {
    var emoji = "😀"; // one character, two UTF-16 units
    var name = emoji.repeat(101);
    var shown = UserAccount.displayNameFrom(name, "x@farol.test");
    assertThat(shown).isEqualTo(emoji.repeat(100));
    assertThat(shown.codePointCount(0, shown.length())).isEqualTo(100);
    assertThat(UserAccount.displayNameFrom(emoji.repeat(100), "x@farol.test")).isEqualTo(emoji.repeat(100));
  }

  @Test
  @DisplayName("191 AC-5 an e-mail with nothing before @ gives the whole e-mail as name")
  void emailWithoutLocalPartGivesWholeEmail() {
    assertThat(UserAccount.displayNameFrom(null, "@farol.test")).isEqualTo("@farol.test");
    assertThat(UserAccount.displayNameFrom(null, "no-at-sign")).isEqualTo("no-at-sign");
    assertThat(UserAccount.displayNameFrom(null, "a@b")).isEqualTo("a");
  }

  @ParameterizedTest(name = "e-mail [{0}]")
  @ValueSource(strings = {"  rita@farol.test", "rita @farol.test ", "\trita\t@farol.test"})
  @DisplayName("191 review a fallback name is stripped, so spaces around the local part never reach the column")
  void fallbackNameIsStripped(String email) {
    assertThat(UserAccount.displayNameFrom(null, email)).isEqualTo("rita");
  }

  @ParameterizedTest(name = "e-mail [{0}]")
  @ValueSource(strings = {" @farol.test", "   @farol.test", "\t@x.pt"})
  @DisplayName("191 review an e-mail with only spaces before the @ falls back to the whole address, never blank")
  void blankLocalPartFallsBackToWholeEmail(String email) {
    var shown = UserAccount.displayNameFrom(null, email);

    assertThat(shown).isEqualTo(email.strip()).isNotBlank();
  }

  @Test
  @DisplayName("191 review a NUL in the name or the e-mail is dropped: PostgreSQL text columns reject it")
  void nulIsDroppedFromTheDisplayName() {
    assertThat(UserAccount.displayNameFrom("An\0a Silva", "x@farol.test")).isEqualTo("Ana Silva");
    assertThat(UserAccount.displayNameFrom("\0", "rita@farol.test")).isEqualTo("rita");
    assertThat(UserAccount.displayNameFrom(null, "ri\0ta@farol.test")).isEqualTo("rita");
    assertThat(UserAccount.displayNameFrom("\0  \0", "\0@farol.test")).isEqualTo("@farol.test");
    assertThat(UserAccount.provision(USER, "rita@farol.test", false, "An\0a", NOW).displayName())
        .isEqualTo("Ana");
  }

  @Test
  @DisplayName("191 review provision records whether the token's e-mail was verified")
  void provisionRecordsWhetherTheEmailIsVerified() {
    assertThat(UserAccount.provision(USER, "ana@farol.test", true, "Ana", NOW).emailVerified()).isTrue();
    assertThat(UserAccount.provision(USER, "ana@farol.test", false, "Ana", NOW).emailVerified()).isFalse();
  }

  @Test
  @DisplayName("191 AC-5 a new account is Active at version 1 with the token's id and e-mail")
  void newAccountIsActiveAtVersionOne() {
    var account = UserAccount.provision(USER, "ana@farol.test", true, "Ana", NOW);

    assertThat(account.userId()).isEqualTo(USER);
    assertThat(account.email()).isEqualTo("ana@farol.test");
    assertThat(account.displayName()).isEqualTo("Ana");
    assertThat(account.status()).isEqualTo(AccountStatus.Active);
    assertThat(account.version()).isEqualTo(1);
  }

  @Test
  @DisplayName("191 AC-5 a new e-mail keeps the name, status, version and creation time")
  void newEmailKeepsTheRest() {
    var original = new UserAccount(USER, "old@farol.test", false, "Ana", AccountStatus.Active, 7,
        Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-02T00:00:00Z"));

    var changed = original.withEmail("new@farol.test", true, NOW);

    assertThat(changed.email()).isEqualTo("new@farol.test");
    assertThat(changed.emailVerified()).isTrue();
    assertThat(changed.displayName()).isEqualTo("Ana");
    assertThat(changed.status()).isEqualTo(AccountStatus.Active);
    assertThat(changed.version()).isEqualTo(7);
    assertThat(changed.userId()).isEqualTo(USER);
    assertThat(changed.createdAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
    assertThat(changed.updatedAt()).isEqualTo(Instant.parse("2026-11-17T10:00:00.123456Z"));
  }

  @Test
  @DisplayName("191 AC-5 times are kept to the microsecond, as the database stores them")
  void timesAreKeptToTheMicrosecond() {
    var account = UserAccount.provision(USER, "ana@farol.test", true, "Ana", NOW);

    assertThat(account.createdAt()).isEqualTo(Instant.parse("2026-11-17T10:00:00.123456Z"));
    assertThat(account.updatedAt()).isEqualTo(account.createdAt());
    assertThat(Duration.between(account.createdAt(), NOW)).isEqualTo(Duration.ofNanos(789));
  }

  @Test
  @DisplayName("US-03 D8 withTerms keeps the version and sets updatedAt")
  void withTermsKeepsTheVersionAndSetsUpdatedAt() {
    var original = new UserAccount(USER, "old@farol.test", true, "Ana", AccountStatus.Active, 7,
        Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-02T00:00:00Z"));
    var terms = new TermsAcceptance("2026-12-16", Instant.parse("2026-12-16T00:00:00Z"));

    var changed = original.withTerms(terms, NOW);

    assertThat(changed.terms()).isEqualTo(terms);
    assertThat(changed.version()).isEqualTo(7);
    assertThat(changed.updatedAt()).isEqualTo(Instant.parse("2026-11-17T10:00:00.123456Z"));
    assertThat(changed.createdAt()).isEqualTo(original.createdAt());
    assertThat(changed.email()).isEqualTo("old@farol.test");
    assertThat(changed.emailVerified()).isTrue();
    assertThat(changed.displayName()).isEqualTo("Ana");
    assertThat(changed.status()).isEqualTo(AccountStatus.Active);
    assertThat(original.terms()).isNull();
  }

  @Test
  @DisplayName("US-03 D8 a new e-mail keeps the terms, and provision stores them")
  void newEmailKeepsTheTermsAndProvisionStoresThem() {
    var terms = new TermsAcceptance("2026-12-16", Instant.parse("2026-12-16T00:00:00Z"));

    var account = UserAccount.provision(USER, "ana@farol.test", true, "Ana", NOW, terms);

    assertThat(account.terms()).isEqualTo(terms);
    assertThat(account.withEmail("new@farol.test", true, NOW).terms()).isEqualTo(terms);
    assertThat(UserAccount.provision(USER, "ana@farol.test", true, "Ana", NOW).terms()).isNull();
  }

  private static final Instant T = Instant.parse("2026-12-18T10:00:00Z");

  private static UserAccount namedAt(String name, Instant displayNameAt) {
    return new UserAccount(USER, "ana@farol.test", true, name, AccountStatus.Active, 1,
        Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-02T00:00:00Z"), null, displayNameAt);
  }

  @Test
  @DisplayName("US-04 D5 provision stores the token's iat as the name's time, or the creation time without one")
  void provisionStoresTheIatAsTheNamesTime() {
    var iat = Instant.parse("2026-12-18T09:59:00Z");

    var withIat = UserAccount.provision(USER, "ana@farol.test", true, "Ana", NOW, null, iat);
    var without = UserAccount.provision(USER, "ana@farol.test", true, "Ana", NOW, null, null);

    assertThat(withIat.displayNameAt()).isEqualTo(iat);
    assertThat(without.displayNameAt()).isEqualTo(Instant.parse("2026-11-17T10:00:00.123456Z"));
    assertThat(UserAccount.provision(USER, "ana@farol.test", true, "Ana", NOW).displayNameAt())
        .isEqualTo(without.createdAt());
  }

  @Test
  @DisplayName("US-04 D4 a later token with another name is followed")
  void aLaterTokenWithAnotherNameIsFollowed() {
    assertThat(namedAt("Ana", T).follows("Conceição Gonçalves", T.plusSeconds(1))).isTrue();
  }

  @Test
  @DisplayName("US-04 D4 a token issued at or before the stored name's time, or without iat, is not followed")
  void anOlderTokenIsNotFollowed() {
    var account = namedAt("Ana", T);

    assertThat(account.follows("Other", T)).isFalse();
    assertThat(account.follows("Other", T.minusSeconds(1))).isFalse();
    assertThat(account.follows("Other", null)).isFalse();
  }

  @Test
  @DisplayName("US-04 D4 a name that derives to the stored one is not followed")
  void aNameThatDerivesToTheStoredOneIsNotFollowed() {
    var claim = "b".repeat(120);
    var later = T.plusSeconds(1);

    assertThat(namedAt("b".repeat(100), T).follows(claim, later)).isFalse();
    assertThat(namedAt("Ana", T).follows("  Ana  ", later)).isFalse();
    assertThat(namedAt("Ana", T).follows("An\0a", later)).isFalse();
  }

  @Test
  @DisplayName("US-04 D4 a missing or blank name follows the e-mail's local part")
  void aMissingOrBlankNameFollowsTheEmailsLocalPart() {
    var account = namedAt("Ana Silva", T);

    assertThat(account.nameFrom(null)).isEqualTo("ana");
    assertThat(account.nameFrom("  ")).isEqualTo("ana");
    assertThat(account.follows(null, T.plusSeconds(1))).isTrue();
  }

  @Test
  @DisplayName("US-04 D4 renamed carries the new name, its iat, the new version and the update time")
  void renamedCarriesTheNewNameItsIatTheVersionAndTheUpdateTime() {
    var terms = new TermsAcceptance("2026-12-16", Instant.parse("2026-12-16T00:00:00Z"));
    var original = new UserAccount(USER, "ana@farol.test", true, "Ana", AccountStatus.Active, 1,
        Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-02T00:00:00Z"), terms, T);

    var renamed = original.renamed("Nova", T.plusSeconds(5), 2, NOW);

    assertThat(renamed.displayName()).isEqualTo("Nova");
    assertThat(renamed.displayNameAt()).isEqualTo(T.plusSeconds(5));
    assertThat(renamed.version()).isEqualTo(2);
    assertThat(renamed.updatedAt()).isEqualTo(Instant.parse("2026-11-17T10:00:00.123456Z"));
    assertThat(renamed).usingRecursiveComparison()
        .ignoringFields("displayName", "displayNameAt", "version", "updatedAt").isEqualTo(original);
  }

  @Test
  @DisplayName("US-04 D5 withEmail and withTerms keep displayNameAt")
  void withEmailAndWithTermsKeepDisplayNameAt() {
    var account = namedAt("Ana", T);
    var terms = new TermsAcceptance("2026-12-16", Instant.parse("2026-12-16T00:00:00Z"));

    assertThat(account.withEmail("new@farol.test", true, NOW).displayNameAt()).isEqualTo(T);
    assertThat(account.withTerms(terms, NOW).displayNameAt()).isEqualTo(T);
  }
}
