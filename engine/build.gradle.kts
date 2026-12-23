import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api(libs.serialization.json)
    testImplementation(libs.kotlin.test)
    testRuntimeOnly(libs.junit.launcher)
}

// Carries the boards inside the app.
tasks.processResources {
    from(rootProject.file("boards")) {
        include("*.json")
        exclude("board.schema.json")
        into("boards")
    }
}

tasks.test {
    useJUnitPlatform()
    inputs.dir(rootProject.file("boards"))
    systemProperty("boards", rootProject.file("boards").path)
}
