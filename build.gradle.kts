import java.util.Properties

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

// Machine-specific settings live in the untracked local.properties. When it names a buildRoot,
// every module builds there (for example D:/builds/led-badge) instead of inside the checkout.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
extra["localProperties"] = localProperties

localProperties.getProperty("buildRoot")?.let { buildRoot ->
    val checkout = rootProject.projectDir.name
    allprojects {
        layout.buildDirectory.set(file("$buildRoot/$checkout/${project.name}"))
    }
}
