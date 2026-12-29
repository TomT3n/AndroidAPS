import java.text.SimpleDateFormat
import java.util.Date

plugins {
    alias(libs.plugins.compose.compiler)
    id("com.android.application")
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")
    id("android-app-dependencies")
    id("test-app-dependencies")
    id("jacoco-app-dependencies")
    // Metro must be applied here too: createGraphFactory is a compiler intrinsic, not a library call, so
    // the module that CREATES a graph needs the plugin. Koin needed no such thing (koinApplication is
    // an ordinary function) and kotlin-inject only needed the generated create() on the classpath.
    // It must come AFTER the plugin that registers the kotlin extension, or it fails to apply.
    alias(libs.plugins.metro)
}

repositories {
    mavenCentral()
    google()
}

fun generateDate(): String {
    val stringBuilder: StringBuilder = StringBuilder()
    // showing only date prevents app to rebuild everytime
    stringBuilder.append(SimpleDateFormat("yyyy.MM.dd").format(Date()))
    return stringBuilder.toString()
}

fun isMaster(): Boolean = !Versions.appVersion.contains("-")

// The git facts come from buildSrc `Git.kt`, shared with the other shells. Read once each, because
// every read starts git.
val gitBuild = providers.gitDescribe()
val gitAllCommitted = providers.gitAllCommitted()


/**
 * Which module owns which string names, generated rather than hand written.
 *
 * Android resolves through AAPT, so this registers the `R.string` id maps and every translation
 * keeps working. The list is `StringOwnerModules.ALL`, shared with the desktop and iOS shells, so a
 * module cannot be registered on one platform and forgotten on another.
 */
val generateAppStringOwners = tasks.register<GenerateStringOwnerRegistryTask>("generateAppStringOwners") {
    owners.set(StringOwnerModules.ALL)
    packageName.set("app.aaps.di")
    objectName.set("GeneratedStringOwners")
    useResourceIds.set(true)
    outputDir.set(layout.buildDirectory.dir("generated/stringOwners"))
}

// AGP will not take a Provider through the SourceSet API, so the directory is attached per variant.
// addGeneratedSourceDirectory also wires the task dependency, which a bare srcDir would not.
androidComponents {
    onVariants { variant ->
        variant.sources.kotlin?.addGeneratedSourceDirectory(generateAppStringOwners, GenerateStringOwnerRegistryTask::outputDir)
    }
}
android {

    namespace = "app.aaps"

    defaultConfig {
        minSdk = Versions.minSdk
        targetSdk = Versions.targetSdk

        buildConfigField("String", "VERSION", "\"$version\"")
        buildConfigField("String", "BUILDVERSION", "\"$gitBuild-${generateDate()}\"")
        buildConfigField("String", "REMOTE", "\"${providers.gitRemoteUrl()}\"")
        buildConfigField("String", "HEAD", "\"$gitBuild\"")
        buildConfigField("String", "COMMITTED", "\"$gitAllCommitted\"")

        // Runner for instrumentation tests in this module.
        testInstrumentationRunner = "app.aaps.runners.AapsTestRunner"
    }

    flavorDimensions += "standard"
    productFlavors {
        create("full") {
            isDefault = true
            applicationId = "info.nightscout.androidaps"
            dimension = "standard"
            resValue("string", "app_name", "AAPS")
            versionName = Versions.appVersion
            // The panel of Android shows this one, whatever the user chose on the home screen: an app cannot change it
            manifestPlaceholders["appIcon"] = "@mipmap/ic_app_drop"
            manifestPlaceholders["appIconRound"] = "@mipmap/ic_app_drop"
        }
    }

    buildTypes {
        // This build is used every day on one phone. Android runs a debuggable app without its optimisations
        debug { isDebuggable = false }
    }

    useLibrary("org.apache.http.legacy")

    // The texts of the app and of the libraries in the other sixty languages were half of the text in the file
    androidResources { localeFilters += listOf("en", "nb", "nb-rNO") }

    buildFeatures {
        buildConfig = true
        compose = true
        resValues = true
    }


    sourceSets {
        // Instrumented tests that drive the pod emulator
        findByName("androidTestFull")?.kotlin?.directories?.addAll(listOf("src/androidTestPumps/omnipod/common/kotlin", "src/androidTestPumps/omnipod/omnipod5/kotlin"))
    }
}

allprojects {
    repositories {
    }
}

dependencies {
    implementation(project(":shared:impl"))
    implementation(project(":core:data"))
    implementation(project(":core:objects"))
    implementation(project(":core:interfaces"))
    implementation(project(":core:keys"))
    implementation(project(":core:utils"))
    implementation(project(":core:ui"))
    implementation(project(":ui"))
    // The shell carries the navigation graph and, with it, the feature plugins - as `api`, so the DI
    // graph built here still sees every plugin that self-registers into the plugin map.
    implementation(project(":appshell"))
    implementation(project(":implementation"))
    implementation(project(":database:impl"))
    implementation(project(":database:persistence"))
    implementation(project(":pump:virtual"))
    implementation(project(":workflow"))

    // The pump drivers in settings.gradle. :pump:virtual is wired above. buildFile.exists() skips the empty
    // :pump:omnipod container that Gradle makes from the nested modules.
    rootProject.subprojects
        .filter { it.path.startsWith(":pump:") && it.path != ":pump:virtual" && it.buildFile.exists() }
        .forEach { implementation(project(it.path)) }

    implementation(libs.androidx.browser)
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle.process)

    testImplementation(project(":shared:tests"))
    androidTestImplementation(project(":shared:tests"))
    androidTestImplementation(libs.androidx.test.rules)
    // UiAutomator for the in-process E2E UI test (app/src/androidTest/.../e2e). Drives the real
    // Compose UI via the accessibility bridge.
    androidTestImplementation(libs.androidx.test.uiautomator)
    // Initializes WorkManager for instrumented tests (BaseTestApp), since the production
    // Configuration.Provider/manifest initializer do not apply under the test application.
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.org.skyscreamer.jsonassert)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    // Rhino is needed by the openAPS adapter test fixtures under app/src/androidTest
    // (these files reference org.mozilla.javascript.* classes directly).
    androidTestImplementation(libs.org.mozilla.rhino)





    // MainApp
    implementation(libs.com.uber.rxdogtag2.rxdogtag)
    // Remote config
    api(libs.com.google.firebase.config)
    // Navigation Compose
    api(libs.jetbrains.androidx.compose.navigation)
}


println("-------------------")
println("isMaster: ${isMaster()}")
val gitAvailable = providers.gitAvailable()
println("gitAvailable: $gitAvailable")
println("allCommitted: $gitAllCommitted")
println("-------------------")
if (!gitAvailable) {
    throw GradleException("GIT system is not available. On Windows try to run Android Studio as an Administrator. Check if GIT is installed and Studio have permissions to use it")
}
if (isMaster() && !gitAllCommitted) {
    throw GradleException("There are uncommitted changes. Clone sources again as described in wiki and do not allow gradle update")
}
