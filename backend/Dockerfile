FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app

COPY pom.xml .
COPY contracts/pom.xml ./contracts/
COPY delivery-simulator/pom.xml ./delivery-simulator/
COPY tracking-service/pom.xml ./tracking-service/
COPY dashboard-api/pom.xml ./dashboard-api/
COPY contracts/src ./contracts/src
ARG SERVICE
COPY ${SERVICE}/src ./${SERVICE}/src
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    mvn -B -ntp -pl "${SERVICE}" -am package -DskipTests \
    && cp "${SERVICE}"/target/*.jar /app/app.jar

FROM eclipse-temurin:21-jre
WORKDIR /app

COPY --from=build /app/app.jar app.jar

ENTRYPOINT ["java", "-jar", "app.jar"]
