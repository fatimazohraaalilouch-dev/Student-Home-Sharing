import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("androidx.navigation.safeargs.kotlin")
}

fun isValidReleaseApiBaseUrl(value: String): Boolean {
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) &&
        !uri.host.isNullOrBlank() &&
        uri.userInfo == null &&
        uri.query == null &&
        uri.fragment == null &&
        uri.path.endsWith("/")
}

fun String.toBuildConfigStringLiteral(): String =
    "\"${replace("\\", "\\\\").replace("\"", "\\\"")}\""

val releaseApiBaseUrlProvider = providers.gradleProperty("releaseApiBaseUrl")
    .orElse(providers.environmentVariable("RELEASE_API_BASE_URL"))
val configuredReleaseApiBaseUrl = releaseApiBaseUrlProvider.orNull?.trim().orEmpty()
val releaseApiBaseUrlForBuildConfig = configuredReleaseApiBaseUrl
    .takeIf(::isValidReleaseApiBaseUrl)
    .orEmpty()

val validateReleaseApiBaseUrl = tasks.register("validateProductionApiEndpoint") {
    doLast {
        if (!isValidReleaseApiBaseUrl(configuredReleaseApiBaseUrl)) {
            throw GradleException(
                "Release requires a valid HTTPS API base URL via -PreleaseApiBaseUrl or RELEASE_API_BASE_URL; " +
                    "the URL must include a host, have no credentials/query/fragment, and end with '/'."
            )
        }
    }
}

tasks.configureEach {
    if (name.contains("Release", ignoreCase = true)) {
        dependsOn(validateReleaseApiBaseUrl)
    }
}

android {
    namespace = "ma.shs.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "ma.shs.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
    buildTypes {
        getByName("debug") {
            // 10.0.2.2 = hôte vu depuis l'émulateur Android
            buildConfigField("String", "API_BASE_URL", "\"http://10.0.2.2:8080/api/v1/\"")
        }
        getByName("release") {
            buildConfigField("String", "API_BASE_URL", releaseApiBaseUrlForBuildConfig.toBuildConfigStringLiteral())
        }
    }
    buildFeatures { viewBinding = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.navigation:navigation-fragment-ktx:2.8.4")
    implementation("androidx.navigation:navigation-ui-ktx:2.8.4")
    implementation("com.google.dagger:hilt-android:2.52")
    ksp("com.google.dagger:hilt-compiler:2.52")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("io.coil-kt:coil:2.7.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.mockk:mockk:1.13.13")
    implementation("androidx.hilt:hilt-navigation-fragment:1.2.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("io.mockk:mockk:1.13.12")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.robolectric:robolectric:4.14.1")
    implementation("androidx.recyclerview:recyclerview:1.2.1")
}
