plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

android {
    namespace = "com.deepy.pet_flutter"
    // 跟随 D:\2\pet 独立版的决定（Android 15+）。
    compileSdk = 36
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "com.deepy.pet_flutter"
        minSdk = 35
        targetSdk = 35
        // Uses the version code from pubspec.yaml. When using split APKs, 1000 * ABI_VERSION
        // is added automatically by Flutter. (https://developer.android.com/studio/build/configure-apk-splits#configure-APK-versions)
        // You can force using the value of versionCode by specifying the `-P force-version-code-ignoring-abi=true`
        // flag during build.
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    buildTypes {
        release {
            // TODO: Add your own signing config for the release build.
            // Signing with the debug keys for now, so `flutter run --release` works.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}

dependencies {
    // 引擎（复用 D:\2\pet）用的 androidx 核心：通知/前台服务/权限。
    implementation("androidx.core:core-ktx:1.17.0")
    // 悬浮窗容器：宠物 / 长按轮盘 / 拖拽隐藏目标 / Flutter 消息气泡共用 FloatingX 的 SystemHost。
    implementation("io.github.petterpx:floatingx-core:3.0.0")
    implementation("io.github.petterpx:floatingx-system:3.0.0")
    // 引擎单测（从 D:\2\pet 原样搬来）：MCP 协议/http、状态机与交互规则。
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
