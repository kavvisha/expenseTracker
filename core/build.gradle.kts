import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin/JVM: parsing rules, XML streaming, the rebuild pipeline and every
// SQL query. No Android imports, so all of it is unit-tested on the JVM
// against real SQLite (sqlite-jdbc), the way the Expo app used node:sqlite.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")
}

tasks.test {
    systemProperty("demoBackup", rootProject.file("samples/demo-sms-backup.xml").absolutePath)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
