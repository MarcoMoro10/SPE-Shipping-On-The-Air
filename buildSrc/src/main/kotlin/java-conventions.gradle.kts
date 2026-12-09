plugins {
    java
    checkstyle
    pmd
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencyLocking {
    lockAllConfigurations()
}

checkstyle {
    toolVersion = "14.5.0"
}

pmd {
    toolVersion = "7.30.0"
    ruleSets = emptyList()
    ruleSetFiles = files(layout.settingsDirectory.file("config/pmd/ruleset.xml"))
    isConsoleOutput = true
}
