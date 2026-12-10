FROM eclipse-temurin:25-jre
ENV TZ="Europe/Rome"
RUN useradd --system app
WORKDIR /project
COPY session-service/build/libs/session-service.jar .
USER app
EXPOSE 9001
CMD ["java", "-jar", "session-service.jar"]
