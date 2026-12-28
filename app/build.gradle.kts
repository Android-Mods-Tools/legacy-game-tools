import java.util.Properties

plugins {
    id("com.android.application")
}

val releaseKeys =
    Properties().apply {
        providers.environmentVariable("ONEUI_SIGNING_PROPERTIES").orNull?.let { path ->
            file(path).reader(Charsets.UTF_8).use { load(it) }
        }
    }

android {
    namespace = "net.ryuya_dev.legacygametools"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"
    ndkVersion = "30.0.16248370"
    buildFeatures { buildConfig = true }
    defaultConfig {
        applicationId = "net.ryuya_dev.legacygametools"
        minSdk = 36
        targetSdk = 37
        versionCode = 38
        versionName = "0.2.27"
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } }
    }
    androidResources {
        // 対応ロケール（10言語）のみ保持し依存ライブラリの不要翻訳を除外
        localeFilters += listOf("en", "ja", "ko", "zh-rCN", "zh-rTW", "ru", "pt-rBR", "in", "tr", "es")
    }
    dependenciesInfo {
        // Play ストア向け依存メタデータを APK / Bundle に含めない
        includeInApk = false
        includeInBundle = false
    }
    signingConfigs {
        if (!releaseKeys.isEmpty)
            create("distribution") {
                storeFile = file(releaseKeys.getProperty("storeFile"))
                storePassword = releaseKeys.getProperty("storePassword")
                keyAlias = releaseKeys.getProperty("keyAlias")
                keyPassword = releaseKeys.getProperty("keyPassword")
            }
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            vcsInfo { include = false }
            signingConfig = signingConfigs.findByName("distribution")
        }
    }
    packaging {
        jniLibs {
            // APK 内非圧縮 STORED 配置によりホストプロセスから直接ロード可能にする
            useLegacyPackaging = false
        }
        resources {
            // libxposed メタデータ (META-INF/xposed/**) および assets/** 以外の不要メタデータを除外
            excludes +=
                listOf(
                    "DebugProbesKt.bin",
                    "kotlin/**",
                    "META-INF/*.version",
                    "META-INF/androidx/**",
                    "META-INF/services/kotlinx.*",
                    "META-INF/LICENSE*",
                    "META-INF/NOTICE*",
                    "META-INF/*.kotlin_module",
                )
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "4.1.2"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { abortOnError = true }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
    implementation("org.luckypray:dexkit:2.3.1")
    implementation("dev.ryuya.xposedkit:xposed-runtime-kit:0.2.2")

    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("com.google.android.material:material:1.14.0")
}

val exportRuntimeComponents =
    tasks.register("exportRuntimeComponents") {
        doLast {
            val components =
                configurations
                    .getByName("debugRuntimeClasspath")
                    .resolvedConfiguration
                    .resolvedArtifacts
                    .map { it.moduleVersion.id.toString() }
                    .toSortedSet()
            val file = layout.buildDirectory.file("runtime-components.txt").get().asFile
            file.parentFile.mkdirs()
            file.writeText(components.joinToString("\n") + "\n")
        }
    }
val generatedLicenses = layout.buildDirectory.dir("generated/licenseAssets")

android.sourceSets
    .getByName("main")
    .assets
    .directories
    .add(generatedLicenses.get().asFile.absolutePath)

val dependencyLicenses =
    tasks.register("generateDependencyLicenses") {
        dependsOn(exportRuntimeComponents)
        inputs.file(rootProject.file("third_party/components.tsv"))
        inputs.dir(rootProject.file("third_party"))
        inputs.file(rootProject.file("LICENSE"))
        val ndkNotice = file("src/main/assets/LIBCXX-NOTICE.txt")
        inputs.file(ndkNotice)
        inputs.file(layout.buildDirectory.file("runtime-components.txt"))
        outputs.dir(generatedLicenses)
        doLast {
            val rows =
                rootProject
                    .file("third_party/components.tsv")
                    .readLines()
                    .filter { it.isNotBlank() && !it.startsWith("#") }
                    .map { it.split('\t') }
            val licensed = rows.map { it[0] }.toSet()
            val actual =
                layout.buildDirectory
                    .file("runtime-components.txt")
                    .get()
                    .asFile
                    .readLines()
                    .filter { it.isNotBlank() }
                    .toSet() + "io.github.libxposed:api:102.0.0"
            check(actual == licensed) {
                "Review dependency licenses: missing=${actual-licensed}; obsolete=${licensed-actual}"
            }
            val out = generatedLicenses.get().asFile
            out.mkdirs()
            rootProject.file("LICENSE").copyTo(out.resolve("APP_LICENSE.txt"), true)
            // 本文の範囲は Kotlin の文字位置で記録し、一覧では先頭の帰属情報だけを読む。
            val ranges = StringBuilder()
            val notices = buildString {
                append(
                    "Bundled runtime dependencies (including transitive dependencies), plus compile-only Xposed API.\n\n",
                )
                append(
                    "AndroidX / Material: The Android Open Source Project and respective contributors.\nKotlin / coroutines / annotations: JetBrains and respective contributors.\nGuava / Error Prone / J2ObjC / JSpecify: Google and respective contributors.\nlibxposed API: libxposed contributors.\n\n",
                )
                for (row in rows) {
                    append(row[0] + "\n" + row[1] + "\n" + row[3] + "\n" + row[2] + "\n\n")
                }
                ranges.append("catalog\t0\t$length\n")
                for (name in rows.map { it[2] }.distinct()) {
                    append("\n===== $name =====\n\n")
                    val start = length
                    append(rootProject.file("third_party/$name").readText())
                    ranges.append("$name\t$start\t$length\n")
                }
            }
            out.resolve("THIRD_PARTY_NOTICES.txt").writeText(notices)
            // 原本はそのまま同梱し、コピー可能な長さで段落ごとの区切りを索引に残す。
            val text = ndkNotice.readText()
            var start = 0
            var part = 1
            while (start < text.length) {
                val limit = minOf(start + 180_000, text.length)
                val boundary = if (limit < text.length) text.lastIndexOf("\n\n", limit - 2) else -1
                val end = if (boundary >= start) boundary + 2 else limit
                ranges.append("LIBCXX-NOTICE.txt#$part\t$start\t$end\n")
                start = end
                part++
            }
            out.resolve("LICENSE_INDEX.tsv").writeText(ranges.toString())
        }
    }

tasks.named("preBuild").configure { dependsOn(dependencyLicenses) }
