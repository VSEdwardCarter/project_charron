FROM eclipse-temurin:21-jdk AS build

WORKDIR /build

COPY apps/api/ ./

RUN chmod +x gradlew && \
    ./gradlew bootJar --no-daemon

FROM eclipse-temurin:21-jre

WORKDIR /app

RUN groupadd --system charron && \
    useradd --system --gid charron charron

COPY --from=build \
    /build/build/libs/*.jar \
    /app/charron-api.jar

USER charron

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60"

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/charron-api.jar"]
