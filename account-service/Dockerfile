FROM gradle:9.9.3-jdk25 AS build
WORKDIR /src
COPY . .
RUN gradle :account-service:shadowJar --no-daemon

FROM eclipse-temurin:25-jre
ENV TZ="Europe/Rome"
RUN useradd --system app
WORKDIR /project
RUN mkdir data && chown app data
COPY --from=build /src/account-service/build/libs/account-service.jar .
USER app
EXPOSE 9000
CMD ["java", "-jar", "account-service.jar"]
