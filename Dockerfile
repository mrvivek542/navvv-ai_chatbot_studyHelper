# Multi-stage build for StudyMind AI (Java 21 + Spring Boot 3)
FROM maven:3.9.9-eclipse-temurin-21 AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn dependency:go-offline -B
COPY src ./src
RUN mvn clean package -DskipTests -B

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S studymind && adduser -S studymind -G studymind
COPY --from=builder /build/target/*.jar app.jar
RUN mkdir -p /app/storage/documents && chown -R studymind:studymind /app
USER studymind
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
