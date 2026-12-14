import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

val signingFile = rootProject.file("local.properties")
val rustAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val signingProps = Properties().apply {
  if (signingFile.isFile) {
    signingFile.inputStream().use { load(it) }
  }
}

android {
  namespace = "io.github.istudyatuni.notes"
  compileSdk = 36
  sourceSets.getByName("test").resources.directories.add("../crates/rolling-notes-core/tests/fixtures")
  sourceSets.getByName("androidTest").assets.directories.add("schemas")
  providers.environmentVariable("ANDROID_NDK_ROOT").orNull?.takeIf { it.isNotBlank() }?.let { path ->
    ndkPath = path
    val sourceProperties = layout.projectDirectory.file("$path/source.properties")
    val ndkProperties = Properties().apply {
      load(providers.fileContents(sourceProperties).asText.get().reader())
    }
    ndkVersion = requireNotNull(ndkProperties.getProperty("Pkg.Revision")) {
      "Pkg.Revision is missing from ${sourceProperties.asFile}"
    }
  }
  defaultConfig {
    applicationId = "io.github.istudyatuni.notes"
    minSdk = 28
    targetSdk = 36
    versionCode = 3
    versionName = "1.2"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
  splits {
    abi {
      isEnable = true
      reset()
      include(*rustAbis.toTypedArray())
      isUniversalApk = false
    }
  }

  signingConfigs {
    signingProps.getProperty("storeFile")?.let { keystorePath ->
      create("release") {
        storeFile = project.file(keystorePath)
        storePassword = signingProps.getProperty("storePassword")
        keyAlias = signingProps.getProperty("keyAlias")
        keyPassword = signingProps.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    debug {
      applicationIdSuffix = ".debug"
    }
    release {
      signingConfig = signingConfigs.findByName("release")
      isMinifyEnabled = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

abstract class GenerateRustFiles : Exec() {
  @get:OutputDirectory
  abstract val outputDirectory: DirectoryProperty
}

val workspace = rootProject.layout.projectDirectory
val inheritedRustFlags = providers.environmentVariable("RUSTFLAGS").orElse("")

fun Exec.configureRustBuild() {
  workingDir(workspace)
  val rustFlags = inheritedRustFlags.get()
  if (rustFlags != "") {
    environment("RUSTFLAGS", rustFlags)
    inputs.property("RUSTFLAGS", rustFlags)
  }
}

val rustInputs = fileTree(workspace) {
  include("Cargo.toml", "Cargo.lock", "crates/**/Cargo.toml", "crates/**/src/**", "crates/**/uniffi.toml")
}
val rustTarget = workspace.dir("target")
val hostLibrary = rustTarget.file("debug/${System.mapLibraryName("rolling_notes_ffi")}")
val buildHostRust = tasks.register<Exec>("buildHostRust") {
  configureRustBuild()
  commandLine("cargo", "build", "--locked", "--target-dir", rustTarget, "-p", "rolling-notes-ffi", "--lib")
  inputs.files(rustInputs)
  outputs.file(hostLibrary)
}

androidComponents.onVariants { variant ->
  val suffix = variant.name.replaceFirstChar { it.uppercase() }
  val libraryFile = hostLibrary.asFile
  val targetDir = rustTarget.asFile
  val bindings = tasks.register<GenerateRustFiles>("generate${suffix}RustBindings") {
    dependsOn(buildHostRust)
    configureRustBuild()
    inputs.files(rustInputs, hostLibrary)
    commandLine("cargo", "run", "--locked", "--target-dir", rustTarget, "-p", "rolling-notes-ffi",
      "--features", "bindgen", "--bin", "uniffi-bindgen", "--", "generate", "--metadata-no-deps",
      "--language", "kotlin", "--no-format")
    doFirst { args("--out-dir", outputDirectory.get(), libraryFile) }
  }
  variant.sources.kotlin?.addGeneratedSourceDirectory(bindings, GenerateRustFiles::outputDirectory)

  val sdkNdk = androidComponents.sdkComponents.ndkDirectory
  val nativeLibs = tasks.register<GenerateRustFiles>("build${suffix}RustLibraries") {
    configureRustBuild()
    inputs.files(rustInputs)
    inputs.property("ndk", sdkNdk.map { it.asFile.absolutePath })
    val release = variant.buildType == "release"
    commandLine("cargo", "ndk", "--platform", variant.minSdk.apiLevel)
    for (abi in rustAbis) args("-t", abi)
    doFirst {
      environment("ANDROID_NDK_HOME", sdkNdk.get().asFile)
      args("-o", outputDirectory.get(), "build", "--locked", "--target-dir", targetDir, "-p", "rolling-notes-ffi", "--lib")
      if (release) args("--release")
    }
  }
  variant.sources.jniLibs?.addGeneratedSourceDirectory(nativeLibs, GenerateRustFiles::outputDirectory)
}

tasks.withType<Test>().configureEach {
  dependsOn(buildHostRust)
  inputs.file(hostLibrary)
  systemProperty("jna.library.path", hostLibrary.asFile.parent)
}

dependencies {
  implementation(libs.okhttp)
  implementation(libs.okio)
  implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
  testRuntimeOnly("net.java.dev.jna:jna:${libs.versions.jna.get()}@jar")
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.fragment.ktx)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.lucide.compose)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}
