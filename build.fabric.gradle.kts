@file:Suppress("UnstableApiUsage")

import org.gradle.kotlin.dsl.project

plugins {
    id("mod-plugin")
    id("maven-publish")
    id("net.fabricmc.fabric-loom")
    id("com.replaymod.preprocess")
}

version = fullProjectVersion
group = modMavenGroup

repositories {
    maven(uri("$rootDir/.localrepo")) { name = "LocalHack" }

    // 26.3 的平台库（LWJGL 3.4.3 / netty 4.2.16）本地 Gradle 缓存里没有，直接复用 Axolotl 已下载好的 maven 目录
    if (mcVersionInt >= 260300) {
        maven(uri("file:///D:/Axolotl/Roaming/red.ghs.axolotl/meta/libraries")) {
            name = "AxolotlLibraries"
            metadataSources { artifact() }
            content {
                includeGroup("org.lwjgl")
                includeGroup("io.netty")
                includeGroup("com.mojang")
                includeGroup("org.joml")
            }
        }
    }
    maven("https://maven.fabricmc.net") { name = "FabricMC" }
    maven("https://maven.fallenbreath.me/releases") { name = "FallenBreath" }
    maven("https://api.modrinth.com/maven") { name = "Modrinth" }
    maven("https://www.cursemaven.com") { name = "CurseMaven" }
    maven("https://maven.terraformersmc.com/releases") { name = "TerraformersMC" } // ModMenu 源
    maven("https://maven.nucleoid.xyz") { name = "Nucleoid" }  // ModMenu依赖 Text Placeholder API
    maven("https://masa.dy.fi/maven") { name = "Masa" }
    maven("https://masa.dy.fi/maven/sakura-ryoko") { name = "SakuraRyoko" }
    maven("https://maven.shedaniel.me") { name = "Shedaniel" }  // Cloth API/Config 官方源
    maven("https://maven.isxander.dev/releases") { name = "XanderReleases" }
    maven("https://maven.jackf.red/releases") { name = "Jackfred" }   // JackFredLib 依赖
    maven("https://maven.blamejared.com") { name = "BlameJared" }   // Searchables 配置库
    maven("https://maven.kyrptonaught.dev") { name = "Kyrptonaught" }   // KyrptConfig 依赖
    maven("https://staging.alexiil.uk/maven/") { name = "CottonMC" }   // LibGui 依赖
    maven("https://jitpack.io") { name = "Jitpack" }
    maven("https://mvnrepository.com/artifact/com.belerweb/pinyin4j") { // 拼音库
        name = "Pinyin4j"
        content {
            includeGroupAndSubgroups("com.belerweb")
        }
    }

    // pkg.github.com. needs authentication(system environment)
    // GH_USERNAME 和 GH_TOKEN 需要在系统环境变量中设置(windows) Github可设置自己用户名 也可以使用默认GITHUB_TOKEN( github-actions[bot] )
    maven { // JackFredLib ponuing
        url = uri("https://maven.pkg.github.com/ponuing/JackFredLib")
        credentials {
            username = System.getenv("GH_USERNAME")?: "github-actions[bot]"
            password = System.getenv("GH_TOKEN")?: System.getenv("GITHUB_TOKEN")
        }
    }
    maven { // ChestTracker ponuing
        url = uri("https://maven.pkg.github.com/ponuing/ChestTracker")
        credentials {
            username = System.getenv("GH_USERNAME")?: "github-actions[bot]"
            password = System.getenv("GH_TOKEN")?: System.getenv("GITHUB_TOKEN")
        }
    }
    maven { // WhereIsIt ponuing
        url = uri("https://maven.pkg.github.com/ponuing/WhereIsIt")
        credentials {
            username = System.getenv("GH_USERNAME")?: "github-actions[bot]"
            password = System.getenv("GH_TOKEN")?: System.getenv("GITHUB_TOKEN")
        }
    }
}

// https://github.com/FabricMC/fabric-loader/issues/783
configurations.all {
    resolutionStrategy {
        force("net.fabricmc:fabric-loader:$fabricLoaderVersion")
        force("com.terraformersmc:modmenu:${prop("modmenu")}")
        force("maven.modrinth:malilib:${prop("malilib_dependency")}")
        force("maven.modrinth:litematica:${prop("litematica_dependency")}")
        force("maven.modrinth:tweakeroo:${prop("tweakeroo_dependency")}")
    }
}

if (mcVersionInt >= 260300) {
    // PCL2 只下载了 Windows 用得到的库，linux/osx 的 netty 原生库本地没有；编译用不到，排除掉
    configurations.configureEach {
        exclude(group = "io.netty", module = "netty-transport-native-epoll")
        exclude(group = "io.netty", module = "netty-transport-native-kqueue")
    }
}

dependencies {
    minecraft("com.mojang:minecraft:$mcVersion")
    implementation("net.fabricmc:fabric-loader:$fabricLoaderVersion")
    implementation("net.fabricmc.fabric-api:fabric-api:$fabricApiVersion")
    implementation("com.belerweb:pinyin4j:${prop("pinyin_version")}")?.let { include(it) }
    implementation("com.terraformersmc:modmenu:${prop("modmenu")}")

    // Masa
    if (mcVersionInt >= 260200) {   // 26.2 起 sakura-ryoko 的源不可达，改走 Modrinth 源
        implementation("maven.modrinth:malilib:${prop("malilib_dependency")}")
        implementation("maven.modrinth:litematica:${prop("litematica_dependency")}")
        implementation("maven.modrinth:tweakeroo:${prop("tweakeroo_dependency")}")
    } else {
        implementation("fi.dy.masa.malilib:${prop("malilib")}")
        implementation("fi.dy.masa.litematica:${prop("litematica")}")
        implementation("fi.dy.masa.tweakeroo:${prop("tweakeroo")}")
    }

    // 箱子追踪相关（源码未引用，全部移除以免拉取失败）
}

loom {
    val commonVmArgs = listOf("-Dmixin.debug.export=true", "-Dmixin.debug.verbose=true", "-Dmixin.env.remapRefMap=true")
    val programArgs = listOf("--width", "1280", "--height", "720", "--username", "PrinterTest")
    runs {
        named("client") {
            ideConfigGenerated(true)
            vmArgs(commonVmArgs)
            programArgs(programArgs)
            runDir = "../../run/client"
        }
    }
}

tasks {
    register<Copy>("buildAndCollect") {
        group = "build"
        from(jar.map { it.archiveFile })
        into(rootProject.layout.buildDirectory.file("libs/${project.property("mod_version")}"))
        dependsOn("build")
    }
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])
            artifactId = modId
            version = modVersion
        }
    }
    repositories {
        mavenLocal()
        maven {
            url = uri("$rootDir/publish")
        }
    }
}