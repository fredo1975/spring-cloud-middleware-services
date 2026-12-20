# syntax=docker/dockerfile:1

FROM eclipse-temurin:25-jdk AS deps
WORKDIR /build

# 1. Install shared commons module into the cached Maven local repository
COPY dvdtheque-commons/ dvdtheque-commons/
COPY dvdtheque-batch-service/mvnw dvdtheque-batch-service/mvnw
COPY dvdtheque-batch-service/.mvn/ dvdtheque-batch-service/.mvn/
COPY dvdtheque-batch-service/pom.xml dvdtheque-batch-service/pom.xml

RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=secret,id=maven_settings \
    chmod +x dvdtheque-batch-service/mvnw && \
    (cd dvdtheque-commons && ../dvdtheque-batch-service/mvnw install -s /run/secrets/maven_settings -DskipTests)

# 2. Pre-download service dependencies via Artifactory mirror (force refresh of cached misses)
RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=secret,id=maven_settings \
    cd dvdtheque-batch-service && \
    ./mvnw dependency:go-offline -s /run/secrets/maven_settings -U -DskipTests

################################################################################

FROM deps AS package
WORKDIR /build

COPY dvdtheque-batch-service/src dvdtheque-batch-service/src

RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=secret,id=maven_settings \
    cd dvdtheque-batch-service && \
    ./mvnw package -s /run/secrets/maven_settings -DskipTests && \
    find target/ -maxdepth 1 -name "*.jar" \
      ! -name "app.jar" \
      ! -name "*-plain.jar" \
      ! -name "original-*.jar" \
      ! -name "*-sources.jar" \
      ! -name "*-javadoc.jar" \
      -exec cp -f {} target/app.jar \; && \
    test -s target/app.jar

################################################################################

FROM package AS extract
WORKDIR /build

RUN java -Djarmode=tools -jar dvdtheque-batch-service/target/app.jar extract \
    --layers dependencies,spring-boot-loader,snapshot-dependencies,application \
    --destination target/extracted

################################################################################

FROM eclipse-temurin:25-jre AS final

ARG UID=10001
RUN adduser \
    --disabled-password \
    --gecos "" \
    --home "/nonexistent" \
    --shell "/sbin/nologin" \
    --no-create-home \
    --uid "${UID}" \
    appuser

WORKDIR /app

COPY --chown=appuser:appuser --from=extract /build/target/extracted/dependencies/ ./
COPY --chown=appuser:appuser --from=extract /build/target/extracted/spring-boot-loader/ ./
COPY --chown=appuser:appuser --from=extract /build/target/extracted/snapshot-dependencies/ ./
COPY --chown=appuser:appuser --from=extract /build/target/extracted/application/ ./

USER appuser

EXPOSE 8089 5009

HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
    CMD curl -f http://localhost:8089/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "exec java -Dspring.profiles.active=docker -Dspring.cloud.config.label=develop -agentlib:jdwp=transport=dt_socket,address=*:5009,server=y,suspend=n -Djava.security.egd=file:/dev/./urandom org.springframework.boot.loader.launch.JarLauncher"]