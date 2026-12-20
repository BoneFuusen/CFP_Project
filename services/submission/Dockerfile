FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src/main/java src/main/java
COPY src/main/resources/application.properties src/main/resources/
COPY src/main/resources/db/migration src/main/resources/db/migration
COPY src/main/resources/db/submission src/main/resources/db/submission
COPY services/submission services/submission
COPY src/test/java/cfp/PolicyTest.java src/test/java/cfp/
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -B package
FROM eclipse-temurin:21-jre-alpine
COPY --from=build /app/target/platform-1.0.jar /app.jar
ENTRYPOINT ["java","-Xmx220m","-jar","/app.jar"]
