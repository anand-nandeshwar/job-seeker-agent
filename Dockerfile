# The jar is the same for every kind of computer, so it is built once, on the machine doing the build.
FROM --platform=$BUILDPLATFORM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY src src
RUN mvn -q -B package -DskipTests

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 agent && mkdir -p /app/data && chown agent /app/data
WORKDIR /app
COPY --from=build /src/target/job-seeker-agent.jar app.jar
USER agent
ENV SERVER_ADDRESS=0.0.0.0 AGENT_DATA_DIR=/app/data
EXPOSE 8080
# Where a free model running on the host computer is found from inside the container.
ENV OLLAMA_URL=http://host.docker.internal:11434
ENTRYPOINT ["java", "-jar", "app.jar"]
