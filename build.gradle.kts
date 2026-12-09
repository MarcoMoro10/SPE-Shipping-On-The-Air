plugins {
    alias(libs.plugins.gitSemVer)
    `jacoco-report-aggregation`
}

gitSemVer {
    versionPrefix = "v"
}

jacoco {
    toolVersion = "0.8.16"
}

dependencies {
    listOf("account-service", "session-service", "delivery-service", "api-gateway")
        .forEach { jacocoAggregation(project(":$it")) }
}

reporting {
    reports {
        register<JacocoCoverageReport>("testCodeCoverageReport") {
            testSuiteName = "test"
            reportTask {
                reports.xml.required = true
            }
        }
    }
}
