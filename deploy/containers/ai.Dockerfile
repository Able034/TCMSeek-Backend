FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY . .
RUN mvn -f tcmseek-ai-service/pom.xml package -DskipTests

FROM eclipse-temurin:17-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /src/tcmseek-ai-service/target/*.jar /app/app.jar
EXPOSE 8078
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
