package com.eevdf.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Runs [CapabilityCatalog] before every build of the app (7.90.0): what does not fit together stops the build, and the manual
 * `docs/manual/CAPABILITIES.md` is written again. Nothing runs when no source file changed.
 */
class CheckCapabilitiesPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val rootDir = target.rootDir
        val check = target.tasks.register("checkCapabilities", CheckCapabilitiesTask::class.java) {
            group = "verification"
            description = "Checks that the commands and slots the capabilities name exist, and writes docs/manual/CAPABILITIES.md."
            rootPath.set(rootDir.path)
            sources.from(
                target.fileTree(rootDir.resolve("capabilities")) { include("*/src/main/**/*.kt", "*/build.gradle.kts") },
                rootDir.resolve("composition/src/main/kotlin/com/eevdf/composition/all-manifests.kt"),
                rootDir.resolve("kernel/src/main/kotlin/com/eevdf/kernel/network/endpoint.kt"),
                rootDir.resolve("docs/manual/RETIRED-NAMES.md"),
            )
            manual.set(rootDir.resolve("docs/manual/CAPABILITIES.md"))
        }
        target.tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(check) }
    }
}

abstract class CheckCapabilitiesTask : DefaultTask() {
    @get:Internal abstract val rootPath: Property<String>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:OutputFile abstract val manual: RegularFileProperty

    @TaskAction fun check() {
        val catalog = CapabilityCatalog(java.io.File(rootPath.get()))
        val problems = catalog.problems()
        if (problems.isNotEmpty()) throw GradleException("The capabilities do not fit together:\n" + problems.joinToString("\n") { "  - $it" })
        manual.get().asFile.writeText(catalog.manual())
    }
}
