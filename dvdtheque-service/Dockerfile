# syntax=docker/dockerfile:1.7

FROM eclipse-temurin:25-jdk AS commons-build
WORKDIR /workspace

# Copy Maven wrapper and POMs first for better layer caching
COPY dvdtheque-service/mvnw dvdtheque-service/mvnw
COPY dvdtheque-service/.mvn dvdtheque-service/.mvn
COPY dvdtheque-commons/pom.xml dvdtheque-commons/pom.xml

# Copy commons sources
COPY dvdtheque-commons/src dvdtheque-commons/src

RUN --mount=type=cache,id=maven-repo-v1,target=/root/.m2/repository,sharing=locked \
    --mount=type=secret,id=maven_settings,required=true \
    set -euo pipefail; \
    REPO_DIR="/root/.m2/repository"; \
    mkdir -p "${REPO_DIR}" /workspace/dvdtheque-commons/target; \
    chmod +x dvdtheque-service/mvnw; \
    ( \
      cd dvdtheque-commons && \
      ../dvdtheque-service/mvnw install \
        -B \
        -ntp \
        -e \
        -s /run/secrets/maven_settings \
        -Dmaven.repo.local="${REPO_DIR}" \
        -DskipTests \
    ) || { \
      rc=$?; \
      echo "=== Maven build failed (exit=${rc}) ===" >&2; \
      echo "REPO_DIR=${REPO_DIR}" >&2; \
      df -h "${REPO_DIR}" /workspace >&2 || true; \
      ls -la "${REPO_DIR}/org/codehaus/plexus/plexus-java/1.4.0" 2>&1 || true; \
      exit "${rc}"; \
    }

# Stage the built artifact outside the BuildKit cache mount so downstream stages can COPY it deterministically
RUN --mount=type=cache,id=maven-repo-v1,target=/root/.m2/repository,sharing=locked \
    mkdir -p /out && \
    cp /root/.m2/repository/fr/bluechipit/dvdtheque/commons/dvdtheque-commons/*/*.jar /out/ || \
    cp /workspace/dvdtheque-commons/target/dvdtheque-commons-*.jar /out/


FROM eclipse-temurin:25-jdk AS service-build
WORKDIR /workspace

COPY dvdtheque-service/mvnw dvdtheque-service/mvnw
COPY dvdtheque-service/.mvn dvdtheque-service/.mvn
COPY dvdtheque-service/pom.xml dvdtheque-service/pom.xml
COPY dvdtheque-service/src dvdtheque-service/src

# Seed the local repo cache with the dvdtheque-commons artifact built in the prior stage
COPY --from=commons-build /out/ /tmp/commons-artifacts/

RUN --mount=type=cache,id=maven-repo-v1,target=/root/.m2/repository,sharing=locked \
    --mount=type=secret,id=maven_settings,required=true \
    set -euo pipefail; \
    REPO_DIR="/root/.m2/repository"; \
    mkdir -p "${REPO_DIR}"; \
    chmod +x dvdtheque-service/mvnw; \
    JAR_FILE="$(find /tmp/commons-artifacts -maxdepth 1 -name 'dvdtheque-commons-*.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar' | head -n 1)"; \
    test -n "${JAR_FILE}"; \
    ../dvdtheque-service/mvnw install:install-file \
      -B \
      -ntp \
      -s /run/secrets/maven_settings \
      -Dmaven.repo.local="${REPO_DIR}" \
      -Dfile="${JAR_FILE}" \
      -DpomFile=/workspace/dvdtheque-commons/pom.xml 2>/dev/null || true; \
    ( \
      cd dvdtheque-service && \
      ./mvnw package \
        -B \
        -ntp \
        -e \
        -s /run/secrets/maven_settings \
        -Dmaven.repo.local="${REPO_DIR}" \
        -DskipTests \
    )


FROM eclipse-temurin:25-jre AS runtime
WORKDIR /app

# Create a non-root user for runtime execution
RUN addgroup --system app && adduser --system --ingroup app app

COPY --from=service-build /workspace/dvdtheque-service/target/*.jar /app/app.jar

USER app
EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]