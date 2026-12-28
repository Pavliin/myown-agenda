plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.myown.agenda"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.myown.agenda"
        minSdk = 26
        targetSdk = 36
        versionCode = 200
        versionName = "0.2.0"
    }
    signingConfigs {
        // Clé de publication, fournie par l'environnement (workflow de release). Jamais dans le dépôt.
        System.getenv("MYOWN_KEYSTORE")?.let { path ->
            create("release") {
                storeFile = file(path)
                storePassword = System.getenv("MYOWN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MYOWN_KEY_ALIAS")
                keyPassword = System.getenv("MYOWN_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Clé de publication si elle est fournie ; sinon clé de débogage, pour installer une
            // build locale. -Pmyown.unsigned produit un APK non signé (F-Droid signe lui-même).
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug").takeUnless { project.hasProperty("myown.unsigned") }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}
kotlin { jvmToolchain(17) }
// Les tests tournent sur la version de débogage ; la version publiée est vérifiée par sa construction.
androidComponents { beforeVariants(selector().withBuildType("release")) { it.enableUnitTest = false } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation("app.myown.core:android:0.1.0")
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    // Android simulé sur la machine de build : base locale, rappels, écrans, sans téléphone.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.work:work-testing:2.10.0")
    testImplementation(platform(libs.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
