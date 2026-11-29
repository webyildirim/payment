# Build stage: compile and package with the same Maven and JDK as CI.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -ntp -q dependency:go-offline
COPY src src
RUN mvn -B -ntp -q package -DskipTests

# Run stage: only the JRE and the packaged application.
FROM eclipse-temurin:21.0.9_10-jre
WORKDIR /app
COPY --from=build /src/target/quarkus-app/ ./
# Do not run as root.
USER 1001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "quarkus-run.jar"]
