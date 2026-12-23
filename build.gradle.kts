import java.io.File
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

/** Windows 标准环境变量；净化环境时只保留这些。 */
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

val runDir = layout.projectDirectory.dir("run").asFile

/**
 * 把当前 daemon 真实的环境变量落盘（纯进程内操作，不会失败）。
 *
 * Gradle 会把客户端（IDE 终端）的环境变量整体传给 daemon，再传给子进程。
 * 这份快照用于排查「子进程启动即 exit 5」这类环境相关问题。
 */
fun writeEnvSnapshot(file: File): File {
    file.parentFile.mkdirs()
    file.writeText(
        System.getenv().entries
            .sortedBy { it.key }
            .joinToString("\n") { "${it.key}=${it.value}" }
    )
    return file
}

/**
 * 用指定环境变量启动一个子进程并等待结束，返回退出码。
 * stdin 立即 EOF（避免 JLine 在非交互终端无限打印 `>`），stdout/stderr 直接继承控制台。
 */
fun runChild(command: List<String>, env: Map<String, String>, workingDir: File): Int {
    val builder = ProcessBuilder(command)
    builder.directory(workingDir)
    builder.environment().clear()
    builder.environment().putAll(env)
    builder.redirectInput(ProcessBuilder.Redirect.PIPE)
    builder.redirectOutput(ProcessBuilder.Redirect.INHERIT)
    builder.redirectError(ProcessBuilder.Redirect.INHERIT)
    val process = builder.start()
    process.outputStream.close()
    return process.waitFor()
}

tasks.register("dumpEnv") {
    val out = File(runDir, "client-env.txt")
    outputs.upToDateWhen { false }
    doLast {
        val file = writeEnvSnapshot(out)
        logger.lifecycle("环境变量快照已写出：${file.absolutePath}（共 ${System.getenv().size} 个）")
    }
}

tasks.runServer {
    // 与 RebarIllumination 保持一致：不要清空 run/plugins，方便本地放调试插件。
    downloadPlugins {
        github("pylonmc", "rebar", rebarVersion, "rebar-$rebarVersion.jar")
    }

    maxHeapSize = "2G"
    minecraftVersion("26.3")
    // 直接使用本地缓存的 Paperclip jar，跳过 run-paper 的联网版本检查。
    val cachedPaperclip = gradle.gradleUserHomeDir.resolve("caches/run-task-jars/paper/jars/26.3/277.jar")
    if (cachedPaperclip.isFile) {
        runJar(cachedPaperclip)
    }
    // run-paper 会把 Gradle daemon 的 stdin 传给服务器；非交互终端下立即 EOF，
    // JLine 捕获 EndOfFileException 后无限循环打印 `>` 刷屏。关闭 JLine 回退到 BufferedReader。
    jvmArgs("-Dterminal.jline=false")

    doFirst {
        // run-paper 会把 Gradle daemon 的 stdin 传给服务器；非交互终端下立即 EOF。
        System.setIn(InputStream.nullInputStream())
    }

    // 兜底：某些 IDE 终端（VSCode 集成终端等）下，子进程会在启动阶段「静默退出」
    // （无任何输出，退出码 5 = Windows ERROR_ACCESS_DENIED）。
    // 依次尝试：原环境 → 净化环境（去掉 =C:/=D: 魔法变量与 IDE 注入变量）→
    // 净化环境 + javaw.exe（GUI 子系统，不会去挂接父进程的控制台）。
    isIgnoreExitValue = true
    val serverTask = this
    doLast {
        val firstExit = serverTask.executionResult.get().exitValue
        if (firstExit == 0) return@doLast

        val javaExe = serverTask.javaLauncher.get().executablePath.asFile.absolutePath
        val javawExe = File(javaExe).parentFile.resolve("javaw.exe").takeIf { it.isFile }?.absolutePath
        val command = listOf(javaExe) + serverTask.allJvmArgs + serverTask.args.orEmpty()
        val workingDir = serverTask.workingDir
        val tmpDir = File(runDir, ".tmp").also { it.mkdirs() }

        val inherited = System.getenv()
        val cleaned = inherited
            .filterKeys { it.isNotEmpty() && !it.startsWith("=") && it.uppercase() in STANDARD_ENV_VARS }
            .toMutableMap()
            .apply {
                put("TEMP", tmpDir.absolutePath)
                put("TMP", tmpDir.absolutePath)
            }

        val attempts = mutableListOf<Triple<String, List<String>, Map<String, String>>>()
        attempts += Triple("原环境", command, inherited)
        attempts += Triple("净化环境", command, cleaned)
        if (javawExe != null) {
            attempts += Triple("净化环境 + javaw（不挂接控制台）", listOf(javawExe) + command.drop(1), cleaned)
        }

        var lastExit = firstExit
        val results = mutableListOf<Pair<String, Int>>()
        for ((label, cmd, env) in attempts) {
            logger.lifecycle("runServer 子进程退出码 $firstExit（无输出即退出），改用「$label」重试…")
            lastExit = runChild(cmd, env, workingDir)
            results += label to lastExit
            if (lastExit == 0) return@doLast
        }

        // 全部失败：落盘诊断信息，便于定位。
        val diag = File(runDir, "runServer-diagnostics.txt")
        writeEnvSnapshot(File(runDir, "client-env.txt"))
        diag.writeText(
            buildString {
                appendLine("runServer 启动失败诊断")
                appendLine("首次退出码: $firstExit")
                results.forEach { (label, code) -> appendLine("重试[$label] 退出码: $code") }
                appendLine("java:  $javaExe")
                appendLine("javaw: ${javawExe ?: "(不存在)"}")
                appendLine("工作目录: $workingDir")
                appendLine("环境变量快照: ${File(runDir, "client-env.txt").absolutePath}")
            }
        )
        throw GradleException(
            "runServer 失败：子进程退出码 $firstExit，所有重试方式均失败（最后一次 $lastExit）。"
                + "诊断信息见 ${diag.absolutePath}。"
        )
    }
}
