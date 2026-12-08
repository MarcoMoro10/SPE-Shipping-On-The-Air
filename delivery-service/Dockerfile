FROM gradle:9.9.3-jdk25 AS build
WORKDIR /src
COPY . .
RUN gradle :delivery-service:shadowJar --no-daemon

FROM eclipse-temurin:25-jre
ENV TZ="Europe/Rome"
RUN useradd --system app
WORKDIR /project
RUN mkdir data && chown app data
COPY --from=build /src/delivery-service/build/libs/delivery-service.jar .
USER app
EXPOSE 9002 9003 9400
CMD ["java", "-jar", "delivery-service.jar"]
