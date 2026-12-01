plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin {
    jvmToolchain(17)
    sourceSets.getByName("test").kotlin.srcDir("src/testSupport/kotlin")
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.serialization.json)
}

tasks.processTestResources {
    from(rootProject.layout.projectDirectory.dir("contracts/examples")) {
        include("command-expression.json", "reply-stale-*.json", "reply-unauthenticated.json")
    }
}

tasks.test {
    exclude("**/BenchConformanceTest.class")
}

val benchConfig = layout.projectDirectory.file("local-data/conformance.properties")

tasks.register<Test>("conformance") {
    group = "verification"
    description = "Runs the v1 contract cases against a configured HTTPS bench target."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include("**/BenchConformanceTest.class")
    doNotTrackState("The target and its boot state are external to Gradle.")
    testLogging {
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = false
    }
    doFirst {
        check(benchConfig.asFile.isFile) {
            "No conformance target configured. Create simulator/local-data/conformance.properties with " +
                "the HTTPS URL, SPKI fingerprint and bench credentials. " +
                "See docs/pruebas/T03-conformidad.md."
        }
        systemProperty("pet.conformance.config", benchConfig.asFile.absolutePath)
    }
}

application {
    mainClass = "pet.simulator.MainKt"
}
