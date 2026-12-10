FROM eclipse-temurin:25-jre
ENV TZ="Europe/Rome"
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
RUN useradd --system app
WORKDIR /project
COPY api-gateway/build/libs/api-gateway.jar .
USER app
EXPOSE 8080 9401
CMD ["java", "-jar", "api-gateway.jar"]
