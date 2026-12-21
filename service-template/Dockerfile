# syntax=docker/dockerfile:1

# --- Etapa de construcción ---
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
# unzip: sin él, mvnw descarga el .tar.gz y falla la verificación del SHA-256 (fijado para el .zip)
RUN apt-get update \
 && apt-get install -y --no-install-recommends unzip \
 && rm -rf /var/lib/apt/lists/*
# Maven Wrapper: misma versión de Maven que en desarrollo y CI (.mvn/wrapper/maven-wrapper.properties)
COPY mvnw .
COPY .mvn .mvn
RUN chmod +x mvnw
COPY pom.xml .
COPY service-template-domain/pom.xml service-template-domain/
COPY service-template-application/pom.xml service-template-application/
COPY service-template-infrastructure/pom.xml service-template-infrastructure/
COPY service-template-api/pom.xml service-template-api/
COPY service-template-bootstrap/pom.xml service-template-bootstrap/
COPY service-template-contract-tests/pom.xml service-template-contract-tests/
RUN ./mvnw -q -B dependency:go-offline -pl service-template-bootstrap -am
COPY . .
RUN ./mvnw -q -B package -pl service-template-bootstrap -am -DskipTests

# --- Etapa de ejecución (usuario sin privilegios) ---
FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app app
WORKDIR /app
COPY --from=build /workspace/service-template-bootstrap/target/service-template-bootstrap-*-exec.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
