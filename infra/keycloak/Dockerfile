# Keycloak with its build step done in the image (ADR-006, #189): `start --optimized` then runs on a
# read-only file system like every other container. `start-dev` cannot, because it rebuilds into
# /opt/keycloak/lib/quarkus at every start. Change a build option here and rebuild the image.
# The Farol extension (farol-registration-terms, US-03 #86) is built in the first stage and copied into providers/
# before the build step, or `start --optimized` would refuse to start with a provider the build never saw.
FROM maven:3.9.9-eclipse-temurin-21-alpine@sha256:5a8b906c4faa11d33f6c74758f67db8eac25441e14b0729f6d50ff78992be58a AS extension
WORKDIR /build
COPY extension/pom.xml ./
COPY extension/src ./src
# Unit tests run in `mvn verify` locally and in CI. The Maven dependencies stay in a cache kept between builds (#219),
# one per image so no two Maven processes write the same files; CI fills it beforehand. Maven's not-found markers
# are not kept, or a dependency that failed to resolve once would not be tried again for 24 h. Maven also retries
# Maven Central for longer (429 Too Many Requests)
RUN --mount=type=cache,id=farol-maven-keycloak,target=/root/.m2/repository,sharing=locked \
    find /root/.m2/repository -name '*.lastUpdated' -delete && \
    mvn --batch-mode --no-transfer-progress -Daether.connector.http.retryHandler.count=10 package

FROM quay.io/keycloak/keycloak:26.8.2@sha256:c68e286cacd87b942ac1939a0a1481461109d6acd3a57dc496969a319a76bbf0
COPY --from=extension /build/target/farol-keycloak-extension.jar /opt/keycloak/providers/
RUN /opt/keycloak/bin/kc.sh build --db=postgres --health-enabled=true
COPY themes/ /opt/keycloak/themes/
COPY --from=farol-assets farol.svg /opt/keycloak/themes/farol/login/resources/img/farol.svg
