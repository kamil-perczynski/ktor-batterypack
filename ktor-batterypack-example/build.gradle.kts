import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    application
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ksp)
    alias(libs.plugins.koin.compiler)
    alias(libs.plugins.openapi.generator)
    id("ktor-batterypack-gradle-plugin")
}

tasks.test {
    useJUnitPlatform()
    // Same JEP 472 workaround for test JVMs (Netty native library loading).
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = TestExceptionFormat.FULL
        showExceptions = true
        showCauses = true
        showStackTraces = true
    }
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    ksp(project(":ktor-batterypack-validation-ksp"))

    implementation(libs.jakarta.validation.api)
    implementation(libs.jakarta.ws.rs.api)
    implementation(libs.jakarta.annotation.api)
    implementation(libs.dotenv.kotlin)

    implementation(project(":ktor-batterypack-annotations"))
    implementation(project(":ktor-batterypack-validation"))
    implementation(project(":ktor-batterypack-core"))
    implementation(project(":ktor-batterypack-authz"))
    implementation(project(":ktor-batterypack-database"))
    implementation(project(":ktor-batterypack-metrics"))
    implementation(project(":ktor-batterypack-redis"))

    implementation(ktorLibs.server.webjars)
    implementation(ktorLibs.server.auth.oidc)
    implementation(ktorLibs.server.forwardedHeader)
    implementation(libs.webjars.swagger.ui)

    implementation(libs.exposed.core)
    implementation(libs.exposed.dao)
    implementation(libs.exposed.java.time)
    implementation(libs.exposed.jdbc)
    implementation(libs.exposed.json)
    implementation(libs.hikari)
    implementation(libs.liquibase.core)
    runtimeOnly(libs.liquibase.slf4j)

    implementation(libs.postgresql)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.mockito.kotlin)
    testImplementation(kotlin("test"))
    testImplementation(project(":ktor-batterypack-database-testing"))
    testImplementation(project(":ktor-batterypack-redis-testing"))
    testImplementation(ktorLibs.server.testHost)
    testImplementation(ktorLibs.client.mock)
    testImplementation(libs.testcontainers)
}

openApiGenerate {
    generatorName.set("kotlin-server")
    library.set("jaxrs-spec")
    generateApiDocumentation.set(false)
    inputSpec.set("$projectDir/src/main/resources/static/schema/api.yaml")
    outputDir.set("$projectDir/build/generated/openapi")
    apiPackage.set("pl.kperczynski.florin.rest")
    modelPackage.set("pl.kperczynski.florin.rest.dto")
    modelNameSuffix.set("Dto")
    auth.set("false")

    templateDir.set("$projectDir/src/main/resources/templateDir")

    typeMappings.set(
        mapOf("double" to "java.math.BigDecimal")
    )

    configOptions.set(
        mapOf(
            "interfaceOnly" to "true",
            "allowUnicodeIdentifiers" to "true",
            "delegatePattern" to "true",
            "useTags" to "true",
            "useJakartaEe" to "true",
            "serializationLibrary" to "jackson",
            "useJackson3" to "true",
            "omitGradleWrapper" to "true",
            "enumPropertyNaming" to "original",
            "useBeanValidation" to "true",
            "openApiNullable" to "false",
            "useCoroutines" to "true",
        )
    )
}

tasks.compileKotlin {
    dependsOn(tasks.openApiGenerate)
}

tasks.whenTaskAdded {
    if (name == "kspKotlin") {
        dependsOn(tasks.openApiGenerate)
    }
}

class ConstraintDirArgumentProvider(
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val constraintDir: File
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> {
        return listOf("ktor.validation.constraint.dir=${constraintDir.absolutePath}")
    }
}

ksp {
    arg(ConstraintDirArgumentProvider(layout.projectDirectory.dir("src/main/resources/constraints").asFile))
}

sourceSets {
    main {
        kotlin { srcDir("build/generated/openapi/src/main/kotlin") }
    }
}

tasks.withType<KotlinCompile> {
    compilerOptions.freeCompilerArgs.add("-Xannotation-default-target=param-property")
    compilerOptions.freeCompilerArgs.add("-Xcontext-parameters")
}

application {
    mainClass = "io.github.kperczynski.MainKt"
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

tasks.named<JavaExec>("run") {
    workingDir = rootDir
}

ktorBatterypack {
    mainClass = "io.github.kperczynski.MainKt"
    configMetadataClass = "io.github.kperczynski.infra.ConfigMap"
}
