# Build stage
FROM docker.io/library/ibm-semeru-runtimes:open-25-jdk AS builder
USER root
WORKDIR /build

COPY gradlew .
COPY gradle gradle
COPY build.gradle.kts .
COPY settings.gradle.kts .
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon

COPY src src
RUN ./gradlew bootJar --no-daemon -x test

# Run stage
FROM docker.io/library/ibm-semeru-runtimes:open-25-jre AS runner
WORKDIR /deployments

USER 185

COPY --from=builder --chown=185:root /build/build/libs/*-SNAPSHOT.jar app.jar

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/5554 && printf "GET /health HTTP/1.0\r\n\r\n" >&3 && head -n1 <&3 | grep -q " 200 "' || exit 1

ENTRYPOINT ["java", "-jar", "app.jar"]
