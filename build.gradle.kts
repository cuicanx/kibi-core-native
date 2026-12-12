plugins {
    id("java")
    id("com.gradleup.shadow") version "9.4.1"
}

group = "com.kibicraft"
version = "1.0.0"

repositories {
    // 阿里云公共镜像：规避 Maven Central 429 限流（CI 上高频触发）
    maven("https://maven.aliyun.com/repository/public")
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-public/")
    maven("https://repo.opencollab.dev/main/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly("com.github.retrooper:packetevents-spigot:2.15.0")
    // Geyser API + Cumulus forms are shaded into Geyser-Spigot; compileOnly is enough.
    // 排除 text-serializer-nbt：该传递依赖仓库偶发同步失败，且编译期用不到（运行期由 Geyser 提供）。
    compileOnly("org.geysermc.geyser:core:2.12.1-SNAPSHOT") {
        exclude(group = "org.geysermc.mcprotocollib", module = "text-serializer-nbt")
    }
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

tasks.shadowJar {
    archiveFileName = "kibi-core.jar"
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
}
