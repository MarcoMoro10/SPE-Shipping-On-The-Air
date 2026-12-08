plugins {
    id("java-service")
}

application {
    mainClass = "it.unibo.sap.session.infrastructure.SessionServiceMain"
}

dependencies {
    implementation(libs.bundles.vertx.web)
    implementation(libs.jackson.databind)
}
