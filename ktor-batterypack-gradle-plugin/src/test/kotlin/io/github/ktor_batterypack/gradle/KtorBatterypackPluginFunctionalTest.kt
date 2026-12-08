package io.github.ktor_batterypack.gradle

import org.assertj.core.api.Assertions.assertThat
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tools.jackson.databind.cfg.PackageVersion
import java.io.File

class KtorBatterypackPluginFunctionalTest {

    @TempDir
    lateinit var projectDir: File

    @Test
    fun `applies without a version catalog and adds no jackson dependencies`() {
        writeProject(catalogs = "", extension = "")

        val output = printKspDependencies()

        assertThat(output).contains("KSP_DEPS=[]")
    }

    @Test
    fun `falls back to the plugin's jackson version without a version catalog`() {
        writeProject(
            catalogs = "",
            extension = """configMetadataClass = "com.example.ConfigMap""""
        )

        val output = printKspDependencies()

        val version = PackageVersion.VERSION.toString()
        assertThat(output).contains(
            "tools.jackson.core:jackson-databind:$version",
            "tools.jackson.dataformat:jackson-dataformat-yaml:$version"
        )
    }

    @Test
    fun `reads jackson version from the catalog named in versionCatalog`() {
        writeProject(
            catalogs = """
                create("deps") { version("jackson", "3.0.1") }
                create("libs") { version("jackson", "3.0.2") }
            """,
            extension = """
                configMetadataClass = "com.example.ConfigMap"
                versionCatalog = "deps"
            """
        )

        val output = printKspDependencies()

        assertThat(output).contains(
            "tools.jackson.core:jackson-databind:3.0.1",
            "tools.jackson.dataformat:jackson-dataformat-yaml:3.0.1"
        )
    }

    @Test
    fun `prefers batterypackLibs over libs`() {
        writeProject(
            catalogs = """
                create("batterypackLibs") { version("jackson", "3.0.3") }
                create("libs") { version("jackson", "3.0.2") }
            """,
            extension = """configMetadataClass = "com.example.ConfigMap""""
        )

        val output = printKspDependencies()

        assertThat(output).contains("tools.jackson.core:jackson-databind:3.0.3")
    }

    @Test
    fun `falls back to the plugin's jackson version when the catalog has none`() {
        writeProject(
            catalogs = """create("libs") { version("other", "1.0.0") }""",
            extension = """configMetadataClass = "com.example.ConfigMap""""
        )

        val output = printKspDependencies()

        assertThat(output).contains("tools.jackson.core:jackson-databind:${PackageVersion.VERSION}")
    }

    @Test
    fun `is compatible with the configuration cache`() {
        writeProject(
            catalogs = """create("deps") { version("jackson", "3.0.1") }""",
            extension = """
                configMetadataClass = "com.example.ConfigMap"
                versionCatalog = "deps"
            """
        )

        val output = printKspDependencies("--configuration-cache")

        assertThat(output).contains("tools.jackson.core:jackson-databind:3.0.1")
        assertThat(output).contains("Configuration cache entry stored")
    }

    private fun writeProject(catalogs: String, extension: String) {
        projectDir.resolve("gradle.properties").writeText("org.gradle.jvmargs=-Xmx512m\n")
        projectDir.resolve("settings.gradle.kts").writeText(
            """
            rootProject.name = "functional-test"

            dependencyResolutionManagement {
                versionCatalogs {
                    $catalogs
                }
            }
            """.trimIndent()
        )
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("org.jetbrains.kotlin.jvm")
                id("ktor-batterypack-gradle-plugin")
            }

            ktorBatterypack {
                $extension
            }

            val kspDependencies = provider {
                configurations.getByName("ksp").dependencies
                    .filterIsInstance<ExternalModuleDependency>()
                    .map { "${'$'}{it.group}:${'$'}{it.name}:${'$'}{it.version}" }
            }

            tasks.register("printKspDependencies") {
                val deps = kspDependencies
                doLast { println("KSP_DEPS=" + deps.get()) }
            }
            """.trimIndent()
        )
    }

    private fun printKspDependencies(vararg extraArgs: String): String =
        GradleRunner.create()
            .withProjectDir(projectDir)
            .withPluginClasspath()
            .withArguments("printKspDependencies", "--stacktrace", *extraArgs)
            .build()
            .output
}
