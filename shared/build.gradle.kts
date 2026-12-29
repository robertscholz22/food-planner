import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    androidLibrary {
        namespace = "io.github.robertscholz22.foodplanner.shared"
        compileSdk = 36
        minSdk = 30
        compilations.configureEach {
            compileTaskProvider.configure { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
        }
    }
    // Linked on macOS CI only. On Linux, commonMain is still type-checked as metadata.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
            if (buildType == NativeBuildType.RELEASE) {
                // Same workaround as MyHealth: these phases exhaust the 7 GB CI runner (KT-76047).
                freeCompilerArgs += listOf(
                    "-Xdisable-phases=DevirtualizationAnalysis,RemoveRedundantCallsToStaticInitializersPhase,Devirtualization",
                )
            }
        }
    }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.datetime)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            api(libs.room.runtime)
            api(libs.sqlite.bundled)
            api(libs.ktor.client.core)
            api(libs.cmp.runtime)
            api(libs.cmp.foundation)
            api(libs.cmp.ui)
            api(libs.cmp.material3)
            api(libs.cmp.icons.extended)
            api(libs.cmp.lifecycle.runtime.compose)
            api(libs.cmp.navigation.compose)
        }
        androidMain.dependencies {
            implementation(libs.activity.compose)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.code.scanner)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
    }
}

room { schemaDirectory("$projectDir/schemas") }

// KSP does not wire its Android output into the KMP android-library compilation; same as MyHealth.
kotlin.sourceSets.named("androidMain") {
    kotlin.srcDir(layout.buildDirectory.dir("generated/ksp/android/androidMain/kotlin"))
}
tasks.matching { it.name == "compileAndroidMain" }.configureEach { dependsOn("kspAndroidMain") }

dependencies {
    add("kspAndroid", libs.room.compiler)
    add("kspIosArm64", libs.room.compiler)
    add("kspIosSimulatorArm64", libs.room.compiler)
}
