pluginManagement {
    // AGP 的插件 marker（com.android.application.gradle.plugin）在本地缓存缺失时
    // 会直接报 "Plugin not found"，即使 com.android.tools.build:gradle 本体已在缓存中。
    // 这里按模块坐标解析，跳过 marker，使离线构建不依赖该 pom。
    resolutionStrategy {
        eachPlugin {
            when (requested.id.id) {
                "com.android.application",
                "com.android.library",
                "com.android.test",
                "com.android.dynamic-feature",
                -> useModule("com.android.tools.build:gradle:${requested.version}")
            }
        }
    }
    repositories {
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/public")
        maven("https://jitpack.io")
        google()
        mavenCentral()
    }
}
rootProject.name = "LuminaTV"
include(":app")
