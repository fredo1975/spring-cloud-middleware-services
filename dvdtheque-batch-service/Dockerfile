# syntax=docker/dockerfile:1
FROM eclipse-temurin:25-jdk as deps
WORKDIR /build

# 1. Préparation des Commons (Installation dans le repo local)
COPY dvdtheque-commons/ dvdtheque-commons/
COPY dvdtheque-batch-service/mvnw dvdtheque-batch-service/mvnw
COPY dvdtheque-batch-service/.mvn/ dvdtheque-batch-service/.mvn/

RUN chmod +x dvdtheque-batch-service/mvnw && \
    cd dvdtheque-commons && \
    ../dvdtheque-batch-service/mvnw install -DskipTests

# 2. Préparation du Service (Download des dépendances)
COPY dvdtheque-batch-service/pom.xml dvdtheque-batch-service/pom.xml

# 3. ÉTAPE CRUCIALE : On compile et on installe les commons
# dans le repository local du conteneur (/root/.m2)
RUN --mount=type=cache,target=/root/.m2 \
    cd dvdtheque-commons && \
    ../dvdtheque-batch-service/mvnw install -DskipTests
RUN --mount=type=cache,target=/root/.m2 \
    cd dvdtheque-batch-service && ./mvnw dependency:go-offline -DskipTests

################################################################################

FROM deps as package
WORKDIR /build

# On copie les sources du service
COPY dvdtheque-batch-service/src dvdtheque-batch-service/src

# COMPILATION ET RENOMMAGE SÉCURISÉ
RUN --mount=type=cache,target=/root/.m2 \
    cd dvdtheque-batch-service && \
    ./mvnw package -DskipTests && \
    # Utilisation de find pour trouver le bon JAR (l'exécutable) et le renommer proprement
    find target/ -maxdepth 1 -name "*.jar" \
        ! -name "*original*" ! -name "*javadoc*" ! -name "*sources*" \
        -exec cp {} target/app.jar \;

################################################################################

FROM package as extract
WORKDIR /build

# On pointe précisément sur le jar dans le sous-dossier
RUN java -Djarmode=tools -jar dvdtheque-batch-service/target/app.jar extract --layers dependencies,spring-boot-loader,snapshot-dependencies,application --destination target/extracted

################################################################################

HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 CMD curl -f http://localhost:8089/actuator/health || exit 1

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

USER appuser
WORKDIR /app

COPY --from=extract /build/target/extracted/dependencies/ ./
COPY --from=extract /build/target/extracted/spring-boot-loader/ ./
COPY --from=extract /build/target/extracted/snapshot-dependencies/ ./
COPY --from=extract /build/target/extracted/application/ ./

EXPOSE 8089

ENTRYPOINT ["sh", "-c", "java -Dspring.profiles.active=docker -Dspring.cloud.config.label=develop -agentlib:jdwp=transport=dt_socket,address=*:5009,server=y,suspend=n -Djava.security.egd=file:/dev/./urandom -jar app.jar"]
