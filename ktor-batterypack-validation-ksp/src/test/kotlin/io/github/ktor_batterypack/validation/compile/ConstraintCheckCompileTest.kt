package io.github.ktor_batterypack.validation.compile

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import com.tschuchort.compiletesting.SourceFile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

class ConstraintCheckCompileTest {

    companion object {
        private val compiler = ValidationProcessorCompiler()
        private val jsonMapper = JsonMapper.builder().build()

        private val EVEN_CONSTRAINTS = """
            package fixture.even

            import io.github.ktor_batterypack.validation.ConstraintCheck
            import io.github.ktor_batterypack.validation.SingleConstraintError
            import io.github.ktor_batterypack.validation.ValidationCall
            import tools.jackson.databind.node.ArrayNode

            @Target(AnnotationTarget.FIELD)
            annotation class Even

            object EvenConstraints {
                @JvmStatic
                @ConstraintCheck(Even::class)
                fun checkEven(prop: String, value: Int, call: ValidationCall) {
                    if (value % 2 != 0) {
                        call.propertyError(prop, SingleConstraintError("Even"))
                    }
                }

                @JvmStatic
                @ConstraintCheck(Even::class)
                fun checkEven(prop: String, value: Collection<*>, call: ValidationCall) {
                    if (value.size % 2 != 0) {
                        call.propertyError(prop, SingleConstraintError("EvenSize"))
                    }
                }

                @JvmStatic
                @ConstraintCheck(Even::class)
                fun checkEven(prop: String, value: ArrayNode, call: ValidationCall) {
                    if (value.size() % 2 != 0) {
                        call.propertyError(prop, SingleConstraintError("EvenJsonSize"))
                    }
                }
            }
        """

        private val COUNTER = """
            package fixture.even

            import io.github.ktor_batterypack.annotation.JsonValidator
            import io.github.ktor_batterypack.annotation.Validator
            import io.github.ktor_batterypack.validation.ValidationParamType
            import io.github.ktor_batterypack.validation.ValidationResult
            import tools.jackson.databind.JsonNode
            import tools.jackson.databind.json.JsonMapper

            data class Counter(
                @field:Even
                val value: Int,
                @field:Even
                val items: List<String>,
            )

            @Validator
            interface CounterValidator {
                fun validateCounter(counter: Counter): ValidationResult<Counter>
            }

            @JsonValidator
            interface JsonCounterValidator {
                @ValidationParamType(Counter::class)
                fun validateCounter(counter: JsonNode): ValidationResult<JsonNode>
            }

            object Scenarios {
                @JvmStatic
                fun typed(value: Int, items: List<String>): Any {
                    return CounterValidatorImpl().validateCounter(Counter(value, items))
                }

                @JvmStatic
                fun json(json: String): Any {
                    return JsonCounterValidatorImpl().validateCounter(JsonMapper.builder().build().readTree(json))
                }
            }
        """

        private val result: JvmCompilationResult by lazy {
            compiler.compile(listOf(SourceFile.kotlin("EvenConstraints.kt", EVEN_CONSTRAINTS), SourceFile.kotlin("Counter.kt", COUNTER)))
        }
    }

    @Test
    fun `typed validators call the overload that accepts the property type`() {
        assertThat(result.exitCode).withFailMessage(result.messages).isEqualTo(ExitCode.OK)
        assertThat(compiler.generatedSource(result, "CounterValidatorImpl.kt")).contains("EvenConstraints.checkEven(")
        assertThat(compiler.errorsJson(compiler.invokeStatic(result, "fixture.even.Scenarios", "typed", 2, listOf("a", "b")))).isNull()

        val errors = jsonMapper.readTree(compiler.errorsJson(compiler.invokeStatic(result, "fixture.even.Scenarios", "typed", 3, listOf("a"))))
        assertThat(errors.at("/value/0/constraint").asString()).isEqualTo("Even")
        assertThat(errors.at("/items/errors/0/constraint").asString()).isEqualTo("EvenSize")
    }

    @Test
    fun `json validators call the overload that accepts the json node`() {
        assertThat(result.exitCode).withFailMessage(result.messages).isEqualTo(ExitCode.OK)
        assertThat(compiler.generatedSource(result, "JsonCounterValidatorImpl.kt")).contains("EvenConstraints.checkEven(")
        assertThat(compiler.errorsJson(compiler.invokeStatic(result, "fixture.even.Scenarios", "json", """{"value": 2, "items": []}""")))
            .isNull()

        val errors = jsonMapper.readTree(
            compiler.errorsJson(compiler.invokeStatic(result, "fixture.even.Scenarios", "json", """{"value": 3, "items": ["a"]}"""))
        )
        assertThat(errors.at("/value/0/constraint").asString()).isEqualTo("Even")
        assertThat(errors.at("/items/errors/0/constraint").asString()).isEqualTo("EvenJsonSize")
    }

    @Test
    fun `declared constraint classes take precedence over built-in checks`() {
        val result = compiler.compile(
            listOf(
                SourceFile.kotlin(
                    "Account.kt",
                    """
                    package fixture.precedence

                    import io.github.ktor_batterypack.annotation.Validator
                    import io.github.ktor_batterypack.validation.ConstraintCheck
                    import io.github.ktor_batterypack.validation.SingleConstraintError
                    import io.github.ktor_batterypack.validation.ValidationCall
                    import io.github.ktor_batterypack.validation.ValidationResult
                    import jakarta.validation.constraints.NotBlank

                    object StrictConstraints {
                        @JvmStatic
                        @ConstraintCheck(NotBlank::class, rejectsNull = true)
                        fun checkNotBlank(prop: String, value: String, call: ValidationCall) {
                            if (value.trim().length < 3) {
                                call.propertyError(prop, SingleConstraintError("StrictNotBlank"))
                            }
                        }
                    }

                    data class Account(@field:NotBlank val name: String?)

                    @Validator
                    interface AccountValidator {
                        fun validateAccount(account: Account): ValidationResult<Account>
                    }

                    object Scenarios {
                        @JvmStatic
                        fun validate(name: String?): Any {
                            return AccountValidatorImpl().validateAccount(Account(name))
                        }
                    }
                    """
                )
            )
        )

        assertThat(result.exitCode).withFailMessage(result.messages).isEqualTo(ExitCode.OK)
        assertThat(compiler.errorsJson(compiler.invokeStatic(result, "fixture.precedence.Scenarios", "validate", "abc"))).isNull()
        assertThat(compiler.errorsJson(compiler.invokeStatic(result, "fixture.precedence.Scenarios", "validate", "ab")))
            .isEqualTo("""{"name":[{"constraint":"StrictNotBlank"}]}""")
        assertThat(compiler.errorsJson(compiler.invokeStatic(result, "fixture.precedence.Scenarios", "validate", null)))
            .isEqualTo("""{"name":[{"constraint":"NotNull","message":"Must not be null"}]}""")
    }

    @Test
    fun `constraint classes from other modules are listed in a ksp option`() {
        val library = compiler.compile(listOf(SourceFile.kotlin("EvenConstraints.kt", EVEN_CONSTRAINTS)))
        assertThat(library.exitCode).withFailMessage(library.messages).isEqualTo(ExitCode.OK)

        val unlisted = compiler.compile(listOf(SourceFile.kotlin("Counter.kt", COUNTER)), classpaths = listOf(library.outputDirectory))
        assertThat(unlisted.exitCode).withFailMessage(unlisted.messages).isEqualTo(ExitCode.OK)
        assertThat(compiler.generatedSource(unlisted, "CounterValidatorImpl.kt")).doesNotContain("EvenConstraints")

        val listed = compiler.compile(
            listOf(SourceFile.kotlin("Counter.kt", COUNTER)),
            processorOptions = mapOf("ktor.validation.constraint.classes" to "fixture.even.EvenConstraints"),
            classpaths = listOf(library.outputDirectory)
        )
        assertThat(listed.exitCode).withFailMessage(listed.messages).isEqualTo(ExitCode.OK)
        assertThat(compiler.generatedSource(listed, "CounterValidatorImpl.kt")).contains("EvenConstraints.checkEven(")
    }

    @Test
    fun `missing constraint classes listed in the ksp option fail the build`() {
        val result = compiler.compile(
            listOf(SourceFile.kotlin("Counter.kt", COUNTER), SourceFile.kotlin("EvenConstraints.kt", EVEN_CONSTRAINTS)),
            processorOptions = mapOf("ktor.validation.constraint.classes" to "fixture.missing.MissingConstraints")
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.COMPILATION_ERROR)
        assertThat(result.messages).contains(
            "Constraint class `fixture.missing.MissingConstraints` listed in KSP option ktor.validation.constraint.classes was not found"
        )
    }

    @Test
    fun `checks of several classes accepting the same type fail the build`() {
        val result = compileInvalid(
            """
            object EvenConstraints {
                @JvmStatic
                @ConstraintCheck(Even::class)
                fun checkEven(prop: String, value: Int, call: ValidationCall) {
                }
            }

            object OtherEvenConstraints {
                @JvmStatic
                @ConstraintCheck(Even::class)
                fun checkEven(prop: String, value: Number, call: ValidationCall) {
                }
            }

            data class Counter(@field:Even val value: Int)
            """
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.COMPILATION_ERROR)
        assertThat(result.messages).contains(
            "Constraint @Even on property `Counter.value` matches checks of several classes: " +
                "fixture.invalid.EvenConstraints.checkEven, fixture.invalid.OtherEvenConstraints.checkEven"
        )
    }

    @Test
    fun `checks with a wrong signature fail the build`() {
        val result = compileInvalid(
            """
            object EvenConstraints {
                @JvmStatic
                @ConstraintCheck(Even::class)
                fun checkEven(value: Int, call: ValidationCall) {
                }
            }

            data class Counter(@field:Even val value: Int)
            """
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.COMPILATION_ERROR)
        assertThat(result.messages).contains(
            "Constraint check `fixture.invalid.EvenConstraints.checkEven` for @Even must be a public non-suspend function declared as " +
                "`fun checkEven(prop: String, value: T, call: ValidationCall, <annotation arguments>)`"
        )
    }

    @Test
    fun `checks without a parameter for each annotation argument fail the build`() {
        val result = compileInvalid(
            """
            object EvenConstraints {
                @JvmStatic
                @ConstraintCheck(Even::class)
                fun checkEven(prop: String, value: Int, call: ValidationCall, min: Int) {
                }
            }

            data class Counter(@field:Even(min = 1, max = 3) val value: Int)
            """,
            annotation = "annotation class Even(val min: Int, val max: Int)"
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.COMPILATION_ERROR)
        assertThat(result.messages).contains(
            "Constraint check `fixture.invalid.EvenConstraints.checkEven` for @Even must declare a parameter for each annotation " +
                "argument. Missing: max"
        )
    }

    @Test
    fun `checks that accept no overload of the property type fail the build`() {
        val result = compileInvalid(
            """
            object EvenConstraints {
                @JvmStatic
                @ConstraintCheck(Even::class)
                fun checkEven(prop: String, value: Int, call: ValidationCall) {
                }
            }

            data class Counter(@field:Even val value: String)
            """
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.COMPILATION_ERROR)
        assertThat(result.messages).contains(
            "Constraint @Even cannot be applied to property `Counter.value` of type `kotlin.String`. Supported types: kotlin.Int"
        )
    }

    @Test
    fun `the removed constraint dir option fails the build`() {
        val result = compiler.compile(
            listOf(SourceFile.kotlin("EvenConstraints.kt", EVEN_CONSTRAINTS), SourceFile.kotlin("Counter.kt", COUNTER)),
            processorOptions = mapOf("ktor.validation.constraint.dir" to "constraints")
        )

        assertThat(result.exitCode).isEqualTo(ExitCode.COMPILATION_ERROR)
        assertThat(result.messages).contains("KSP option ktor.validation.constraint.dir is no longer supported")
    }

    private fun compileInvalid(declarations: String, annotation: String = "annotation class Even"): JvmCompilationResult {
        return compiler.compile(
            listOf(
                SourceFile.kotlin(
                    "Counter.kt",
                    """
                    package fixture.invalid

                    import io.github.ktor_batterypack.annotation.Validator
                    import io.github.ktor_batterypack.validation.ConstraintCheck
                    import io.github.ktor_batterypack.validation.ValidationCall
                    import io.github.ktor_batterypack.validation.ValidationResult

                    @Target(AnnotationTarget.FIELD)
                    $annotation

                    ${declarations.trimIndent().replace("\n", "\n                    ")}

                    @Validator
                    interface CounterValidator {
                        fun validateCounter(counter: Counter): ValidationResult<Counter>
                    }
                    """
                )
            )
        )
    }
}
