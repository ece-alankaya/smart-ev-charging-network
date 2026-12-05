FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /build

COPY mvnw pom.xml ./
COPY .mvn/ .mvn/
COPY src/ src/

# Windows checkouts can supply CRLF and omit the executable bit.
RUN sed -i 's/\r$//' mvnw .mvn/wrapper/maven-wrapper.properties \
    && chmod +x mvnw \
    && ./mvnw -B -ntp -DskipTests package \
    && set -- target/*.jar \
    && test "$#" -eq 1 \
    && test -f "$1" \
    && cp "$1" /reservation-service.jar

FROM eclipse-temurin:21-jre-jammy AS runtime
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 reservation \
    && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin reservation

WORKDIR /app
COPY --from=build /reservation-service.jar ./app.jar
USER 10001:10001

EXPOSE 8082
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl --fail --silent --show-error --max-time 4 "http://127.0.0.1:${SERVER_PORT:-8082}/actuator/health" || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
