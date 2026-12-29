plugins {
    id("com.android.application") version "8.10.1" apply false
    // material3 1.5.0 / Compose 1.13.1 以 Kotlin 2.2.20 构建，编译器版本需与之匹配
    id("org.jetbrains.kotlin.android") version "2.2.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20" apply false
    id("com.google.devtools.ksp") version "2.2.20-2.0.4" apply false
}
