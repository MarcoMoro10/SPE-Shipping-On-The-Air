FROM eclipse-temurin:25-jre
ENV TZ="Europe/Rome"
RUN useradd --system app
WORKDIR /project
RUN mkdir data && chown app data
COPY delivery-service/build/libs/delivery-service.jar .
USER app
EXPOSE 9002 9003 9400
CMD ["java", "-jar", "delivery-service.jar"]
