plugins {
    id("java-service")
}

application {
    mainClass = "it.unibo.sap.account.infrastructure.AccountServiceMain"
}

dependencies {
    implementation(project(":commons"))
    implementation(libs.bundles.vertx.web)
    implementation(libs.jackson.databind)
}
