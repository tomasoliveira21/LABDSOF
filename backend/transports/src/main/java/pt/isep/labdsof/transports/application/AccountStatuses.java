package pt.isep.labdsof.transports.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.transports.domain.AccountStatus;
import pt.isep.labdsof.transports.domain.AccountStatusChange;

/** Port: the copy of each account's status, which is also the tombstone of a deleted account (spec US-05 D3). */
public interface AccountStatuses {

  /** The status Transports holds for the account; empty when no message about it has arrived. */
  Optional<AccountStatus> find(UUID userId);

  /** Writes only when the stored version is older and the stored status is not {@code Deleted}; true when it wrote. */
  boolean upsertIfNewer(AccountStatusChange change, Instant at);

  /** Marks the account {@code Deleted} whatever its version (the larger one is kept); it never goes back. */
  void markDeleted(UUID userId, long version, Instant deletedAt);
}
