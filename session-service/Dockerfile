FROM gradle:9.9.3-jdk25 AS build
WORKDIR /src
COPY . .
RUN gradle :session-service:shadowJar --no-daemon

FROM eclipse-temurin:25-jre
ENV TZ="Europe/Rome"
RUN useradd --system app
WORKDIR /project
COPY --from=build /src/session-service/build/libs/session-service.jar .
USER app
EXPOSE 9001
CMD ["java", "-jar", "session-service.jar"]
