import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.application)
}

/** Builds the web client, so the app always carries the matching version. */
abstract class BuildWebClient @Inject constructor(
    private val exec: ExecOperations,
    private val files: FileSystemOperations,
) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val webDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun build() {
        val web = webDirectory.get().asFile
        for (command in listOf(listOf("npm", "ci", "--no-audit", "--no-fund"), listOf("npm", "run", "build"))) {
            exec.exec {
                workingDir = web
                commandLine(command)
            }
        }
        files.sync {
            from(web.resolve("dist")) { into("web") }
            into(output)
        }
    }
}

val buildWebClient = tasks.register<BuildWebClient>("buildWebClient") {
    val web = rootProject.layout.projectDirectory.dir("web")
    webDirectory = web
    sources.from(
        web.dir("src"), web.dir("public"),
        web.file("index.html"), web.file("package.json"), web.file("package-lock.json"),
        web.file("tsconfig.json"), web.file("vite.config.ts"),
    )
}

// The release workflow sets these. Without them, a release build is left unsigned.
val keystore = providers.environmentVariable("RELEASE_KEYSTORE").orNull
val release = providers.gradleProperty("releaseName").getOrElse("0.0.0-dev")
val build = providers.gradleProperty("releaseNumber").getOrElse("1").toInt()

android {
    namespace = "org.tabletopbanker.app"
    compileSdk = 36
    buildToolsVersion = "36.1.0"

    defaultConfig {
        applicationId = "io.github.infinitejest69.tabletopbanker"
        minSdk = 26
        targetSdk = 36
        versionCode = build
        versionName = release
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = providers.environmentVariable("RELEASE_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("RELEASE_KEY_ALIAS").get()
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release { signingConfig = signingConfigs.findByName("release") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("META-INF/INDEX.LIST", "META-INF/DEPENDENCIES", "META-INF/*.md", "META-INF/versions/**")
    }

    lint { warningsAsErrors = false }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(buildWebClient, BuildWebClient::output)
    }
}

dependencies {
    implementation(project(":server"))
    implementation(libs.coroutines.android)
    implementation(libs.zxing.core)
    implementation(libs.zxing.android)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.ktor.client.cio)
    androidTestImplementation(libs.ktor.client.websockets)
}
