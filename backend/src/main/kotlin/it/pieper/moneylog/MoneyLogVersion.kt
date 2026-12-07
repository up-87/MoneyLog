package it.pieper.moneylog

import java.util.Properties

/** The version of this build, from `build.gradle.kts`; "dev" when run without the Gradle build info. */
object MoneyLogVersion {
    val current: String = MoneyLogVersion::class.java.getResourceAsStream("/META-INF/build-info.properties")
        ?.use { stream -> Properties().apply { load(stream) }.getProperty("build.version") }
        ?.takeIf(String::isNotBlank)
        ?: "dev"
}
