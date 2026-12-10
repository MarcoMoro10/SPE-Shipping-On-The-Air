FROM eclipse-temurin:25-jre
ENV TZ="Europe/Rome"
RUN useradd --system app
WORKDIR /project
RUN mkdir data && chown app data
COPY account-service/build/libs/account-service.jar .
USER app
EXPOSE 9000
CMD ["java", "-jar", "account-service.jar"]
