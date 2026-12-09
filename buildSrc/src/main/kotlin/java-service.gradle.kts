plugins {
    application
    jacoco
    id("com.gradleup.shadow")
}

version = rootProject.version

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

val libs = the<VersionCatalogsExtension>().named("libs")

dependencies {
    testImplementation(platform(libs.findLibrary("junit-bom").get()))
    testImplementation(platform(libs.findLibrary("cucumber-bom").get()))
    listOf(
        "junit-jupiter",
        "junit-platform-suite",
        "cucumber-java",
        "cucumber-junit-platform-engine",
        "vertx-junit5",
        "archunit-junit5",
    ).forEach { testImplementation(libs.findLibrary(it).get()) }
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
}

dependencyLocking {
    lockAllConfigurations()
}

tasks.test {
    useJUnitPlatform {
        excludeTags("integration")
    }
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
}

val integrationTest = tasks.register<Test>("integrationTest") {
    description = "Runs the tests tagged integration (they need Docker)."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("integration")
        // the Cucumber suites are component tests: filtered by tag they find no scenario and fail
        excludeEngines("junit-platform-suite")
    }
    failOnNoDiscoveredTests = false
    shouldRunAfter(tasks.test)
}

tasks.check {
    dependsOn(integrationTest)
}

jacoco {
    toolVersion = "0.8.16"
}

// the aggregated report reads the coverage of the test suite: add the integration tests, which share its source set
configurations.named("coverageDataElementsForTest") {
    outgoing.artifact(layout.buildDirectory.file("jacoco/integrationTest.exec")) {
        builtBy(integrationTest)
    }
}

// without a classifier the thin jar would get the fat jar's name while the version is unspecified
tasks.jar {
    archiveClassifier = "plain"
}

tasks.shadowJar {
    archiveFileName = "${project.name}.jar"
    // Vert.x discovers its components through META-INF/services: merge them instead of dropping duplicates
    mergeServiceFiles()
    filesMatching("META-INF/services/**") {
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
    }
}
