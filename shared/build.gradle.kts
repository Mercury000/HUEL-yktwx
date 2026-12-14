import java.util.Properties

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.aboutlibraries.kmp)
}

val machineProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
val pangguiSecret = providers.environmentVariable("PANGGUI_API_SECRET")
    .orElse(machineProperties.getProperty("panggui.apiSecret", "")).get()
val hui798Gateway = providers.environmentVariable("HUI798_API_GATEWAY").orNull?.takeIf { it.isNotBlank() }
    ?: machineProperties.getProperty("hui798.apiGateway")?.takeIf { it.isNotBlank() }
    ?: "https://i.ilife798.com/api/v1"
val hui798Salt = providers.environmentVariable("HUI798_SIGN_SALT")
    .orElse(machineProperties.getProperty("hui798.signSalt", "")).get()
val versionProperties = Properties().apply {
    rootProject.file("ci-version.properties").inputStream().use { load(it) }
}
val generatedVersion = Properties().apply {
    providers.environmentVariable("APP_BUILD_VERSION_FILE").orNull?.let { path ->
        rootProject.file(path).takeIf { it.isFile }?.inputStream()?.use { load(it) }
    }
}
val appVersionName = generatedVersion.getProperty("versionName", rootProject.file("version.txt").readText().trim())
val appVersionCode = generatedVersion.getProperty("versionCode", versionProperties.getProperty("localVersionCode")).toInt()
val updateChannel = generatedVersion.getProperty(
    "channel",
    providers.environmentVariable("UPDATE_CHANNEL").orElse("stable").get(),
)
val buildCommit = generatedVersion.getProperty("commit", "local")
val updatePublicKey = rootProject.file("updates/public-key.txt").takeIf { it.isFile }?.readText()?.trim().orEmpty()

val generatedConfigDir = layout.buildDirectory.dir("generated/appConfig/commonMain/kotlin")
val generatedReferencesDir = layout.buildDirectory.dir("generated/references/iosMain/kotlin")
val referencesJsonFile = layout.buildDirectory.file("generated/aboutLibraries/aboutlibraries.json")
val generateAppConfig = tasks.register("generateAppConfig") {
    outputs.dir(generatedConfigDir)
    inputs.property("versionName", appVersionName)
    inputs.property("versionCode", appVersionCode)
    inputs.property("updateChannel", updateChannel)
    inputs.property("buildCommit", buildCommit)
    inputs.property("pangguiSecret", pangguiSecret)
    inputs.property("hui798Gateway", hui798Gateway)
    inputs.property("hui798Salt", hui798Salt)
    inputs.property("updatePublicKey", updatePublicKey)
    doLast {
        fun ktLiteral(value: String): String =
            "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\""
        val appVersionName = inputs.properties.getValue("versionName").toString()
        val appVersionCode = inputs.properties.getValue("versionCode")
        val updateChannel = inputs.properties.getValue("updateChannel").toString()
        val buildCommit = inputs.properties.getValue("buildCommit").toString()
        val pangguiSecret = inputs.properties.getValue("pangguiSecret").toString()
        val hui798Gateway = inputs.properties.getValue("hui798Gateway").toString()
        val hui798Salt = inputs.properties.getValue("hui798Salt").toString()
        val updatePublicKey = inputs.properties.getValue("updatePublicKey").toString()
        val file = outputs.files.singleFile
            .resolve("com/mercury/yktwx/platform/AppConfig.kt")
        file.parentFile.mkdirs()
        file.writeText(
            """
            package com.mercury.yktwx.platform

            object AppConfig {
                const val APPLICATION_ID: String = "com.mercury.yktwx"
                const val VERSION_NAME: String = ${ktLiteral(appVersionName)}
                const val VERSION_CODE: Int = $appVersionCode
                const val UPDATE_CHANNEL: String = ${ktLiteral(updateChannel)}
                const val BUILD_COMMIT: String = ${ktLiteral(buildCommit)}
                const val PANGGUI_API_SECRET: String = ${ktLiteral(pangguiSecret)}
                const val HUI798_API_GATEWAY: String = ${ktLiteral(hui798Gateway)}
                const val HUI798_SIGN_SALT: String = ${ktLiteral(hui798Salt)}
                const val UPDATE_PUBLIC_KEY: String = ${ktLiteral(updatePublicKey)}
            }
            """.trimIndent() + "\n",
        )
    }
}

aboutLibraries {
    offlineMode = true
    collect {
        all = true
        includePlatform = false
        includeTargets = true
        filterVariants.add("iosArm64")
        configPath.set(rootProject.layout.projectDirectory.dir("app/config/aboutlibraries"))
    }
    library {
        mergePlatformArtifacts = true
    }
    export {
        outputFile = referencesJsonFile.get().asFile
        prettyPrint = false
    }
}

val generateReferenceCatalog = tasks.register("generateReferenceCatalog") {
    dependsOn("exportLibraryDefinitions")
    inputs.file(referencesJsonFile)
    outputs.dir(generatedReferencesDir)
    doLast {
        val json = inputs.files.singleFile.readText()
        val escaped = json
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("$", "\\$")
            .replace("\r", "\\r")
            .replace("\n", "\\n")
        val file = outputs.files.singleFile
            .resolve("com/mercury/yktwx/data/GeneratedReferenceCatalog.kt")
        file.parentFile.mkdirs()
        file.writeText(
            """
            package com.mercury.yktwx.data

            internal object GeneratedReferenceCatalog {
                const val JSON: String = "$escaped"
            }
            """.trimIndent() + "\n",
        )
    }
}

kotlin {
    targets.configureEach {
        compilations.configureEach {
            compileTaskProvider.configure {
                compilerOptions {
                    freeCompilerArgs.addAll(
                        "-Xexpect-actual-classes",
                        "-opt-in=kotlin.time.ExperimentalTime",
                        "-opt-in=kotlin.uuid.ExperimentalUuidApi",
                        "-opt-in=kotlin.io.encoding.ExperimentalEncodingApi",
                    )
                }
            }
        }
    }
    android {
        namespace = "com.mercury.yktwx.shared"
        androidResources.enable = true
        compileSdk {
            version = release(37) {
                minorApiLevel = 2
            }
        }
        minSdk = 34
        withHostTestBuilder {}.configure {}
    }
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { target ->
        target.binaries.framework {
            baseName = "CaiXiaoTongShared"
            isStatic = true
        }
    }
    applyDefaultHierarchyTemplate()
    sourceSets {
        commonMain {
            kotlin.srcDir(generateAppConfig)
        }
        commonMain.dependencies {
            implementation(libs.coroutines.core)
            implementation(libs.ktor.client.core)
            implementation(libs.atomicfu)
            implementation(libs.serialization.json)
            implementation(libs.kotlinx.datetime)
            implementation(libs.androidx.datastore.core.okio)
            implementation(libs.okio)
            implementation(libs.bignum)
            api(libs.koin.core)
            implementation(libs.koin.core.viewmodel)
            implementation(libs.kmp.lifecycle.viewmodel.compose)
            implementation(libs.kmp.lifecycle.runtime.compose)
            implementation(libs.cmp.runtime)
            implementation(libs.cmp.foundation)
            implementation(libs.cmp.ui)
            implementation(libs.cmp.components.resources)
            implementation(libs.miuix.ui.kmp)
            implementation(libs.miuix.preference.kmp)
            implementation(libs.miuix.icons.symbol.kmp)
            implementation(libs.miuix.blur.kmp)
            implementation(libs.miuix.nav.kmp)
            implementation(libs.miuix.glass.kmp)
            implementation(libs.miuix.material.kmp)
            implementation(libs.aboutlibraries.core)
        }
        iosMain {
            kotlin.srcDir(generatedReferencesDir)
        }
        androidMain.dependencies {
            implementation(libs.tink.android)
            implementation(libs.coroutines.android)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.okhttp)
            implementation(libs.androidx.activity.compose)
            implementation(libs.zxing.core)
        }
        iosMain.dependencies {
            implementation(libs.cmp.backhandler)
            implementation(libs.ktor.client.darwin)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
    }
}

tasks.matching { it.name.startsWith("compile") && it.name.contains("Ios") }.configureEach {
    dependsOn(generateReferenceCatalog)
}

compose.resources {
    packageOfResClass = "com.mercury.yktwx.shared.resources"
}
