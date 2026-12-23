package pt.isep.labdsof.reports.domain;

/**
 * Where a help request's location came from (#251): marked on the map, or the phone's position converted to it.
 * Constants are the contract values and the values of the {@code help_request.location_source} column.
 */
@SuppressWarnings("java:S115")
public enum LocationSource {
  Map,
  Gps
}
