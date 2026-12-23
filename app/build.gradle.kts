import com.android.build.api.variant.BuildConfigField
import java.io.Serializable
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val debugBaseUrlOverride = providers.gradleProperty("livesignalmap.debugBaseUrl")
val isolatedLocalTests = providers.gradleProperty("livesignalmap.isolatedLocalTests")
    .map(String::toBooleanStrict)
    .orElse(false)

android {
    namespace = "com.livesignalmap.mobile"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.livesignalmap.mobile"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            if (isolatedLocalTests.get()) {
                applicationIdSuffix = ".localtests"
            } else if (debugBaseUrlOverride.isPresent) {
                applicationIdSuffix = ".e2e"
            }
        }
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.all {
            it.inputs.dir(layout.projectDirectory.dir("src/main/assets"))
                .withPathSensitivity(PathSensitivity.RELATIVE)
            it.testLogging {
                events(
                    "passed",
                    "failed",
                    "skipped"
                )

                showExceptions = true
                showCauses = true
                showStackTraces = true

                exceptionFormat =
                    org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
}

androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        val debugBaseUrl = isolatedLocalTests.flatMap { isolated ->
            if (isolated) {
                providers.provider { "https://livesignalmap-localtests.invalid/" }
            } else {
                debugBaseUrlOverride.orElse("http://10.0.2.2:8081/")
            }
        }.map(DebugBaseUrlField())
        requireNotNull(variant.buildConfigFields).put("LIVE_SIGNAL_MAP_BASE_URL", debugBaseUrl)
    }

    onVariants(selector().withBuildType("release")) { variant ->
        val releaseBaseUrl = providers.gradleProperty("livesignalmap.releaseBaseUrl")
            .orElse("")
            .map(ReleaseBaseUrlField())
        requireNotNull(variant.buildConfigFields).put("LIVE_SIGNAL_MAP_BASE_URL", releaseBaseUrl)
    }
}

class DebugBaseUrlField : Transformer<BuildConfigField<Serializable>, String>, Serializable {
    override fun transform(value: String): BuildConfigField<Serializable> {
        val uri = runCatching { URI(value.trim()) }.getOrNull()
        require(uri != null && uri.host != null &&
            (uri.scheme.equals("https", ignoreCase = true) ||
                uri.scheme.equals("http", ignoreCase = true) && uri.host in setOf("10.0.2.2", "localhost")) &&
            uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null
        ) {
            "livesignalmap.debugBaseUrl должен быть HTTPS-адресом или локальным HTTP-адресом Debug."
        }
        val url = uri.toASCIIString().trimEnd('/') + "/"
        return BuildConfigField("String", "\"$url\"", null)
    }
}

class ReleaseBaseUrlField : Transformer<BuildConfigField<Serializable>, String>, Serializable {
    override fun transform(value: String): BuildConfigField<Serializable> {
        require(value.isNotBlank()) {
            "Для Release задайте HTTPS-адрес через -Plivesignalmap.releaseBaseUrl."
        }
        val uri = runCatching { URI(value.trim()) }.getOrNull()
        require(uri != null && uri.scheme.equals("https", ignoreCase = true) && uri.host != null &&
            uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null
        ) {
            "livesignalmap.releaseBaseUrl должен быть HTTPS-адресом без учётных данных, запроса и фрагмента."
        }
        val url = uri.toASCIIString().trimEnd('/') + "/"
        return BuildConfigField("String", "\"$url\"", null)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.kotlinx.coroutines.test)
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.gson)
    testImplementation(libs.okhttp.mockwebserver)
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.material:material-icons-extended")
    androidTestImplementation("androidx.test:core:1.7.0")
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.work.runtime)
    androidTestImplementation(libs.androidx.work.testing)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)


}
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
