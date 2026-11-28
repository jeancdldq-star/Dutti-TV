plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

// Opcional, solo en el Mac de casa: si ~/.gradle/gradle.properties define duttiBuildRoot, lo compilado se guarda allí
// en vez de en cada carpeta build/ del proyecto. El proyecto vive en Documentos, que iCloud sincroniza, e iCloud
// duplicaba lo compilado como "archivo 2.class", lo que rompía la compilación. En GitHub no se define y no cambia nada.
providers.gradleProperty("duttiBuildRoot").orNull?.let { root ->
    allprojects {
        val folder = if (path == ":") "root" else path.removePrefix(":").replace(':', '/')
        layout.buildDirectory.set(file("$root/$folder"))
    }
}
