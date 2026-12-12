FROM maven:3-eclipse-temurin-17-noble@sha256:fe043407399708bcb3bc101386ac97914992634906f85a819926f2862dd436b9 AS build
WORKDIR /src
COPY softwareCup_backend/multi-agent-backend/pom.xml ./pom.xml
COPY softwareCup_backend/multi-agent-backend/src/main ./src/main
RUN mvn -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:17-jre-alpine@sha256:2b4113ae80e31f103b284dd3bc3e008add670cf8555417b5b289fa1128f2f0a3
WORKDIR /app
RUN addgroup -S agent && adduser -S -G agent agent \
    && mkdir -p /app/uploads-local && chown agent:agent /app/uploads-local
COPY --from=build /src/target/multi-agent-backend-0.0.1-SNAPSHOT.jar /app/agent.jar
USER agent
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/agent.jar"]
