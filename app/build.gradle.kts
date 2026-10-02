import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

/**
 * Читает значение из local.properties. Файл машинозависимый и лежит вне git,
 * поэтому ключи Supabase не попадают в репозиторий, а сборка без них
 * не падает — просто получается офлайн-режим.
 */
fun localProperty(key: String): String {
    val file = rootProject.file("local.properties")
    if (!file.exists()) return ""
    // Именно импортированный Properties: голое `java.` в Kotlin DSL
    // разрешается в расширение `java`, а не в пакет.
    return Properties()
        .apply { file.inputStream().use(::load) }
        .getProperty(key)
        .orEmpty()
}

android {
    namespace = "app.monolith"
    // Компилируемся против android-37.1 — платформы, установленной в SDK.
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "app.monolith"
        // Android 8.0. Ниже нет ни переменных шрифтов, ни нормального Keystore.
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Параметры Supabase лежат в local.properties и в репозиторий не попадают.
        // Без них приложение работает офлайн — синхронизация просто выключена.
        buildConfigField("String", "SUPABASE_URL", "\"" + localProperty("supabase.url") + "\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"" + localProperty("supabase.anonKey") + "\"")

        ndk {
            // Argon2 подключается нативной библиотекой; собираем только
            // актуальные ABI, чтобы APK не раздувался вчетверо.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            )
        }
    }
}

kotlin {
    compilerOptions {
        // jvmTarget по умолчанию берётся из android.compileOptions,
        // но лучше зафиксировать явно.
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Внедрение зависимостей
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    // Хранилище
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.sqlite.ktx)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.datastore.preferences)

    // Криптография и безопасность платформы
    implementation(libs.argon2kt)
    implementation(libs.bouncycastle)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.biometric)
    // Подсказки автозаполнения прямо в полосе клавиатуры (Android 11+).
    implementation(libs.androidx.autofill)

    // Синхронизация
    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.auth)
    implementation(libs.ktor.client.okhttp)

    // Функции
    implementation(libs.zxing.android.embedded)

    // Тесты
    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.room.testing)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

/**
 * Пересобирает офлайн-индекс утёкших паролей из текстового списка.
 *
 * В приложение попадают не сами пароли, а только первые 8 байт SHA-256
 * каждого — отсортированные, чтобы искать двоичным поиском прямо по файлу.
 * 100 000 записей по 8 байт ≈ 800 КБ.
 *
 * Запуск: ./gradlew :app:generateBreachIndex
 */
tasks.register("generateBreachIndex") {
    val source = rootProject.file("tool/data/passwords-100k-ncsc.txt")
    val output = layout.projectDirectory.file("src/main/assets/breach/top100k.bin").asFile
    val log = logger
    inputs.file(source)
    outputs.file(output)

    doLast {
        val prefixLength = 8
        val digest = MessageDigest.getInstance("SHA-256")
        val comparator = Comparator<ByteArray> { a, b ->
            var result = 0
            for (i in 0 until prefixLength) {
                result = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
                if (result != 0) break
            }
            result
        }

        val prefixes = source.readLines()
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .map { digest.digest(it.toByteArray(Charsets.UTF_8)).copyOf(prefixLength) }
            .sortedWith(comparator)
            .toList()

        output.parentFile.mkdirs()
        output.outputStream().buffered().use { stream ->
            prefixes.forEach(stream::write)
        }
        log.lifecycle("Индекс утечек: ${prefixes.size} записей, ${output.length()} байт")
    }
}
