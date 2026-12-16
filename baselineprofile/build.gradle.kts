plugins {
    id("com.android.test")
    id("androidx.baselineprofile")
}
android {
    namespace = "app.poruch.baselineprofile"
    compileSdk = 37
    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    targetProjectPath = ":androidApp"
    // Ганяємо лише dev: prod-збірка на старті ходить у prod-бекенд і шле аналітику.
    flavorDimensions += "env"
    productFlavors { create("dev") { dimension = "env" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
baselineProfile { useConnectedDevices = true }
dependencies {
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
}
