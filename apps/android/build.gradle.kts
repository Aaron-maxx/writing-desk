plugins {
    // material3 1.5.0 / Compose 1.13.1 要求 compileSdk 37 与 AGP 9.1.0+；AGP 9 使用内置 Kotlin
    id("com.android.application") version "9.1.1" apply false
    // 内置 Kotlin 会按 Compose 插件版本对齐 KGP（2.2.20）
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20" apply false
    // KSP 2.3.x 起与 Kotlin 版本解耦，是兼容 AGP 9 内置 Kotlin 的版本线
    id("com.google.devtools.ksp") version "2.3.16" apply false
}
