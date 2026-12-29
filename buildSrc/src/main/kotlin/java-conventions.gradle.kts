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
    toolVersion = "14.6.0"
}

pmd {
    toolVersion = "7.31.0"
    ruleSets = emptyList()
    ruleSetFiles = files(layout.settingsDirectory.file("config/pmd/ruleset.xml"))
    isConsoleOutput = true
}
