# Release rollback and recovery rehearsal

Run on 2 December 2026 for [#271](https://github.com/tomasoliveira21/LABDSOF/issues/271). The source and restore ran as separate Docker Compose projects on the same macOS laptop, with synthetic accounts, a synthetic map and loopback ports. The repository has one published tag, `v0.1.0`. The two tags below were created in the isolated clone for this rehearsal.

| Role | Local rehearsal tag | Source |
| --- | --- | --- |
| Candidate | `sprint-b-rehearsal-candidate` | `b6b4207` |
| Previous | `sprint-b-rehearsal-previous` | `c77b122` |

## Rollback · 43 seconds

1. Built and started the full candidate stack with versioned images. Through the gateway, created an event and map, published the event, joined a participant and stored a synthetic help request. The participant read it with HTTP 200 and a non-member received 404.
2. Built the full previous revision with the local layer cache and ran Compose up against the same project and volumes. The 43 s includes calling the build, replacing the stack, reading back the same request and running the authenticated identity and Reports smoke scripts. The Compose up completed without a Flyway error. The measured result was within the NFR-13 target of 10 minutes.
3. Stopped the broker and submitted a second synthetic request. The participant could still read it and the outsider still received 404. The matching outbox row was unpublished while RabbitMQ was stopped and gained a publication timestamp after RabbitMQ restarted. The Reports queue and its DLQ had zero waiting messages in the captured snapshots. The Reports consumer count changed from one before the outage to zero in the immediate post-publication snapshot.

## Fresh restore · 43 seconds

The [backup/restore commands](../local-delivery.md#six-databases-and-event-maps) ran before the rollback and against a clean project after it. The backup held the six databases (`auth_users`, `events`, `reports`, `transports`, `badges`, `keycloak`) and a separate Events map archive. The script rejected an attempt to restore over the running source project. It restored the databases and map successfully in the fresh project. The 43 s includes startup, restoration, the original request's HTTP 200, the outsider's 404, the map-file check and both smoke scripts. This was within the 60-minute NFR-13 restore target for this scenario.

Queued RabbitMQ messages and changes after the backup, including the second request used in the outage test, are outside the archive. The local timing used prebuilt candidate images for the restore. A repeat on the team's backup laptop and rollback between published release tags remain unverified.
