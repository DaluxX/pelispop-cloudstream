import com.android.build.gradle.BaseExtension
import com.lagradost.cloudstream3.gradle.CloudstreamExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

buildscript {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }

    dependencies {
        classpath("com.android.tools.build:gradle:8.7.3")
        // Newer R8 so Kotlin 2.3 metadata is rewritten without warnings during dexing.
        classpath("com.android.tools:r8:9.1.57")
        // Cloudstream Gradle plugin: builds the .cs3 package and plugins.json.
        // Pinned to a JitPack build that resolves reliably (-SNAPSHOT is often broken).
        classpath("com.github.recloudstream:gradle:81b1d424d2")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.0")
    }
}

allprojects {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

fun Project.cloudstream(configuration: CloudstreamExtension.() -> Unit) =
    extensions.getByName<CloudstreamExtension>("cloudstream").configuration()

fun Project.android(configuration: BaseExtension.() -> Unit) =
    extensions.getByName<BaseExtension>("android").configuration()

subprojects {
    apply(plugin = "com.android.library")
    apply(plugin = "kotlin-android")
    apply(plugin = "com.lagradost.cloudstream3.gradle")

    cloudstream {
        // GitHub Actions sets GITHUB_REPOSITORY=owner/repo automatically.
        // For local builds, set it manually or edit this fallback.
        setRepo(System.getenv("GITHUB_REPOSITORY") ?: "TU_USUARIO/pelispop-cloudstream")
    }

    android {
        namespace = "com.pelispop"

        defaultConfig {
            minSdk = 21
            compileSdkVersion(35)
            targetSdk = 35
        }

        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_1_8
            targetCompatibility = JavaVersion.VERSION_1_8
        }

        tasks.withType<KotlinJvmCompile> {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_1_8) // Required by the Cloudstream Gradle plugin
                freeCompilerArgs.addAll(
                    "-Xno-call-assertions",
                    "-Xno-param-assertions",
                    "-Xno-receiver-assertions"
                )
            }
        }
    }

    dependencies {
        val implementation by configurations

        // Cloudstream API (same coordinate used by the official recloudstream/extensions repo)
        implementation("com.github.recloudstream.cloudstream:library:-SNAPSHOT")

        implementation(kotlin("stdlib"))
        implementation("com.github.Blatzar:NiceHttp:0.4.11") // HTTP client used by Cloudstream (app.get)
        implementation("org.jsoup:jsoup:1.18.3") // HTML parser
        // Do not bump Jackson above 2.13.1 (breaks older Android versions in Cloudstream).
        implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.13.1") // JSON parser
    }
}

task<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}
