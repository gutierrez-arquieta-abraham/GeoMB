// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    id("com.google.gms.google-services") version "4.5.0" apply false
    id("com.google.firebase.crashlytics") version "3.0.8" apply false
    id("org.sonarqube") version "7.6.0.18749"   // análisis de código en SonarQube Cloud (solo con ./gradlew sonar)
}

// SonarQube Cloud (sonarcloud.io): lo corre .github/workflows/sonar.yml con el secreto SONAR_TOKEN.
// No se ejecuta en una compilación normal; solo con la tarea "sonar".
sonar {
    properties {
        property("sonar.projectKey", "gutierrez-arquieta-abraham_GeoMB")
        property("sonar.organization", "gutierrez-arquieta-abraham")
        property("sonar.host.url", "https://sonarcloud.io")
        property("sonar.projectName", "GeoMB (app Android)")
    }
}
