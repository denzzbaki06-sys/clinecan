FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /build
COPY . .
RUN --mount=type=cache,id=clinecan-maven,target=/root/.m2 ./mvnw -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY --from=build /build/target/*.jar app.jar
ENV SERVER_ADDRESS=0.0.0.0 \
    SERVER_TOMCAT_THREADS_MAX=32 \
    JAVA_TOOL_OPTIONS="-Xms64m -Xmx256m -XX:+UseSerialGC -XX:ActiveProcessorCount=1 -Xss512k"
USER 10001:10001
ENTRYPOINT ["java", "-jar", "app.jar"]
