plugins {
    kotlin("multiplatform")
}

// Both platform adapters consume the JVM artifact. The domain implementation lives in commonMain.
kotlin {
    jvm {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
