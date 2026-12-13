import groovy.json.JsonBuilder
import groovy.json.JsonSlurper

plugins {
    id("java-library")
    id("maven-publish")
    id("mod-plugin")
}

repositories {
    mavenLocal()
    mavenCentral()
    gradlePluginPortal()
}

group = modMavenGroup
version = fullProjectVersion

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
}

base {
    archivesName.set("$modArchivesBaseName-versionpack")
}

val targetVersions = setOf("26.1.2", "26.2", "26.3")
val fabricSubprojects = rootProject.subprojects.filter { it.name in targetVersions }

fabricSubprojects.forEach {
    evaluationDependsOn(":${it.name}")
}

tasks {
    val collectSubModules by registering {
        val destDir = layout.buildDirectory.dir("tmp/submods/META-INF/jars")

        outputs.upToDateWhen { false }

        dependsOn(fabricSubprojects.map { it.tasks.named("build") })

        doLast {
            val destDirFile = destDir.get().asFile
            destDirFile.deleteRecursively()
            destDirFile.mkdirs()

            fabricSubprojects.forEach { sub ->
                val subDir = sub.projectDir.resolve("build/libs")
                if (subDir.exists() && subDir.isDirectory) {
                    val jars = subDir.listFiles()?.filter { it.extension == "jar" } ?: return@forEach
                    val latestJar = jars.maxByOrNull { it.lastModified() } ?: return@forEach
                    latestJar.copyTo(destDirFile.resolve(latestJar.name), overwrite = true)
                    println("Copied: ${latestJar.name}")
                }
            }
        }
    }

    named<Jar>("jar") {
        dependsOn(collectSubModules)
        dependsOn("processResources")

        from(rootProject.file("LICENSE"))
        from(layout.buildDirectory.dir("tmp/submods"))
    }

    named<ProcessResources>("processResources") {
        dependsOn(collectSubModules)

        doLast {
            val jarsDir = layout.buildDirectory.dir("tmp/submods/META-INF/jars").get().asFile
            val jars = jarsDir.listFiles()
                ?.filter { it.extension == "jar" }
                ?.map { mapOf("file" to "META-INF/jars/${it.name}") }
                ?: emptyList()

            val minecraftVersions = fabricSubprojects.mapNotNull { sub ->
                try {
                    sub.property("minecraft_dependency") as? String
                } catch (e: Exception) {
                    null
                }
            }.distinct()

            val jsonFile = layout.buildDirectory.file("resources/main/fabric.mod.json").get().asFile
            if (jsonFile.exists()) {
                val json = JsonSlurper().parse(jsonFile) as MutableMap<String, Any>
                json["jars"] = jars
                (json["depends"] as? MutableMap<String, Any>)?.put("minecraft", minecraftVersions)
                jsonFile.writeText(JsonBuilder(json).toPrettyString())

                println("JAR files: ${jars.size}, Minecraft: $minecraftVersions")
            }
        }
    }
}

// ==================== 编译默认输出 ====================
// 三版本合一的 ZzYoK 成品 jar 固定输出到当前用户桌面。
// 仅在明确执行 wrapper jar/build 后输出；项目内构建产物照旧保留。
val wrapperJarFile = tasks.named<Jar>("jar").flatMap { it.archiveFile }

val deploy = tasks.register("deploy") {
    group = "build"
    description = "把三版本合一的 ZzYoK 成品 jar 输出到当前用户桌面"
    dependsOn("jar")

    // 桌面可能含被游戏占用的旧包，不声明整个目录为 output，避免目录快照与重叠校验。
    val jarProvider = wrapperJarFile
    doLast {
        val dest = file(System.getProperty("user.home")).resolve("Desktop/litematica-printer-26.1-26.3-ZzYoK.jar")
        jarProvider.get().asFile.copyTo(dest, overwrite = true)
        logger.lifecycle("成品 jar 已输出: ${dest.absolutePath}")
    }
}

tasks.named<Jar>("jar") {
    finalizedBy(deploy)
}
