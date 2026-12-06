import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/**
 * Bundles the repo's backgrounds/ and screensavers/ folders as assets (at assets/backgrounds/..., assets/screensavers/...)
 * without keeping a copy in the source tree: they're staged under build/ at build time. Prepare new photos with
 * scripts/images.sh first.
 */
abstract class StageMedia : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val media: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val fs: FileSystemOperations

    @get:Internal
    abstract val rootDir: DirectoryProperty

    @TaskAction
    fun stage() {
        fs.sync {
            for (name in listOf("backgrounds", "screensavers")) {
                from(rootDir.dir(name)) {
                    into(name)
                    include("*/*.jpg", "*/*.jpeg", "*/*.png", "*/*.webp", "*/thumbs/*.jpg")
                }
            }
            into(outputDir)
        }
    }
}

val stageMedia = tasks.register<StageMedia>("stageMedia") {
    rootDir.set(rootProject.layout.projectDirectory)
    media.from(rootProject.layout.projectDirectory.dir("backgrounds"), rootProject.layout.projectDirectory.dir("screensavers"))
    outputDir.set(layout.buildDirectory.dir("generated/media"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(stageMedia, StageMedia::outputDir)
    }
}

android {
    namespace = "com.cleanlauncher.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.cleanlauncher.tv"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            // Compose in debug runs unoptimised and stutters on 32-bit TV SoCs; the prototype ships R8-minified
            // and debug-signed so it can be sideloaded straight away.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.core.ktx)
    // Google Play catalog client (GPL-3.0): search, details and downloads for the App Store panel.
    implementation(libs.gplayapi)
    // Decodes the Brotli-compressed APK copies Google Play serves (MIT).
    implementation(libs.brotli.dec)
}
