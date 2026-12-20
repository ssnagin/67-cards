plugins {
    jacoco
    id("java")
    id("org.springframework.boot") version "4.1.1"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "org.ssnagin"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    // JUnit
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    // Spring boot
    implementation("org.springframework.boot:spring-boot-starter")
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("software.amazon.awssdk:s3:2.31.66")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")

    // Spring Security
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    // Redis
    implementation("org.redisson:redisson:4.7.0")
    
    // Swagger
    // implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.1.1")

    //Lombok
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    //mongoDb
    implementation("org.springframework.boot:spring-boot-starter-data-mongodb")

 //   JPA (postgres)
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    // Validation (RegisterRequest/LoginRequest)
    implementation("org.springframework.boot:spring-boot-starter-validation")

    //Tests
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.springframework.boot:spring-boot-starter-test")

}

tasks.test {
    useJUnitPlatform()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

tasks.bootJar {
    archiveFileName = "app.jar"
}

tasks.jar {
    enabled = false
}

// Run the account contract separately so failed acceptance tests still produce a report.
jacoco {
    toolVersion = "0.8.14"
}

val authTest = tasks.register<Test>("authTest") {
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform()
    filter {
        includeTestsMatching("com.cards.modules.accounts.auth.AuthService*Test")
        includeTestsMatching("com.cards.modules.accounts.auth.RegistrationHttpTest")
    }
    finalizedBy("authCoverage")
}

val authClasses = sourceSets["main"].output.classesDirs.asFileTree.matching {
    include("com/cards/modules/accounts/auth/AuthService.class",
            "com/cards/modules/accounts/auth/CustomUserDetailsService.class")
}

tasks.register<JacocoReport>("authCoverage") {
    executionData(authTest.get())
    classDirectories.setFrom(authClasses)
    sourceDirectories.setFrom(sourceSets["main"].allJava.srcDirs)
    reports {
        html.required.set(true)
        xml.required.set(true)
    }
}

tasks.register<JacocoCoverageVerification>("verifyAuthCoverage") {
    dependsOn(authTest)
    executionData(authTest.get())
    classDirectories.setFrom(authClasses)
    violationRules {
        rule {
            listOf("LINE", "BRANCH").forEach { metric ->
                limit {
                    counter = metric
                    minimum = "1.00".toBigDecimal()
                }
            }
        }
    }
}
