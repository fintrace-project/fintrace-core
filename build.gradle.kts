import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    val kotlinVersion = "2.4.21"

    kotlin("jvm") version kotlinVersion
    kotlin("plugin.spring") version kotlinVersion
    // MapStruct is an annotation processor with no KSP implementation, so kapt is the only route.
    kotlin("kapt") version kotlinVersion
    id("org.springframework.boot") version "4.2.1"
    id("io.spring.dependency-management") version "1.1.7"
    id("com.diffplug.spotless") version "8.12.0"
    jacoco
}

group = "com.github.melancholic"

val mapstructVersion = "1.6.3"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-data-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.1.0")
    implementation("org.springframework.boot:spring-boot-starter-cache")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-aspectj")
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("com.github.ben-manes.caffeine:caffeine:3.3.1")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("io.github.oshai:kotlin-logging-jvm:8.0.4")
    implementation("tools.jackson.module:jackson-module-kotlin")
    // UUIDv7 — the JDK has no v7 factory, and ids must be generated here rather than by the database so that a full rebuild reproduces them exactly.
    implementation("com.fasterxml.uuid:java-uuid-generator:5.2.0")
    implementation("org.mapstruct:mapstruct:$mapstructVersion")
    kapt("org.mapstruct:mapstruct-processor:$mapstructVersion")
    runtimeOnly("org.postgresql:postgresql")
    testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
    testImplementation("org.springframework.boot:spring-boot-starter-jdbc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
    }
}

kapt {
    arguments {
        arg("mapstruct.defaultComponentModel", "spring")
        arg("mapstruct.unmappedTargetPolicy", "ERROR")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// The explicit path makes .editorconfig a task input: otherwise a daemon keeps formatting by stale rules.
spotless {
    kotlin {
        target("src/**/*.kt")
        ktlint("1.8.0").setEditorConfigPath(file(".editorconfig"))
    }
    kotlinGradle {
        target("*.gradle.kts")
        ktlint("1.8.0").setEditorConfigPath(file(".editorconfig"))
    }
}

// A local build formats, so what gets committed is formatted; CI only checks,
// or unformatted code would pass.
if (System.getenv("CI") == null) {
    tasks.withType<KotlinCompile>().configureEach {
        dependsOn(tasks.spotlessApply)
    }
}

// openapi.json is committed so contract changes reach review as a diff, and rewritten by every build;
// CI fails when the build leaves it different from the committed copy.
val generateOpenApi by tasks.registering(JavaExec::class) {
    description = "Writes fintrace-core's served OpenAPI spec to openapi.json."
    group = "build"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.github.melancholic.fintrace.core.OpenApiSpecWriterKt"
    args(file("openapi.json").path)
    outputs.file("openapi.json")
}

tasks.build {
    dependsOn(generateOpenApi)
}

// Named because the test sources hold a second main, OpenApiSpecWriter's.
tasks.bootTestRun {
    mainClass = "com.github.melancholic.fintrace.core.TestFintraceCoreApplicationKt"
}

tasks.jar {
    enabled = false
}

jacoco {
    toolVersion = "0.8.13"
}

tasks.test {
    finalizedBy(tasks.jacocoTestReport)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required = true
        html.required = true
    }
    classDirectories.setFrom(
        files(
            classDirectories.files.map {
                // kapt generates MapStruct implementations; they are not code we wrote.
                fileTree(it) { exclude("**/*MapperImpl*") }
            },
        ),
    )
}
