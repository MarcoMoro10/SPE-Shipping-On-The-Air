rootProject.name = "spe-shipping-on-the-air"

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

include(
    "commons",
    "account-service",
    "session-service",
    "delivery-service",
    "api-gateway",
    "system-end-to-end",
)
