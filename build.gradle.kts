import java.io.FileOutputStream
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

/** Windows 标准环境变量；不在此列表中的变量都会被视为 IDE 注入并用空值覆盖。 */
val STANDARD_ENV_VARS = setOf(
    "PATH", "SYSTEMROOT", "WINDIR", "TEMP", "TMP", "USERPROFILE", "APPDATA",
    "LOCALAPPDATA", "PROGRAMFILES", "PROGRAMFILES(X86)", "PROGRAMDATA",
    "COMMONPROGRAMFILES", "COMMONPROGRAMFILES(X86)", "HOMEDRIVE", "HOMEPATH",
    "USERNAME", "USERDOMAIN", "COMPUTERNAME", "COMSPEC", "PATHEXT", "OS",
    "PROCESSOR_ARCHITECTURE", "PROCESSOR_LEVEL", "PROCESSOR_IDENTIFIER",
    "PROCESSOR_REVISION", "NUMBER_OF_PROCESSORS", "JAVA_HOME", "PUBLIC",
    "ALLUSERSPROFILE", "SYSTEMDRIVE", "PSMODULEPATH", "LANG", "TERM",
    "REGIONCODE", "DRIVERDATA", "ONEDRIVE", "ONEDRIVECONSUMER", "PLATFORMCODE",
    "ONLINESERVICES", "USERDOMAIN_ROAMINGPROFILE", "SESSIONNAME", "LOGONSERVER",
)

/**
 * 把 Gradle 即将传给子进程的环境变量落盘到 `run/client-env.txt`。
 *
 * Gradle 会把客户端（IDE 终端）的环境变量整体继承给子进程，这份快照用于：
 * 1. 在 runServer 启动前识别并覆盖 IDE 注入的变量；
 * 2. 排查「java.exe 启动即 exit 5」时查看真实的环境变量。
 */
val serverEnvDump = tasks.register("dumpServerEnv", Exec::class) {
    val envFile = File(layout.projectDirectory.dir("run").asFile, "client-env.txt")
    outputs.upToDateWhen { false }
    onlyIf { org.gradle.internal.os.OperatingSystem.current().isWindows }
    doFirst {
        envFile.parentFile.mkdirs()
        standardOutput = FileOutputStream(envFile)
    }
    commandLine("cmd", "/c", "set")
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

    // Gradle 会把客户端（IDE 终端）的环境变量整体继承给 JavaExec 子进程，
    // 且任务自身的 environment 只会「覆盖同名变量」、无法删除继承来的变量。
    // 这里先把客户端环境变量落盘，再把其中的非标准变量统一用空值覆盖。
    dependsOn(serverEnvDump)
    doFirst {
        // run-paper 会把 Gradle daemon 的 stdin 传给服务器；非交互终端下立即 EOF。
        System.setIn(InputStream.nullInputStream())

        // 把临时目录固定到工程内的可写目录，避免继承到不可写 / 被占用的 TEMP/TMP
        // （JNA 解压 jnidispatch.dll 到该目录，失败会直接抛 UnsatisfiedLinkError）。
        val tmpDir = File(layout.projectDirectory.dir("run").asFile, ".tmp")
        tmpDir.mkdirs()

        val overrides = mutableMapOf<String, Any>()
        val envFile = File(layout.projectDirectory.dir("run").asFile, "client-env.txt")
        if (envFile.isFile) {
            envFile.readLines().forEach { line ->
                val name = line.substringBefore('=')
                // 跳过空名与 =C: / =D: 这类 cmd 的隐藏变量（Windows 通用，无害）。
                if (name.isEmpty() || name.startsWith("=")) return@forEach
                when (name.uppercase()) {
                    "TEMP", "TMP" -> overrides[name] = tmpDir.absolutePath
                    in STANDARD_ENV_VARS -> Unit
                    else -> overrides[name] = ""
                }
            }
        }
        if (overrides.isNotEmpty()) {
            setEnvironment(overrides)
            logger.lifecycle("已处理 ${overrides.size} 个环境变量（完整列表见 run/client-env.txt）")
        }
    }

    // 兜底：某些 IDE 终端下 java.exe 会在 JVM 初始化阶段「静默退出」（无任何输出，退出码 5），
    // 属于环境相关的偶发问题。首次失败时用 ProcessBuilder 以「净化后的环境」按相同命令行重试一次。
    isIgnoreExitValue = true
    val serverTask = this
    doLast {
        val exitValue = serverTask.executionResult.get().exitValue
        if (exitValue == 0) return@doLast

        logger.lifecycle("runServer 子进程退出码 $exitValue（无输出即退出），以净化环境重试一次…")
        val javaExe = serverTask.javaLauncher.get().executablePath.asFile.absolutePath
        val command = listOf(javaExe) + serverTask.allJvmArgs + serverTask.args.orEmpty()
        val tmpDir = File(layout.projectDirectory.dir("run").asFile, ".tmp").also { it.mkdirs() }

        val builder = ProcessBuilder(command)
        builder.directory(serverTask.workingDir)
        builder.redirectOutput(ProcessBuilder.Redirect.INHERIT)
        builder.redirectError(ProcessBuilder.Redirect.INHERIT)
        builder.redirectInput(ProcessBuilder.Redirect.PIPE)

        // 真正净化环境：ProcessBuilder 可以「删除」继承来的变量（Gradle 的 environment 只能覆盖）。
        val env = builder.environment()
        env.keys.toList().forEach { key ->
            if (key.isEmpty() || key.startsWith("=") || key.uppercase() !in STANDARD_ENV_VARS) {
                env.remove(key)
            }
        }
        env["TEMP"] = tmpDir.absolutePath
        env["TMP"] = tmpDir.absolutePath

        val process = builder.start()
        process.outputStream.close() // stdin 立即 EOF，避免 JLine 在非交互终端刷屏
        val retryExit = process.waitFor()
        if (retryExit != 0) {
            throw GradleException(
                "runServer 失败：子进程退出码 $exitValue，重试后仍为 $retryExit。"
                    + "请检查 run/client-env.txt 与 run/logs/ 下的日志。"
            )
        }
    }
}
