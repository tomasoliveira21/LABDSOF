package pt.isep.labdsof.authusers.domain;

/** What the owner of a friend link is to the one who reads it (US-61 D10, D15). */
public enum Relation {
  None,
  Own,
  RequestSent,
  RequestReceived,
  Friends
}
