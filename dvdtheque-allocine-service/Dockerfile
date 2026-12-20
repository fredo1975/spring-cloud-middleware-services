# syntax=docker/dockerfile:1

FROM eclipse-temurin:25-jdk AS deps
WORKDIR /build

# 1. Install shared commons module into the cached Maven local repository
COPY dvdtheque-commons/ dvdtheque-commons/
COPY dvdtheque-allocine-service/mvnw dvdtheque-allocine-service/mvnw
COPY dvdtheque-allocine-service/.mvn/ dvdtheque-allocine-service/.mvn/
COPY dvdtheque-allocine-service/pom.xml dvdtheque-allocine-service/pom.xml

RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=secret,id=maven_settings \
    chmod +x dvdtheque-allocine-service/mvnw && \
    (cd dvdtheque-commons && ../dvdtheque-allocine-service/mvnw install -s /run/secrets/maven_settings -DskipTests)

# 2. Pre-download service dependencies via Artifactory mirror (force refresh of cached misses)
RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=secret,id=maven_settings \
    cd dvdtheque-allocine-service && \
    ./mvnw dependency:go-offline -s /run/secrets/maven_settings -U -DskipTests

################################################################################

FROM deps AS package
WORKDIR /build

COPY dvdtheque-allocine-service/src dvdtheque-allocine-service/src

RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=secret,id=maven_settings \
    cd dvdtheque-allocine-service && \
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

RUN java -Djarmode=tools -jar dvdtheque-allocine-service/target/app.jar extract \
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

EXPOSE 8087 5007

HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
    CMD curl -f http://localhost:8087/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "exec java -Dspring.profiles.active=docker -Dspring.cloud.config.label=develop -agentlib:jdwp=transport=dt_socket,address=*:5007,server=y,suspend=n -Djava.security.egd=file:/dev/./urandom org.springframework.boot.loader.launch.JarLauncher"]