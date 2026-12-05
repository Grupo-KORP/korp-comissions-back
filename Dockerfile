FROM maven:3.10.2-eclipse-temurin-21-resolute AS build

WORKDIR /workspace

COPY pom.xml ./
COPY src ./src

RUN mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-resolute

WORKDIR /app

COPY --from=build --chown=10001:10001 /workspace/target/korp-app.jar /app/app.jar

USER 10001:10001

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
