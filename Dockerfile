# Base images are pinned by digest; Dependabot proposes updates.
# Stage 1: Build Java application
FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build

WORKDIR /app

# Dependencies first, so editing src/ does not download them again.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests package

# Stage 2: Run Spring Boot
FROM eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b

WORKDIR /app

# Run without root privileges.
RUN groupadd --system app && useradd --system --gid app --no-create-home app \
    && mkdir -p /var/log/busbooking && chown app:app /var/log/busbooking

COPY --from=build /app/target/*.jar app.jar

# Logs and JVM-clock timestamps (@CreationTimestamp) in Vietnam time.
ENV TZ=Asia/Ho_Chi_Minh \
    SECURITY_AUDIT_LOG_DIR=/var/log/busbooking

USER app

EXPOSE 8085

# Size the heap from the container memory limit instead of the JVM's 25% default.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
