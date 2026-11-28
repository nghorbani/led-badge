import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Plain Kotlin/JVM: the badge protocol, rendering and their golden tests. No Android code may
// live here; an android.* import does not compile in this module.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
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
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

tasks.test {
    systemProperty("fixtures.dir", rootProject.file("fixtures").absolutePath)
}
