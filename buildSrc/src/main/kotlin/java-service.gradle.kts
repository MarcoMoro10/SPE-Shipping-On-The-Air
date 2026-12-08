plugins {
    application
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
    useJUnitPlatform()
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
