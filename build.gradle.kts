plugins {
    java
    kotlin("jvm") version "2.3.0"
    idea
    id("com.gradleup.shadow") version "9.2.2"
    id("net.minecrell.plugin-yml.bukkit") version "0.6.0"
    id("xyz.jpenilla.run-paper") version "3.0.2"
}

group = project.properties["group"]!!

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc"
    }
    // Rebar 以 api 方式传递依赖 InvUI，缺少该仓库会导致 compileClasspath 解析失败。
    maven("https://repo.xenondevs.xyz/releases") {
        name = "InvUI"
    }
}

val rebarVersion = project.properties["rebar.version"] as String

dependencies {
    // 固定具体构建号，保证不同机器/CI 的编译结果可复现。
    compileOnly("io.papermc.paper:paper-api:26.3.build.278-stable")
    compileOnly("io.github.pylonmc:rebar:$rebarVersion")
    // 版本由 kotlin("jvm") 插件提供。
    compileOnly(kotlin("stdlib"))
    // Paper 26.3.build.278-stable 自带 Netty 4.2.16.Final；这里只用于消音器的出站声音数据包拦截，不打进插件包。
    compileOnly("io.netty:netty-transport:4.2.16.Final")
}

idea {
    module {
        isDownloadJavadoc = true
        isDownloadSources = true
    }
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

kotlin {
    compilerOptions {
        javaParameters = true
    }
}

tasks.shadowJar {
    archiveClassifier = ""
}

bukkit {
    name = project.name
    main = project.properties["main-class"] as String
    version = project.version.toString()
    apiVersion = "26.3"
    depend = listOf("Rebar")
    load = net.minecrell.pluginyml.bukkit.BukkitPluginDescription.PluginLoadOrder.STARTUP
}

tasks.runServer {
    // 与 RebarIllumination 保持一致：不要清空 run/plugins，方便本地放调试插件。
    downloadPlugins {
        github("pylonmc", "rebar", rebarVersion, "rebar-$rebarVersion.jar")
    }

    maxHeapSize = "2G"
    minecraftVersion("26.3")
}
