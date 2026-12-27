import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.jvm.tasks.Jar
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    java
    idea
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("gg.essential.loom") version "0.10.0.5"
    id("dev.architectury.architectury-pack200") version "0.1.3"
}

val kotlinVersion = property("kotlin_version") as String

base {
    archivesName.set("Oxygen")
}
group = "org.oxygen"
version = project.findProperty("oxygenVersion") ?: "20261228"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(8))
}

kotlin {
    jvmToolchain(8)
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
}

tasks.withType<KotlinCompile> {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
    }
}

sourceSets {
    named("main") {
        java.srcDirs("src/main/java")
    }
}

loom {
    forge {
        pack200Provider.set(dev.architectury.pack200.java.Pack200Adapter())
        mixinConfig("mixins.oxygen.json")
        accessTransformer(file("src/main/resources/oxygen_at.cfg"))
    }
    mixin {
        defaultRefmapName.set("mixins.oxygen.refmap.json")
    }
    runConfigs {
        "client" {
            isIdeConfigGenerated = true
            // Forge 1.8.9 + Netty 4.0.23: EmbeddedChannel.writeOutbound() has `assert future.isDone()`,
            // which fires as soon as assertions are enabled (IDEA Debug / -ea) and crashes on world
            // join (FMLNetworkHandler.makeEntitySpawnAdjustment). Disable assertions for netty only.
            vmArg("-da:io.netty...")
            programArgs(
                "--tweakClass", "org.spongepowered.asm.launch.MixinTweaker",
                "--mixin", "mixins.oxygen.json"
            )
        }
        "server" {
            vmArg("-da:io.netty...")
        }
    }
}

repositories {
    mavenCentral()
    maven("https://repo.spongepowered.org/repository/maven-public/")
}

val include: Configuration by configurations.creating
val nested: Configuration by configurations.creating

configurations {
    getByName("implementation").extendsFrom(include)
}

dependencies {
    minecraft("com.mojang:minecraft:1.8.9")
    mappings("de.oceanlabs.mcp:mcp_stable:22-1.8.9")
    forge("net.minecraftforge:forge:1.8.9-11.15.1.2318-1.8.9")

    val mixinDependency = add("include", "org.spongepowered:mixin:0.7.11-SNAPSHOT") as ModuleDependency
    mixinDependency.isTransitive = false
    listOf("guava", "commons-io", "gson", "launchwrapper", "log4j-core", "slf4j-api").forEach {
        mixinDependency.exclude(module = it)
    }

    add("nested", "org.jetbrains.kotlin:kotlin-stdlib-jdk8:$kotlinVersion")
    add("nested", "javassist:javassist:3.12.1.GA")

    // Compose runtime (Java 8-compatible last version: 1.7.3). No Compose UI / foundation / Skiko.
    val composeRuntime = "org.jetbrains.compose.runtime:runtime-desktop:1.7.3"
    implementation(composeRuntime)
    add("nested", composeRuntime)
    // Drop the Kotlin Multiplatform metadata-only jar; the JVM artifacts provide all classes.
    // Do NOT exclude `kotlinx-coroutines-core`: since 1.7 it resolves through Gradle module metadata
    // to `kotlinx-coroutines-core-jvm`, and excluding the umbrella module drops the JVM jar that
    // ComposeHost needs (`kotlinx.coroutines.SupervisorKt`) from META-INF/jar.
    configurations.named("nested") {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-common")
    }

    add("include", fileTree("libs") { include("*.jar") })
    testImplementation("org.jetbrains.kotlin:kotlin-test")
}

val manifestAttributes = mapOf(
    "FMLCorePlugin" to "org.oxygen.injection.MixinLoader",
    "FMLCorePluginContainsFMLMod" to "true",
    "ForceLoadAsMod" to "true",
    "MixinConfigs" to "mixins.oxygen.json",
    "TweakClass" to "org.spongepowered.asm.launch.MixinTweaker",
    "TweakOrder" to "0",
    "FMLAT" to "oxygen_at.cfg"
)

tasks.jar {
    from(include.map { if (it.isDirectory) it else zipTree(it) }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/MANIFEST.MF")
        exclude("META-INF/maven/**")
        exclude("META-INF/versions/**")
        exclude("org/apache/**")
        exclude("org/junit/**")
        exclude("META-INF/*.kotlin_module")
    }
    into("META-INF/jar") {
        from(nested) {
            // KMP metadata jar (0 classes); the JVM classes come from kotlinx-coroutines-core-jvm.
            exclude { it.name.startsWith("kotlinx-coroutines-core-") && !it.name.startsWith("kotlinx-coroutines-core-jvm-") }
        }
    }
    manifest.attributes(manifestAttributes)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

// Loom 0.10.0.5 的 RemapJarTask 同时带有 doTask（tiny-remapper 直接写 archiveFile）和 Jar 默认的 copy 动作
// （源集为空 -> 只产出 MANIFEST）；Gradle 8 下 copy 排在 doTask 之后，会把 remap 好的 jar 覆盖成空包。
// 这里移除默认 copy 动作，只保留 doTask 的输出。
tasks.named<net.fabricmc.loom.task.RemapJarTask>("remapJar") {
    val taskActions = actions
    if (taskActions.size >= 2) {
        taskActions.removeAt(taskActions.size - 1)
    }
}

tasks.named<ProcessResources>("processResources") {
    inputs.property("version", project.version)
    inputs.property("mcversion", "1.8.9")

    filesMatching("mcmod.info") {
        expand(mapOf("version" to project.version, "mcversion" to "1.8.9"))
    }

    rename("(.+_at.cfg)", "META-INF/\$1")
}

tasks.register("printCp") {
    doLast {
        println("CP=" + sourceSets["main"].runtimeClasspath.asPath)
    }
}

// Loom 0.10.0.5 的 RunGameTask 覆写了已废弃的 JavaExec.getMain() 且没有注解，Gradle 8.8+
// 的任务属性校验会让 `gradlew runClient` 直接失败（IDEA 生成的运行配置不经过该 Gradle 任务，因此不受影响）。
// Gradle 不允许同名替换已注册的任务，这里保留 Loom 的 runConfigs（launch.cfg / remapClasspath / IDE 配置仍由它生成），
// 额外注册一个等价的普通 JavaExec 任务 `runDevClient`；gradlew-jdk8.cmd 会把 runClient 参数转发到该任务。
afterEvaluate {
    val loomRun = tasks.findByName("runClient") as? net.fabricmc.loom.task.RunGameTask ?: return@afterEvaluate
    val runMain = loomRun.main
    val runArgs = loomRun.args?.toList() ?: emptyList()
    val runJvmArgs = loomRun.jvmArgs?.toList() ?: emptyList()
    val runClasspath = loomRun.classpath
    tasks.register("runDevClient", JavaExec::class.java) {
        group = "loom"
        description = "Runs the Minecraft client (plain JavaExec workaround for Loom 0.10.0.5 on Gradle 8.x)"
        mainClass.set(runMain)
        classpath = runClasspath
        args = runArgs
        jvmArgs(runJvmArgs)
        enableAssertions = false // runJvmArgs already carries -da:io.netty... from loom.runConfigs
        System.getenv("OXYGEN_WIDTH")?.takeIf { it.isNotBlank() }?.let { args("--width", it) }
        System.getenv("OXYGEN_HEIGHT")?.takeIf { it.isNotBlank() }?.let { args("--height", it) }
        if (System.getenv("OXYGEN_FULLSCREEN") == "true") {
            args("--fullscreen")
        }
        javaLauncher.set(javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(8))
        })
        workingDir = file("run")
    }
}
