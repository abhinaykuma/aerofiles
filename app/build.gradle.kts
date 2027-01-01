import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

fun requireValidReleaseSigning(): Triple<File, String, Pair<String, String>> {
    if (!keystorePropsFile.exists()) {
        throw GradleException(
            "Release signing requires keystore.properties at the project root; refusing to fall back to debug signing."
        )
    }
    val storeFilePath = keystoreProps.getProperty("storeFile")?.trim().orEmpty()
    val storePassword = keystoreProps.getProperty("storePassword")?.trim().orEmpty()
    val keyAlias = keystoreProps.getProperty("keyAlias")?.trim().orEmpty()
    val keyPassword = keystoreProps.getProperty("keyPassword")?.trim().orEmpty()
    if (storeFilePath.isEmpty()) {
        throw GradleException("Release signing failed: keystore.properties is missing storeFile.")
    }
    val resolvedStoreFile = rootProject.file(storeFilePath)
    if (!resolvedStoreFile.isFile) {
        throw GradleException("Release signing failed: keystore file does not exist at '${resolvedStoreFile.path}'.")
    }
    if (keyAlias.isEmpty()) {
        throw GradleException("Release signing failed: keystore.properties is missing keyAlias.")
    }
    if (storePassword.isEmpty() || keyPassword.isEmpty()) {
        throw GradleException("Release signing failed: keystore.properties is missing required signing passwords.")
    }
    return Triple(resolvedStoreFile, storePassword, keyAlias to keyPassword)
}

android {
    namespace = "com.expressive.files"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.expressive.files"
        minSdk = 26
        targetSdk = 37
        versionCode = 26
        versionName = "3.2"

        val privacyPolicyUrl = (providers.gradleProperty("AEROFILES_PRIVACY_POLICY_URL").orNull ?: "").trim()
        val playStoreUrl = (providers.gradleProperty("AEROFILES_PLAY_STORE_URL").orNull ?: "").trim()
        buildConfigField("boolean", "IS_PLAY_STORE", "false")
        buildConfigField("boolean", "ENABLE_COLD_START_OPT", "false")
        buildConfigField("boolean", "OPTIMIZE_FILE_LISTINGS", "false")
        buildConfigField("String", "PRIVACY_POLICY_URL", "\"${privacyPolicyUrl.replace("\"", "\\\"")}\"")
        buildConfigField("String", "PLAY_STORE_URL", "\"${playStoreUrl.replace("\"", "\\\"")}\"")

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("full") {
            dimension = "distribution"
            versionCode = 27
            versionName = "3.3"
            targetSdk = 37
            buildConfigField("boolean", "ENABLE_SELF_UPDATER", "true")
            buildConfigField("boolean", "HAS_GMS_SCANNER", "true")
            buildConfigField("boolean", "IS_PLAY_STORE", "false")
            buildConfigField("boolean", "ENABLE_COLD_START_OPT", "true")
            buildConfigField("boolean", "OPTIMIZE_FILE_LISTINGS", "true")
        }
        create("foss") {
            dimension = "distribution"
            targetSdk = 37
            buildConfigField("boolean", "ENABLE_SELF_UPDATER", "false")
            buildConfigField("boolean", "HAS_GMS_SCANNER", "false")
            buildConfigField("boolean", "IS_PLAY_STORE", "false")
        }
        create("play") {
            dimension = "distribution"
            applicationId = "com.abhinay.aerofiles"
            targetSdk = 36
            buildConfigField("boolean", "ENABLE_SELF_UPDATER", "false")
            buildConfigField("boolean", "HAS_GMS_SCANNER", "true")
            buildConfigField("boolean", "IS_PLAY_STORE", "true")
        }
    }

    sourceSets {
        getByName("full") {
            java.directories.addAll(listOf("src/gms/java", "src/nonPlay/java"))
            kotlin.directories.addAll(listOf("src/gms/java", "src/nonPlay/java"))
        }
        getByName("foss") {
            java.directories.add("src/nonPlay/java")
            kotlin.directories.add("src/nonPlay/java")
        }
        getByName("play") {
            java.directories.add("src/gms/java")
            kotlin.directories.add("src/gms/java")
        }
        listOf("debug", "release").forEach { type ->
            getByName(type).kotlin.directories.add("src/regular/java")
        }
        getByName("testFull") {
            kotlin.directories.add("src/perfShared/java")
            java.directories.add("src/testNonPlay/java")
            kotlin.directories.add("src/testNonPlay/java")
        }
        getByName("testFoss") {
            java.directories.add("src/testNonPlay/java")
            kotlin.directories.add("src/testNonPlay/java")
        }
    }

    splits {
        abi {
            isEnable = false
        }
    }

    signingConfigs {
        create("release") {
            val storeFilePath = keystoreProps.getProperty("storeFile")?.trim()
            if (!storeFilePath.isNullOrBlank()) {
                storeFile = rootProject.file(storeFilePath)
                storePassword = keystoreProps.getProperty("storePassword")?.trim()
                keyAlias = keystoreProps.getProperty("keyAlias")?.trim()
                keyPassword = keystoreProps.getProperty("keyPassword")?.trim()
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".benchmark"
            isDebuggable = false
            isProfileable = true
            manifestPlaceholders["aeroComposeTracing"] =
                providers.gradleProperty("aeroComposeTracing").orNull == "true"
        }
    }

    sourceSets.getByName("benchmark").kotlin.directories.add("src/perfShared/java")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += listOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/license.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/notice.txt",
                "META-INF/*.SF",
                "META-INF/*.DSA",
                "META-INF/*.RSA",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/versions/*/OSGI-INF/MANIFEST.MF",
                "META-INF/versions/*/module-info.class",
                "META-INF/LICENSE.md",
                "META-INF/NOTICE.md",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties"
            )
        }
    }
}

androidComponents {
    // The instrumentation target must stay free of the profiles it generates.
    onVariants(selector().withBuildType("release").withFlavor("distribution" to "full")) { variant ->
        checkNotNull(variant.sources.baselineProfiles)
            .addStaticSourceDirectory("src/fullRelease/generated/baselineProfiles")
    }

    beforeVariants(selector().withBuildType("benchmark")) {
        it.enable = ("distribution" to "full") in it.productFlavors
    }

    beforeVariants(selector().withBuildType("release")) { variantBuilder ->
        val optimize = variantBuilder.productFlavors.any { (dimension, flavor) ->
            dimension == "distribution" && (flavor == "full" || flavor == "play")
        }
        variantBuilder.isMinifyEnabled = optimize
        variantBuilder.shrinkResources = optimize
    }
}

gradle.taskGraph.whenReady {
    val signingRelease = allTasks.any { task ->
        task.project.path == ":app" && task.name.matches(
            Regex("(package|sign|validateSigning)(Full|Foss|Play)Release(Bundle)?")
        )
    }
    if (signingRelease) {
        requireValidReleaseSigning()
        val releaseSigning = android.buildTypes.getByName("release").signingConfig
        if (releaseSigning == null || releaseSigning.name == "debug" || releaseSigning.storeFile?.isFile != true) {
            throw GradleException(
                "Release refuses to use debug or missing signing configuration."
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

configurations.all {
    // Replace pdfbox-android's older jdk15to18 BouncyCastle artifacts with the unified jdk18on artifacts below.
    exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
    exclude(group = "org.bouncycastle", module = "bcpkix-jdk15to18")
    exclude(group = "org.bouncycastle", module = "bcutil-jdk15to18")
}

// Package only the modules used by AeroFiles. These optional protocol implementations
// contain permissive certificate managers. Remove their callers as well, before DEX.
// Keep each artifact separate so service descriptors and resource paths are preserved.
fun androidSubset(name: String, library: Provider<MinimalExternalModuleDependency>, vararg unused: String): FileCollection {
    val source = configurations.create(name + "Original") {
        isCanBeConsumed = false
        isTransitive = false
    }
    dependencies.add(source.name, library)
    val subset = tasks.register<Jar>("package" + name.replaceFirstChar { it.uppercase() }) {
        archiveFileName.set("$name.jar")
        destinationDirectory.set(layout.buildDirectory.dir("android-libs/$name"))
        from(source.elements.map { zipTree(it.single().asFile) })
        exclude(*unused)
        // A subset cannot carry the original JAR signature or Java module descriptor.
        exclude("META-INF/MANIFEST.MF", "META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA",
            "module-info.class", "META-INF/versions/*/module-info.class")
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }
    return files(subset)
}

val ftpLibrary = androidSubset("ftpLibrary", libs.commons.net,
    "org/apache/commons/net/ftp/FTPS*.class", "org/apache/commons/net/util/TrustManagerUtils*.class")
val pdfPkix = androidSubset("pdfPkix", libs.bcpkix, "org/bouncycastle/est/**")
val officeLibrary = androidSubset("officeLibrary", libs.poi.ooxml,
    "org/apache/poi/poifs/crypt/dsig/**",
    "org/apache/poi/xssf/usermodel/XSSFSignatureLine*.class",
    "org/apache/poi/xwpf/usermodel/XWPFSignatureLine*.class")

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    implementation(libs.androidx.datastore)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.security.crypto)
    implementation(libs.tink.android)
    implementation(libs.androidx.exifinterface)

    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.androidx.paging.runtime.ktx)
    implementation(libs.androidx.paging.compose)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)

    implementation(libs.commons.compress)
    implementation(libs.tukaani.xz)
    implementation(libs.pdfbox.android)
    implementation(libs.bcprov)
    implementation(pdfPkix)
    implementation(libs.bcutil)
    implementation(libs.poi.core)
    implementation(officeLibrary)
    // Remaining OOXML dependencies arrive via poi-core, poi-schemas and commons-compress.
    implementation(libs.poi.schemas)
    implementation(libs.curvesapi)
    implementation(libs.poi.scratchpad)
    implementation(libs.stax.api)
    implementation(libs.aalto.xml)

    "fullImplementation"(libs.mlkit.document.scanner)
    "fullImplementation"(libs.mlkit.text.recognition)
    "playImplementation"(libs.mlkit.document.scanner)
    "playImplementation"(libs.mlkit.text.recognition)
    implementation(libs.nanohttpd)
    implementation(libs.smbj) {
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
    implementation(libs.slf4j.android)
    implementation(ftpLibrary)
    implementation(libs.sardine.android) {
        exclude(group = "xpp3", module = "xpp3")
    }
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.androidx.ui.tooling)
    testImplementation(libs.junit)
    "benchmarkImplementation"("androidx.metrics:metrics-performance:1.0.0")
    "benchmarkImplementation"("androidx.compose.runtime:runtime-tracing:1.13.1")
    testImplementation(libs.coroutines.test)
}
