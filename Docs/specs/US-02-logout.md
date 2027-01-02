# US-02 · Log out

[Issue #60](https://github.com/tomasoliveira21/LABDSOF/issues/60) · Sprint B

| Criterion | Verification |
|---|---|
| US-02 AC-1 · End the browser session | The Compose smoke test performs RP-initiated logout and confirms that silent login requires credentials again. |
| US-02 AC-2 · Refuse the previous access token | The Compose smoke test presents the same signed token before and immediately after logout. The gateway tests cover an inactive session and identity-provider failure. |

The app keeps using Keycloak's RP-initiated logout. The only public API entry point checks each protected token's active state at Keycloak after JWT validation and account rate limiting. An inactive token gets `401`. If introspection fails, the gateway fails closed with `503` and `Retry-After`. Active responses are not cached, so a previous success cannot keep the token usable after logout. Internal services still check JWT signatures and claims. The gateway logs introspection failures with the request correlation ID, exception type and any HTTP status from Keycloak. Tokens, client credentials and Keycloak response bodies stay out of the logs.

## Performance and availability

Per-request introspection preserves immediate refusal of the old token. A 15–30 second positive cache would allow a previously checked token to work during that interval after logout. The gateway makes one synchronous Keycloak call per authenticated API request that passes its account limiter. At the estimated peak of the festival ([architecture §10.1](../Technical/architecture.md#101-peak-load-and-scaling-j3)), this means approximately 1,300 introspections per second, and 200 at the [NFR-05](../Product/non-functional-requirements.md) target, in addition to the API workload, sustained for ten minutes. Keycloak latency counts toward API latency, and Keycloak errors or timeouts count toward the API error budget as `503`. The gateway configures two seconds each for connection and response timeouts.

Sprint C's k6 run should use the production token-check path with one instance per service and the expected polling mix. Record API p95 and p99, the total API error rate, Keycloak introspection latency and rate, and the gateway's introspection-related `503` rate. The thresholds remain p95 < 500 ms, p99 < 1.5 s and errors < 1%. Revisit the revocation design if those targets are missed.

### First k6 trials (#282, 29 December 2026)

Short trials of scenario L4 on a development laptop that also ran k6 (12 threads, 8 GB for Docker): they are not the evidence of NFR-05. The [full runs](../Technical/evidence/282-k6-runs.md) of the same day are: 200 a second held, which is now the target of NFR-05 ([approved](../Meetings/2026-12-31-approval-of-proposed-decisions.md) on 31 December 2026). Above it, nearly every error in the gateway's log is a failure of this check.

| | Before | Now |
|---|---|---|
| Limit found | About 260 requests a second. The gateway then answered `503` to everything until it was restarted, and its container stayed healthy | Between 160 a second (with Prometheus and Grafana running too) and 320 (without them), p95 near 500 ms and no errors. One trial of each, with a stray process on the laptop, so the numbers can move |
| Far over the limit (900 a second) | Not run | 6.6 % of `503`, and normal answers as soon as the load ends |

- **Threads.** Each introspection started a native thread, and the container allows 128. The gateway's client now uses virtual threads and HTTP/1.1. With 1 or 2 CPUs the JDK still starts one short-lived thread for each call. The other services had the same fault: Tomcat's own maximum of 200 threads went over the 128, and Events stopped answering for good. Compose now sets 40 (`SERVER_TOMCAT_THREADS_MAX`).
- **Database.** Events waited for a connection more than it worked. Its pool has now the 10 that a service may have.
- **What is left is the machine's CPU**, shared by the gateway, Events, Keycloak, PostgreSQL and k6. 1,300 a second is not expected on it.
- **No cache of active sessions.** Each open app polls every 10 seconds, so a cache of 5 seconds would almost never have the answer, and k6, where one account stands for many apps, would show a gain that the event does not get. A longer one would let a token work after logout.
- **Open:** the gateway has no timeouts for the calls to the services, which [ADR-013](../Technical/adr/0013-api-gateway.md) sets at 2 s to connect and 10 s to answer. The client's own response timeout also ends a slow download of the map, so that one needs another way.

## Keycloak setup

The confidential `farol-gateway` client has no interactive flows, service account or administrative roles. Keycloak 26.8.2 returns `active: false` when the introspecting client is absent from the token's audience, including when the browser session is still active. A local check against the project image reproduced this with the mapper removed and saw `active: true` after restoring it. Web access tokens carry both the existing `farol-api` audience and the introspection client's audience. Set `FAROL_GATEWAY_CLIENT_SECRET` in `infra/.env` to a private value. Fresh Compose realms import the client and mapper from the realm file. For an existing realm, add the confidential client and the audience mapper described in the realm file before upgrading. Existing signed-in users must log in again to obtain tokens with the new audience.

[Keycloak upgrade guide on introspection audience validation](https://www.keycloak.org/docs/26.8.2/upgrading/#_token_introspection_now_validates_audience_claim)
