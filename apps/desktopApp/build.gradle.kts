plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvmToolchain(17)
}

// Galería de estados del panel: solo para desarrollo. Vive en su propio source set, así
// que no entra en `compose.desktop.application` ni en los paquetes que se distribuyen.
val gallery: SourceSet by sourceSets.creating

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)

    "galleryImplementation"(project(":shared"))
    "galleryImplementation"(compose.desktop.currentOs)
    "galleryImplementation"(libs.compose.material3)
}

compose.desktop {
    application {
        mainClass = "pet.MainKt"
    }
}

tasks.register<JavaExec>("runGallery") {
    group = "application"
    description = "Abre la galería de estados del panel con datos de muestra (sin placa). " +
        "Con --args=\"--capturas <carpeta>\" guarda una captura PNG de cada estado y sale."
    classpath = gallery.runtimeClasspath
    mainClass.set("pet.gallery.GalleryKt")
    // Las rutas relativas de --capturas se resuelven desde la raíz del repositorio.
    workingDir = rootProject.projectDir
}

// La CI compila `:desktopApp:compileKotlin`; así también detecta si la galería deja de compilar.
tasks.named("compileKotlin") { finalizedBy("compileGalleryKotlin") }
