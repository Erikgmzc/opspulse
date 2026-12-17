# Etapa 1: compilacion con Maven y Java 21
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /app

COPY pom.xml .
COPY src ./src
RUN mvn -B clean package -DskipTests

# Etapa 2: ejecucion ligera con usuario no-root
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN apk upgrade --no-cache \
    && addgroup -S opspulse \
    && adduser -S opspulse -G opspulse
COPY --from=build /app/target/opspulse-api.jar app.jar
RUN chown opspulse:opspulse app.jar
RUN apt-get update && apt-get upgrade -y --no-install-recommends && rm -rf /var/lib/apt/lists/*

USER opspulse:opspulse

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
