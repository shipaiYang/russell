plugins {
    java
    id("org.jetbrains.intellij.platform")
}

group = "com.russell"
version = "0.1.0"

dependencies {
    intellijPlatform {
        intellijIdeaCommunity("2024.1.7")
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(17)
    }
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release = 17
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "241"
        }
    }
}
