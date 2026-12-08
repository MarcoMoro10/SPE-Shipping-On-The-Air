plugins {
    id("java-service")
}

application {
    mainClass = "it.unibo.sap.gateway.infrastructure.APIGatewayMain"
}

dependencies {
    implementation(libs.bundles.vertx.web)
    implementation(libs.vertx.kafka.client)
    implementation(libs.jackson.databind)
    implementation(libs.bundles.prometheus)
}
