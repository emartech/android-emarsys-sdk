import com.vanniktech.maven.publish.AndroidSingleVariantLibrary

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.allopen)
    alias(libs.plugins.nexus.publish)
}
apply(from = "../gradle/release.gradle")

val sdkVersion: GitVersion by rootProject.extra

dependencies {
    implementation(project(":core-api"))
    implementation(libs.google.tink)
    implementation(libs.kotlinx.coroutines.core)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    implementation(libs.androidx.activity)
    implementation(libs.startup.runtime)
    androidTestImplementation(project(":testUtils"))
    androidTestImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.okhttp.tls)

    coreLibraryDesugaring(libs.android.tools.desugar)
}
android {
    namespace = "com.emarsys.core"

    defaultConfig {
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        multiDexEnabled = true

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val sdkVersion: GitVersion by rootProject.extra
        buildConfigField("int", "VERSION_CODE", "${sdkVersion.versionCode}")
        buildConfigField("String", "VERSION_NAME", "\"${sdkVersion.versionName}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }

    packaging {
        resources {
            excludes += arrayOf(
                "README.txt",
                "META-INF/LICENSE.md",
                "META-INF/LICENSE-notice.md",
                "**/attach_hotspot_windows.dll",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/licenses/ASM"
            )
        }
    }
}

allOpen {
    annotation("com.emarsys.core.Mockable")
}

kotlin {
    jvmToolchain(17)
}

mavenPublishing {
    publishToMavenCentral()
    signAllPublications()

    configure(
        AndroidSingleVariantLibrary(
            variant = "release",
            sourcesJar = true,
            publishJavadocJar = true,
        )
    )
    coordinates(group.toString(), "core", version.toString())

    pom {
        name = "core"
        description = "core module of the EmarsysSDK"
        url.set("https://github.com/emartech/android-emarsys-sdk")
        licenses {
            license {
                name.set("Mozilla Public License 2.0")
                url.set("https://github.com/emartech/android-emarsys-sdk/blob/master/LICENSE")
            }
        }
        organization {
            name.set("Emarsys")
            url.set("https://emarsys.com")
        }
        developers {
            developer {
                organization.set("Emarsys")
                organizationUrl.set("https://emarsys.com")
            }
        }
        scm {
            connection.set("scm:git:https://github.com/emartech/android-emarsys-sdk.git")
            developerConnection.set("scm:git:https://github.com/emartech/android-emarsys-sdk.git")
            url.set("https://github.com/emartech/android-emarsys-sdk")
        }
    }
}
