/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to you under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import com.github.vlsi.gradle.properties.dsl.lastEditYear
import com.github.vlsi.gradle.release.RepositoryType
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import java.io.IOException
import java.util.Properties

plugins {
    id("build-logic.root-build")
    id("com.github.vlsi.stage-vote-release")
}

fun Project.boolProp(name: String) =
    findProperty(name)
        // Project properties include tasks, extensions, etc, and we want only String properties
        // We don't want to use "task" as a boolean property
        ?.let { it as? String }
        ?.equals("false", ignoreCase = true)?.not()

// Release candidate index
val String.v: String get() = rootProject.extra["$this.version"] as String
version = "jmeter".v + releaseParams.snapshotSuffix

allprojects {
    group = "org.apache.jmeter"
    version = rootProject.version
}

val platformProjects by extra {
    setOf(
        projects.src.bom,
        projects.src.bomThirdparty,
    ).mapTo(mutableSetOf()) { it.dependencyProject }
}

val notPublishedProjects by extra {
    listOf(
        projects.jmeter,
        projects.src,
        projects.src.bshclient,
        projects.src.dist,
        projects.src.distCheck,
        projects.src.examples,
        projects.src.extension,
        projects.src.extension.assertions,
        projects.src.extension.config,
        projects.src.extension.control,
        projects.src.extension.extractor,
        projects.src.extension.giteeFunctions,
        projects.src.extension.protocolGit,
        projects.src.extension.protocolHttpud,
        projects.src.extension.protocolS3,
        projects.src.extension.threads,
        projects.src.extension.util,
        projects.src.extension.visualizers,
        projects.src.extension.casutg,
        projects.src.generator,
        projects.src.licenses,
        projects.src.protocol,
        projects.src.release,
        projects.src.testkit,
        projects.src.testkitWiremock,
        projects.src.testServices,
    ).mapTo(mutableSetOf()) { it.dependencyProject }
}

val publishedProjects by extra {
    allprojects - notPublishedProjects
}

notPublishedProjects.forEach { project ->
    if (project != rootProject) {
        project.plugins.withId("maven-publish") {
            throw IllegalStateException(
                "Project ${project.path} is listed in notPublishedProjects, however it has maven-publish plugin applied. " +
                    "Please remove maven-publish plugin (e.g. replace build-logic.jvm-published-library with build-logic.jvm-library) or " +
                    "move the project to the list of published ones"
            )
        }
    }
}

publishedProjects.forEach {project ->
    project.afterEvaluate {
        if (!pluginManager.hasPlugin("maven-publish")) {
            throw IllegalStateException(
                "Project ${project.path} is listed in publishedProjects, however it misses maven-publish plugin. " +
                    "Please add maven-publish plugin (e.g. replace build-logic.jvm-library with build-logic.jvm-published-library) or " +
                    "move the project to the list of notPublishedProjects"
            )
        }
    }
}

val displayVersion by extra {
    val buildTag = rootProject.extra["jmeter.build.tag"] as? String
    if (buildTag.isNullOrBlank()) "jmeter".v else "jmeter".v + " " + buildTag
}

println("Building JMeter $version")

fun reportsForHumans() = !(System.getenv()["CI"]?.toBoolean() ?: boolProp("CI") ?: false)

val lastEditYear by extra(lastEditYear().toString())


tasks.validateBeforeBuildingReleaseArtifacts {
    dependsOn(tasks.rat)
}

releaseArtifacts {
    fromProject(projects.src.dist.dependencyProject.path)
    previewSite {
        into("rat")
        from(tasks.rat) {
            filteringCharset = "UTF-8"
            // XML is not really interesting for now
            exclude("rat-report.xml")
            // RAT reports have absolute paths, and we don't want to expose them
            filter { str: String -> str.replace(rootDir.absolutePath, "") }
        }
    }
}

releaseParams {
    tlp.set("JMeter")
    releaseTag.set("rel/v${project.version}")
    rcTag.set(rc.map { "v${project.version}-rc$it" })
    svnDist {
        // All the release versions are put under release/jmeter/{source,binary}
        releaseFolder.set("release/jmeter")
        releaseSubfolder.apply {
            put(Regex("_src\\."), "source")
            put(Regex("."), "binaries")
        }
        staleRemovalFilters {
            excludes.add(Regex("release/.*/HEADER\\.html"))
        }
    }
    nexus {
        if (repositoryType.get() == RepositoryType.PROD) {
            // org.apache.jmeter at repository.apache.org
            stagingProfileId.set("4d29c092016673")
        }
    }
}

// ============================================================
// 二次开发插件打包（自动发现 src/extension/ 下所有子模块）
//   ./gradlew listPluginDeps
//   ./gradlew packagePlugins
//   ./gradlew deployModule -Pmodule=:src:extension:protocol-httpud   # 只部署改动模块；省略 -Pmodule 则全量
// 新增模块只需在 settings.gradle.kts / build.gradle.kts / dist 注册即可自动生效
// 第三方依赖自动检测：扩展模块 classpath 中的全部外部构件；installToJmeter 再按完整文件名挑出目标 lib/ 缺的
// ============================================================
val extModules: List<String> = file("src/extension").listFiles()
    ?.filter { it.isDirectory && it.resolve("build.gradle.kts").exists() }
    ?.map { "src:extension:${it.name}" }
    ?: emptyList()

// 扩展模块的完整 runtime classpath
val extensionRuntime = configurations.create("extensionRuntime")
extModules.forEach { mod ->
    extensionRuntime.dependencies.add(dependencies.create(project(":$mod")))
}

// 第三方依赖 = extensionRuntime 中所有「外部」构件。
// 用 Gradle 组件标识判定，不按文件名猜测：本仓库构建的 JMeter 模块和插件 JAR 都是
// ProjectComponentIdentifier，会被精确排除，因此不会带版本号误塞进目标 lib/。
val extraPluginDeps = files(
    provider {
        extensionRuntime.resolvedConfiguration.resolvedArtifacts
            .filter {
                val compId = it.id.componentIdentifier
                compId !is ProjectComponentIdentifier || !compId.build.isCurrentBuild
            }
            .map { it.file }
    }
)

tasks.register("listPluginDeps") {
    group = "plugin-packaging"
    description = "列出扩展JAR及其新增第三方依赖（自动发现、自动检测）"

    dependsOn(extModules.map { ":${it}:jar" })

    doLast {
        println("\n=== 扩展 JAR (${extModules.size}个，自动发现) ===")
        extModules.forEach { m ->
            println("  lib/ext/jmeter-plugins-gitee-${m.substringAfterLast(":")}.jar")
        }
        println("\n=== 新增第三方依赖（原版JMeter不含，自动检测 ${extraPluginDeps.files.size}个）===")
        extraPluginDeps.files.sortedBy { it.name }.forEach { jar ->
            println("  ${jar.name}")
        }
    }
}

// Sync 而非 Copy：依赖被 exclude 或升版后，上次产物里的旧 jar 会被清掉，不会残留在交付包里
tasks.register<Sync>("packagePlugins") {
    group = "plugin-packaging"
    description = "打包全部扩展JAR及第三方依赖到 plugin-package/（自动发现模块；Sync，会清掉不再产生的旧 jar）"

    val out = layout.projectDirectory.dir("plugin-package")
    into(out)

    // 插件 JAR -> lib/ext/
    into("lib/ext") {
        extModules.forEach { dependsOn(":${it}:jar"); from(tasks.getByPath(":${it}:jar").outputs.files) }
        rename("(.*)-[0-9].*\\.jar$", "$1.jar")
    }

    // 新增第三方依赖 -> lib/（自动检测差集）
    into("lib") {
        from(extraPluginDeps)
    }

    doLast { println("打包完成 (${extModules.size}个插件JAR + ${extraPluginDeps.files.size}个第三方依赖): ${out.asFile}") }
}

// 模块以完整 Gradle 项目路径指定，如 :src:extension:protocol-httpud、:src:protocol:http
// 允许省略前导冒号（src:extension:protocol-httpud）
fun resolveModulePath(raw: String): String {
    val path = if (raw.startsWith(":")) raw else ":$raw"
    return path.takeIf { findProject(it) != null }
        ?: throw GradleException("未知模块: $raw（请使用完整 Gradle 项目路径，如 :src:extension:protocol-httpud）")
}

// 模块 JAR 在目标 JMeter 安装中的位置（依据 src/dist 的 copyLibs/copyBinLibs 布局）
fun targetLocationFor(projectPath: String, jarName: String): Pair<String, String> {
    val versionless = jarName.replaceFirst(Regex("-[\\d.]+.*\\.jar$"), ".jar")
    return when {
        projectPath.startsWith(":src:extension:") -> "lib/ext" to versionless
        projectPath == ":src:launcher" -> "bin" to "ApacheJMeter.jar"
        projectPath in listOf(":src:jorphan", ":src:bshclient") -> "lib" to versionless
        else -> "lib/ext" to versionless
    }
}

// 本机 JMeter 安装目录：-PtargetJmeter > build-local.properties 的 jmeter.install.dirs > JMETER_HOME
val jmeterInstallDirs: List<File> = run {
    val single = (project.findProperty("targetJmeter") as? String)?.takeIf { it.isNotBlank() }
    if (single != null) return@run listOf(file(single))
    val props = rootProject.file("build-local.properties")
    val fromFile = if (props.exists()) {
        val p = Properties()
        props.inputStream().use { p.load(it) }
        p.getProperty("jmeter.install.dirs")
    } else null
    val raw = fromFile?.takeIf { it.isNotBlank() }
        ?: System.getenv("JMETER_HOME")?.takeIf { it.isNotBlank() }
        ?: return@run emptyList()
    raw.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.map { file(it) }
}

tasks.register("installToJmeter") {
    group = "plugin-packaging"
    description = "安装扩展JAR及第三方依赖到 jmeter.install.dirs 配置的 JMeter 目录（基于目标lib/自动检测）"

    dependsOn(extModules.map { ":${it}:jar" })

    doLast {
        if (jmeterInstallDirs.isEmpty()) {
            logger.warn("未配置 JMeter 安装目录，跳过安装。可在 build-local.properties 设置 jmeter.install.dirs 或设置环境变量 JMETER_HOME")
            return@doLast
        }

        // 从 jar 文件名中剥离版本号，如 xmlbeans-3.1.0.jar -> xmlbeans
        fun baseName(name: String) = name.replaceFirst(Regex("-[\\d.]+.*\\.jar$"), "")

        jmeterInstallDirs.forEach { root ->
            if (!root.resolve("bin/jmeter.bat").exists() && !root.resolve("bin/jmeter").exists()) {
                logger.warn("不是合法JMeter目录，跳过: $root")
                return@forEach
            }
            val targetLib = File(root, "lib")
            val targetExt = File(root, "lib/ext")

            // 1. 复制插件 JAR（去掉版本号）
            extModules.forEach { mod ->
                val jarTask = tasks.getByPath(":${mod}:jar")
                jarTask.outputs.files.forEach { jar ->
                    val newName = jar.name.replaceFirst(Regex("-[\\d.]+.*\\.jar$"), ".jar")
                    jar.copyTo(File(targetExt, newName), overwrite = true)
                }
            }

            // 2. 收集目标 lib/ 中已有的 jar 完整文件名（用于去重）。
            //    必须按完整文件名而不是基名：存在基名相同的不同构件，如 annotations-2.21.1(AWS SDK) 与
            //    annotations-24.1.0(JetBrains)、xmlresolver-5.2.1 与 xmlresolver-5.2.1-data，按基名会把其中一个静默跳过。
            val existing = targetLib.listFiles()
                ?.filter { it.name.endsWith(".jar") }
                ?.map { it.name }
                ?.toSet() ?: emptySet()
            val resolvedNames = extraPluginDeps.files.map { it.name }.toSet()

            // 3. 复制扩展模块的传递依赖（目标 lib/ 中没有的）
            val newDeps = extraPluginDeps.files
                .filter { it.name !in existing }
            newDeps.forEach { jar ->
                jar.copyTo(File(targetLib, jar.name), overwrite = true)

                // 依赖升版后旧版本 jar 不会自动删除，两个版本会同时在 classpath 上（先后取决于文件名排序）。
                // 同基名且不属于本次依赖的 jar 多为旧版本，不自动删除，只提示。
                val sameBase = targetLib.listFiles()
                    ?.filter {
                        it.name.endsWith(".jar") && it.name != jar.name && it.name !in resolvedNames &&
                            baseName(it.name) == baseName(jar.name)
                    }
                    ?: emptyList()
                if (sameBase.isNotEmpty()) {
                    logger.warn("目标 lib/ 中存在与 ${jar.name} 同基名但不在本次依赖中的 jar，若为旧版本请手工删除: " +
                        sameBase.joinToString { it.name })
                }
            }

            println("已安装 ${extModules.size} 个插件JAR + ${newDeps.size}个新增第三方依赖到: $root")
        }
    }
}

// 按模块部署：-Pmodule=:src:extension:protocol-httpud 只构建并部署该模块；省略 -Pmodule 则全量（等同 installToJmeter）
tasks.register("deployModule") {
    group = "plugin-packaging"
    description = "构建并部署指定模块到 jmeter.install.dirs（-Pmodule=完整项目路径，逗号分隔；省略则全量）"

    val request = (project.findProperty("module") as? String)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
    val modulePaths = request?.map { resolveModulePath(it) }

    dependsOn(if (modulePaths == null) listOf("installToJmeter") else modulePaths.map { "$it:jar" })

    doLast {
        if (modulePaths == null) return@doLast
        if (jmeterInstallDirs.isEmpty()) {
            logger.warn("未配置 JMeter 安装目录，跳过部署。可在 build-local.properties 设置 jmeter.install.dirs 或设置环境变量 JMETER_HOME")
            return@doLast
        }
        var deployedDirs = 0
        var failedDirs = 0
        jmeterInstallDirs.forEach { root ->
            if (!root.resolve("bin/jmeter.bat").exists() && !root.resolve("bin/jmeter").exists()) {
                logger.warn("不是合法JMeter目录，跳过: $root")
                return@forEach
            }
            // 先复制到临时文件再替换，JMeter 运行时仍能继续使用旧 jar
            try {
                modulePaths.forEach { projectPath ->
                    val jarTask = tasks.getByPath("$projectPath:jar")
                    jarTask.outputs.files.forEach { jar ->
                        val (dir, newName) = targetLocationFor(projectPath, jar.name)
                        val dest = File(File(root, dir), newName)
                        dest.parentFile.mkdirs()
                        val tmp = File(dest.parentFile, "$newName.tmp")
                        jar.copyTo(tmp, overwrite = true)
                        if (dest.exists() && !dest.delete()) {
                            tmp.delete()
                            throw IOException("无法删除被占用的文件: $dest（请先关闭该目录的 JMeter）")
                        }
                        if (!tmp.renameTo(dest)) {
                            tmp.delete()
                            throw IOException("无法替换文件: $dest（请先关闭该目录的 JMeter）")
                        }
                        println("部署: $projectPath -> ${dest.relativeTo(root)}")
                    }
                }
                deployedDirs++
            } catch (e: Exception) {
                failedDirs++
                logger.warn("部署失败（目标可能正被 JMeter 占用，请先关闭该目录的 JMeter 后重试）: $root\n  ${e.message}")
            }
        }
        println("已部署 ${modulePaths.size} 个模块到 $deployedDirs 个 JMeter 目录" +
            if (failedDirs > 0) "，$failedDirs 个失败（见上方警告）" else "")
        if (failedDirs > 0) throw GradleException("有 $failedDirs 个 JMeter 目录部署失败")
    }
}
