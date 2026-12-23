import java.io.InputStream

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
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")
    compileOnly("io.github.pylonmc:rebar:$rebarVersion")
    // 版本由 kotlin("jvm") 插件提供。
    compileOnly(kotlin("stdlib"))
    // Paper 服务端自带 Netty；这里只用于消音器的出站声音数据包拦截，不打进插件包。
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
    // 直接使用本地缓存的 Paperclip jar，跳过 run-paper 的联网版本检查；
    // VSCode Gradle 扩展（Tooling API）下偶发的 exit 5 即发生在联网检查阶段。
    val cachedPaperclip = gradle.gradleUserHomeDir.resolve("caches/run-task-jars/paper/jars/26.3/277.jar")
    if (cachedPaperclip.isFile) {
        runJar(cachedPaperclip)
    }
    // run-paper 会把 Gradle daemon 的 stdin 传给服务器；非交互终端下立即 EOF，
    // JLine 捕获 EndOfFileException 后无限循环打印 `>` 刷屏。关闭 JLine 回退到 BufferedReader。
    jvmArgs("-Dterminal.jline=false")
    // Gradle daemon 会把客户端（VSCode 终端）的环境变量传给 JavaExec 子进程；
    // VSCode 注入的 VSCODE_* / EFC_* / =C: 等变量会使 java.exe 在 JVM 初始化前
    // 直接以 exit code 5 退出且无任何输出。仅保留服务端运行必需的系统变量。
    doFirst {
        System.setIn(InputStream.nullInputStream())
        val keep = setOf(
            "PATH", "SYSTEMROOT", "WINDIR", "TEMP", "TMP", "USERPROFILE", "APPDATA",
            "LOCALAPPDATA", "PROGRAMFILES", "PROGRAMFILES(X86)", "PROGRAMDATA",
            "COMMONPROGRAMFILES", "COMMONPROGRAMFILES(X86)", "HOMEDRIVE", "HOMEPATH",
            "USERNAME", "USERDOMAIN", "COMPUTERNAME", "COMSPEC", "PATHEXT", "OS",
            "PROCESSOR_ARCHITECTURE", "NUMBER_OF_PROCESSORS", "JAVA_HOME", "PUBLIC",
            "ALLUSERSPROFILE"
        )
        setEnvironment(environment.filterKeys { it.uppercase() in keep })
    }
}
