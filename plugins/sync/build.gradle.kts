plugins {
    id("kmp-android-library")
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.metro)
}

registerKeyStrings("sync")

kotlin {
    android {
        namespace = "app.aaps.plugins.sync"
        androidResources { enable = true }
        withHostTest {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
        // The instrumented tests, in src/androidDeviceTest. Without the runner named here the
        // device test builds but has nothing to run it.
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    sourceSets {
        commonMain {
            dependencies {
                implementation(project(":core:data"))
                implementation(project(":core:interfaces"))
                implementation(project(":core:keys"))
                implementation(project(":core:objects"))
                implementation(project(":core:ui"))
                implementation(project(":core:utils"))

                api(libs.jetbrains.compose.runtime)
                api(libs.jetbrains.compose.foundation)
                api(libs.jetbrains.compose.ui)
                api(libs.jetbrains.compose.material3)
                api(libs.jetbrains.compose.material.icons.extended)
                // NavigationBackHandler: the multiplatform replacement for androidx.activity BackHandler.
                implementation(libs.jetbrains.androidx.navigationevent.compose)
                api(libs.jetbrains.lifecycle.viewmodel.compose)
                api(libs.jetbrains.lifecycle.runtime.compose)
                implementation(libs.jetbrains.compose.ui.tooling.preview)
                implementation(libs.kotlinx.datetime)
            }
        }

        androidMain {
            dependencies {
                implementation(project(":shared:impl"))

                api(libs.jetbrains.compose.material3)
                api(libs.jetbrains.compose.material.icons.extended)
                api(libs.androidx.lifecycle.runtime.compose)
                api(libs.jetbrains.compose.ui.tooling.preview)
                implementation(libs.jetbrains.compose.ui.tooling)

                // Tidepool
                api(libs.com.squareup.okhttp3.okhttp)
                api(libs.com.squareup.retrofit2.retrofit)
                implementation(libs.androidx.browser)
                implementation(libs.com.squareup.okhttp3.logging.interceptor)
                implementation(libs.com.squareup.retrofit2.converter.gson)
                api(libs.com.google.code.gson)
                api(libs.net.openid.appauth)

                // The camera of a client reading the master's set-up QR code
                implementation(libs.androidx.camera.camera2)
                implementation(libs.androidx.camera.core)
                implementation(libs.androidx.camera.lifecycle)
                implementation(libs.androidx.camera.view)
            }
        }

        // Hand written rather than taken from the test convention plugins, because those apply
        // com.android.library and so cannot be used by a multiplatform module.
        getByName("androidHostTest") {
            dependencies {
                implementation(project(":shared:tests"))
                implementation(project(":implementation"))
                implementation(project(":plugins:aps"))

                implementation(kotlin("test"))
                implementation(libs.org.junit.jupiter)
                implementation(libs.org.junit.jupiter.api)
                implementation(libs.org.mockito.junit.jupiter)
                implementation(libs.org.mockito.kotlin)
                implementation(libs.com.google.truth)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.androidx.work.testing)
                implementation(libs.joda.time)
                implementation(libs.org.skyscreamer.jsonassert)
                implementation(libs.org.robolectric)
                implementation(libs.jetbrains.compose.ui.test.junit4)
                implementation(libs.androidx.compose.ui.test.manifest)
                // The real org.json: isReturnDefaultValues makes the platform stub answer null
                // rather than throwing, which NPEs the shared profile fixtures.
                implementation(libs.org.json.android)
                // The Robolectric and Compose tests are JUnit 4 (@RunWith, createComposeRule). Without the
                // vintage engine the JUnit Platform skips them without any error.
                runtimeOnly(libs.org.junit.vintage.engine)
                runtimeOnly(libs.org.junit.platform.launcher)
            }
        }

        // Instrumented tests run on JUnit 4, not the JUnit 5 the host tests use. These were supplied
        // by test-module-dependencies before, which a multiplatform module cannot apply.
        getByName("androidDeviceTest") {
            dependencies {
                implementation(project(":shared:tests"))
                implementation(libs.androidx.test.ext)
                implementation(libs.androidx.test.rules)
                implementation(libs.com.google.truth)
                implementation(libs.org.mockito.android)
                implementation(libs.org.mockito.kotlin)
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}

// :shared:tests carries JUnit 5 for the host tests, and it reaches the device test through
// TestBase. Dexing those jars fails - JUnit 6 uses Java records, which D8 cannot desugar in this
// configuration - and nothing on the device needs them, because the instrumented tests are JUnit 4.
configurations.named("androidDeviceTestImplementation") {
    exclude(group = "org.junit.jupiter")
    exclude(group = "org.junit.platform")
}
