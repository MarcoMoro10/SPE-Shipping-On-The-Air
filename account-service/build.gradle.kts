plugins {
    id("java-service")
}

application {
    mainClass = "it.unibo.sap.account.infrastructure.AccountServiceMain"
}

dependencies {
    implementation(libs.bundles.vertx.web)
    implementation(libs.jackson.databind)
}
