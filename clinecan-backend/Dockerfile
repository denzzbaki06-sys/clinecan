FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
COPY src/main ./src/main
RUN mvn -B -ntp -Dmaven.test.skip=true package && cp target/backend-*.jar /app.jar

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY --from=build --chmod=0444 /app.jar /app/backend.jar
USER 10001:10001
ENV PORT=10000
EXPOSE 10000
ENTRYPOINT ["java","-XX:MaxRAMPercentage=55","-XX:+UseSerialGC","-XX:ActiveProcessorCount=2","-jar","/app/backend.jar","--server.address=0.0.0.0","--clinecan.access.mode=public","--clinecan.sandbox.enabled=false","--clinecan.llm.api-key=","--server.tomcat.threads.max=24"]
