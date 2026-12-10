plugins {
    kotlin("jvm") version "2.3.20"
    kotlin("plugin.spring") version "2.3.20"
    id("org.springframework.boot") version "4.1.0"
    id("io.spring.dependency-management") version "1.1.7"
    // Same version as the jOOQ runtime that Spring Boot manages.
    id("org.jooq.jooq-codegen-gradle") version "3.21.5"
}

group = "it.pieper"
version = "0.1.0"

repositories {
    mavenCentral()
    // LogLib, the library shared with MediaLog. GitHub Packages wants a token with read:packages even
    // to read: gpr.user and gpr.key in ~/.gradle/gradle.properties, or GPR_USER and GPR_KEY.
    maven {
        url = uri("https://maven.pkg.github.com/up-87/LogLib")
        credentials {
            username = System.getenv("GPR_USER") ?: project.findProperty("gpr.user") as String?
            password = System.getenv("GPR_KEY") ?: project.findProperty("gpr.key") as String?
        }
        content { includeGroup("it.pieper") }
    }
}

dependencies {
    implementation("it.pieper:loglib-jvm:0.10.0")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    // Lets request bodies omit fields that have Kotlin default values.
    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-jooq")
    implementation("org.springframework.security:spring-security-oauth2-jose")
    implementation("org.springframework.security:spring-security-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-core")
    implementation("org.springframework.boot:spring-boot-starter-mail")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")
    jooqCodegen("org.jooq:jooq-meta-extensions:3.21.5")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-jackson-test")
    testImplementation("org.springframework.security:spring-security-test")
    // Tests run against the same PostgreSQL as production, started by Testcontainers.
    testRuntimeOnly("org.testcontainers:testcontainers-postgresql")
    testImplementation("io.kotest:kotest-runner-junit5:5.9.1")
    testImplementation("io.kotest:kotest-assertions-core:5.9.1")
    testImplementation("io.kotest.extensions:kotest-extensions-spring:1.3.0")
}

val migrations = layout.projectDirectory.dir("src/main/resources/db/migration")
val generatedJooq = layout.buildDirectory.dir("generated-sources/jooq")

// Table and column classes for type-safe queries, generated from the Flyway migrations without a
// database: jOOQ parses the scripts itself. A changed schema therefore breaks the build, not a query.
jooq {
    configuration {
        generator {
            name = "org.jooq.codegen.KotlinGenerator"
            database {
                name = "org.jooq.meta.extensions.ddl.DDLDatabase"
                properties {
                    property {
                        key = "scripts"
                        value = migrations.asFile.path + "/*.sql"
                    }
                    property {
                        key = "sort"
                        value = "flyway"
                    }
                    property {
                        key = "defaultNameCase"
                        value = "lower"
                    }
                    // Seed data between [jooq ignore start] and [jooq ignore stop] is for PostgreSQL only.
                    property {
                        key = "parseIgnoreComments"
                        value = "true"
                    }
                }
                // Columns holding enum names are read and written as the Kotlin enums.
                forcedTypes {
                    mapOf(
                        "it.pieper.loglib.peer.Gender" to """.*\.gender""",
                        "it.pieper.moneylog.auth.persistence.Role" to """users\.role""",
                        "it.pieper.moneylog.auth.persistence.VerificationPurpose" to """email_verifications\.purpose""",
                        "it.pieper.moneylog.money.MoneyKind" to """(categories|recurrences|entries)\.kind""",
                        "it.pieper.moneylog.money.PayeeKind" to """payees\.kind""",
                        "it.pieper.moneylog.money.Payment" to """(recurrences|entries)\.payment|money_settings\.default_payment""",
                        "it.pieper.moneylog.money.RepeatInterval" to """recurrences\.repeat_interval""",
                        "it.pieper.loglib.federation.LinkStatus" to """account_links\.status""",
                    ).forEach { (enumType, columns) ->
                        forcedType {
                            userType = enumType
                            isEnumConverter = true
                            includeExpression = columns
                        }
                    }
                    // The DDL parser reads JSONB as JSON.
                    forcedType {
                        name = "JSONB"
                        includeExpression = """installation_settings\.value|peer_outbox\.data|account_links\.field_versions"""
                    }
                }
            }
            generate {
                // Joins are written out; the foreign keys have no names to derive join paths from.
                isImplicitJoinPathsToMany = false
                isImplicitJoinPathsManyToMany = false
                isKotlinNotNullPojoAttributes = true
                isKotlinNotNullRecordAttributes = true
                isKotlinNotNullInterfaceAttributes = true
            }
            target {
                packageName = "it.pieper.moneylog.jooq"
                directory = generatedJooq.get().asFile.path
            }
        }
    }
}

tasks.named("jooqCodegen") {
    inputs.dir(migrations)
    outputs.dir(generatedJooq)
}

kotlin {
    sourceSets.main {
        kotlin.srcDir(tasks.named("jooqCodegen"))
    }
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
    jvmToolchain(25)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("kotest.framework.classpath.scanning.autoscan.disable", "true")
}

// The version is written to META-INF/build-info.properties, where MoneyLogVersion reads it. Without
// the build time the file only changes with the version, so builds stay cacheable.
springBoot {
    buildInfo {
        excludes.set(setOf("time"))
    }
}

// One runnable jar under a fixed name, so the Dockerfile copies exactly it; the plain jar is not needed.
tasks.bootJar {
    archiveFileName.set("moneylog.jar")
}

tasks.jar {
    enabled = false
}

// The pages' texts and flags are the frontend's, one folder a language; the backend brings them as
// i18n/ui.<language>.json, i18n/translationAdmin.<language>.json, i18n/termsAcceptance.<language>.json, i18n/help.<language>.md and i18n/flag.<language>.svg, to lay them into the translations folder and
// serve them with what was changed there. The Docker build copies the folder to the same place. The legal notice and the
// terms are LogLib's, the same in every Log app, and come with it as i18n/{legal,terms}.<language>.md.
val frontendLanguages = layout.projectDirectory.dir("../frontend/src/i18n")
tasks.processResources {
    inputs.dir(frontendLanguages)
    from(frontendLanguages) {
        include("*/messages.json", "*/translationAdmin.json", "*/termsAcceptance.json", "*/money.json", "*/flag.svg", "*/help.md")
        eachFile {
            val language = file.parentFile.name
            path = when (name) {
                "messages.json" -> "i18n/ui.$language.json"
                "translationAdmin.json" -> "i18n/translationAdmin.$language.json"
                "termsAcceptance.json" -> "i18n/termsAcceptance.$language.json"
                "money.json" -> "i18n/money.$language.json"
                "help.md" -> "i18n/help.$language.md"
                else -> "i18n/flag.$language.svg"
            }
        }
        includeEmptyDirs = false
    }
}
