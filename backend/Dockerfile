# The Workix API as a container image.
#   docker build -t workix-backend backend
#
# Tests are not run here: the pipeline runs them before it builds the image.
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /build
# Libraries first, so a change in the code does not download them again.
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -ntp dependency:go-offline
COPY src src
RUN ./mvnw -B -ntp package -DskipTests \
    && cp target/workix-backend-*.jar app.jar \
    && java -Djarmode=tools -jar app.jar extract --layers --destination extracted

FROM eclipse-temurin:21-jre-alpine
# Security fixes that came out after the base image was built.
RUN apk upgrade --no-cache \
    && addgroup -S workix && adduser -S -G workix workix
WORKDIR /app
# One layer each, from what changes least to what changes most.
COPY --from=build /build/extracted/dependencies/ ./
COPY --from=build /build/extracted/spring-boot-loader/ ./
COPY --from=build /build/extracted/snapshot-dependencies/ ./
COPY --from=build /build/extracted/application/ ./
USER workix
# Logs as JSON lines, for the tools that collect them.
ENV LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
# 8080 is the API. 9001 is health and metrics: never publish it.
EXPOSE 8080 9001
HEALTHCHECK --interval=10s --timeout=5s --start-period=120s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1:9001/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
