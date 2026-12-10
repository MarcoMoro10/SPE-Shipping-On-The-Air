plugins {
    id("java-conventions")
}

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(platform(libs.cucumber.bom))
    testImplementation(libs.vertx.core)
    testImplementation(libs.vertx.web.client)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.platform.suite)
    testImplementation(libs.cucumber.java)
    testImplementation(libs.cucumber.junit.platform.engine)
    testImplementation(libs.assertj.core)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    enabled = false
}

tasks.register<Test>("e2eTest") {
    description = "Runs the system tests against the docker compose stack."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    outputs.upToDateWhen { false }
    // Setup builds the images from these jars when no stack is running
    dependsOn(":account-service:shadowJar", ":session-service:shadowJar", ":delivery-service:shadowJar", ":api-gateway:shadowJar")
}
