plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

kotlin {
    jvmToolchain(17)
    jvm("desktop")

    androidLibrary {
        namespace = "pet.shared"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.androidx.room.runtime)
            implementation(libs.androidx.sqlite.bundled)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("desktopMain").dependencies {
            implementation(libs.jna.platform)
            implementation(libs.jserialcomm)
            implementation(libs.zxing.core)
        }
        getByName("desktopTest").resources.srcDir(rootProject.file("contracts/examples"))
        getByName("desktopTest").kotlin.srcDir(rootProject.file("simulator/src/testSupport/kotlin"))
        getByName("desktopMain").kotlin.srcDir("src/jvmMain/kotlin")
        getByName("androidMain").kotlin.srcDir("src/jvmMain/kotlin")
    }
}

dependencies {
    add("kspAndroid", libs.androidx.room.compiler)
    add("kspDesktop", libs.androidx.room.compiler)
}

room {
    schemaDirectory("$projectDir/schemas")
}

// Bench tool that needs the real board: kept in test sources so it never ships in the apps.
val desktopTests = tasks.named<Test>("desktopTest") { exclude("**/BenchPairingRun.class") }

tasks.register<Test>("benchPair") {
    group = "verification"
    description = "Pairs the bench clients with the board on USB and writes the conformance file."
    testClassesDirs = files(desktopTests.map { it.testClassesDirs })
    classpath = files(desktopTests.map { it.classpath })
    include("**/BenchPairingRun.class")
    systemProperty("pet.bench.dir", rootProject.file("simulator/local-data").absolutePath)
    doNotTrackState("The board and its clients are external to Gradle.")
    testLogging {
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = false
    }
}
