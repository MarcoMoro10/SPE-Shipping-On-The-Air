plugins {
    base
}

val poetryInstall = tasks.register<Exec>("poetryInstall") {
    description = "Installs the dependencies in .venv with Poetry."
    commandLine("poetry", "install", "--no-interaction")
    inputs.files("pyproject.toml", "poetry.lock")
    outputs.file(".venv/pyvenv.cfg")
}

val generateApiModels = tasks.register<Exec>("generateApiModels") {
    description = "Generates the pydantic models of the API from the OpenAPI spec."
    dependsOn(poetryInstall)
    commandLine("poetry", "run", "datamodel-codegen")
    inputs.files("doc/session-service-openapi.yaml", "pyproject.toml")
    outputs.file("src/session_service/infrastructure/api_models.py")
}

fun poetryCheck(name: String, vararg command: String) = tasks.register<Exec>(name) {
    description = "Runs ${command.joinToString(" ")}."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    dependsOn(generateApiModels)
    commandLine("poetry", "run", *command)
}

val pythonChecks = listOf(
    poetryCheck("ruff", "ruff", "check"),
    poetryCheck("ruffFormat", "ruff", "format", "--check"),
    poetryCheck("mypy", "mypy"),
    poetryCheck("lintImports", "lint-imports"),
    poetryCheck("test", "pytest"),
)

tasks.check {
    dependsOn(pythonChecks)
}
