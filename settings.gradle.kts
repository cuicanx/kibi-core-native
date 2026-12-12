pluginManagement {
    repositories {
        // 国内镜像优先：Gradle 插件门户与 Maven Central 在国内经常超时/429
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        maven("https://maven.aliyun.com/repository/public")
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "kibi-core"
