package io.github.ktor_batterypack.gradle.ksp

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.configureKsp
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.junit.jupiter.api.Test
import tools.jackson.dataformat.yaml.YAMLMapper

@OptIn(ExperimentalCompilerApi::class)
class ConfigurationMetadataProcessorIT {

    @Test
    fun `should generate metadata for data class with primitive properties`() {
        val compilation = KotlinCompilation().apply {
            sources = listOf(
                SourceFile.kotlin(
                    "SimpleProps.kt", """
                        package test

                        import com.fasterxml.jackson.annotation.JsonPropertyDescription

                        data class SimpleProps(
                            @param:JsonPropertyDescription("The hostname to bind to")
                            val host: String = "localhost",
                            @param:JsonPropertyDescription("The port to listen on")
                            val port: Int = 8080,
                            val enabled: Boolean = true,
                            val timeoutMs: Long = 5000L,
                            val factor: Double = 1.5,
                            val ratio: Float = 0.75f
                        )
                    """.trimIndent()
                )
            )
            configureKsp {
                symbolProcessorProviders += ConfigurationMetadataProcessorProvider()
                processorOptions["configMetadataClass"] = "test.SimpleProps"
            }
            inheritClassPath = true
        }

        val result = compilation.compile()
        assertThat(result.exitCode).isEqualTo(KotlinCompilation.ExitCode.OK)

        val yamlFile =
            compilation.workingDir.resolve("ksp/sources/resources/META-INF/config-schema.yaml")
        assertThat(yamlFile).exists()
        val yamlMapper = YAMLMapper.builder().build()
        val expectedYaml = yamlMapper.readTree(javaClass.classLoader.getResourceAsStream("fixtures/it_primitive_properties.yaml"))
        val actualYaml = yamlMapper.readTree(yamlFile)
        assertThat(actualYaml).isEqualTo(expectedYaml)
    }

    @Test
    fun `should generate metadata for data class with nested data classes`() {
        val compilation = KotlinCompilation().apply {
            sources = listOf(
                SourceFile.kotlin(
                    "AppConfig.kt", """
                        package test
                        data class AppConfig(
                            val server: ServerConfig = ServerConfig(),
                            val database: DatabaseConfig = DatabaseConfig()
                        )
                        data class ServerConfig(
                            val host: String = "0.0.0.0",
                            val port: Int = 8080
                        )
                        data class DatabaseConfig(
                            val url: String = "jdbc:postgresql://localhost:5432/db",
                            val poolSize: Int = 10
                        )
                    """.trimIndent()
                )
            )
            configureKsp {
                symbolProcessorProviders += ConfigurationMetadataProcessorProvider()
                processorOptions["configMetadataClass"] = "test.AppConfig"
            }
            inheritClassPath = true
        }

        val result = compilation.compile()
        assertThat(result.exitCode).isEqualTo(KotlinCompilation.ExitCode.OK)

        val yamlFile =
            compilation.workingDir.resolve("ksp/sources/resources/META-INF/config-schema.yaml")
        assertThat(yamlFile).exists()
        val yamlMapper = YAMLMapper.builder().build()
        val expectedYaml = yamlMapper.readTree(javaClass.classLoader.getResourceAsStream("fixtures/it_nested_classes.yaml"))
        val actualYaml = yamlMapper.readTree(yamlFile)
        assertThat(actualYaml).isEqualTo(expectedYaml)
    }

    @Test
    fun `should generate string schema for enums and durations`() {
        val compilation = KotlinCompilation().apply {
            sources = listOf(
                SourceFile.kotlin(
                    "TimingProps.kt", """
                        package test

                        import com.fasterxml.jackson.annotation.JsonPropertyDescription

                        enum class Mode { FAST, SAFE }

                        data class TimingProps(
                            @param:JsonPropertyDescription("How requests are processed")
                            val mode: Mode = Mode.SAFE,
                            val level: java.time.DayOfWeek? = null,
                            val timeout: kotlin.time.Duration = kotlin.time.Duration.ZERO,
                            val keepAlive: java.time.Duration = java.time.Duration.ZERO
                        )
                    """.trimIndent()
                )
            )
            configureKsp {
                symbolProcessorProviders += ConfigurationMetadataProcessorProvider()
                processorOptions["configMetadataClass"] = "test.TimingProps"
            }
            inheritClassPath = true
        }

        val result = compilation.compile()
        assertThat(result.exitCode).isEqualTo(KotlinCompilation.ExitCode.OK)

        val yamlFile =
            compilation.workingDir.resolve("ksp/sources/resources/META-INF/config-schema.yaml")
        assertThat(yamlFile).exists()
        val yamlMapper = YAMLMapper.builder().build()
        val expectedYaml = yamlMapper.readTree(javaClass.classLoader.getResourceAsStream("fixtures/it_enums_and_durations.yaml"))
        val actualYaml = yamlMapper.readTree(yamlFile)
        assertThat(actualYaml).isEqualTo(expectedYaml)
    }

    @Test
    fun `should generate additionalProperties for maps`() {
        val compilation = KotlinCompilation().apply {
            sources = listOf(
                SourceFile.kotlin(
                    "MapProps.kt", """
                        package test

                        import com.fasterxml.jackson.annotation.JsonPropertyDescription

                        data class MapProps(
                            @param:JsonPropertyDescription("Labels keyed by name")
                            val labels: Map<String, String> = emptyMap(),
                            val groups: Map<String, List<String>> = emptyMap(),
                            val hosts: List<String> = emptyList()
                        )
                    """.trimIndent()
                )
            )
            configureKsp {
                symbolProcessorProviders += ConfigurationMetadataProcessorProvider()
                processorOptions["configMetadataClass"] = "test.MapProps"
            }
            inheritClassPath = true
        }

        val result = compilation.compile()
        assertThat(result.exitCode).isEqualTo(KotlinCompilation.ExitCode.OK)

        val yamlFile =
            compilation.workingDir.resolve("ksp/sources/resources/META-INF/config-schema.yaml")
        assertThat(yamlFile).exists()
        val yamlMapper = YAMLMapper.builder().build()
        val expectedYaml = yamlMapper.readTree(javaClass.classLoader.getResourceAsStream("fixtures/it_maps.yaml"))
        val actualYaml = yamlMapper.readTree(yamlFile)
        assertThat(actualYaml).isEqualTo(expectedYaml)
    }

    @Test
    fun `should log error when class not found`() {
        val compilation = KotlinCompilation().apply {
            sources = listOf(
                SourceFile.kotlin(
                    "Empty.kt", """
                        package test
                        data class Empty(val x: String = "")
                    """.trimIndent()
                )
            )
            configureKsp {
                symbolProcessorProviders += ConfigurationMetadataProcessorProvider()
                processorOptions["configMetadataClass"] = "test.NonExistent"
            }
            inheritClassPath = true
        }

        val result = compilation.compile()
        assertThat(result.exitCode).isEqualTo(KotlinCompilation.ExitCode.COMPILATION_ERROR)
        assertThat(result.messages).contains("ConfigurationMetadataProcessor: class test.NonExistent not found")
    }
}
