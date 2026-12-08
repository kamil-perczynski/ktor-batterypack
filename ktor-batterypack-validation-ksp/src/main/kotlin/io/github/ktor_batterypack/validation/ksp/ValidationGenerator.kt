package io.github.ktor_batterypack.validation.ksp

import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclarationContainer
import com.google.devtools.ksp.symbol.KSFile
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSNode
import com.google.devtools.ksp.validate
import io.github.ktor_batterypack.validation.codegen.emit.ValidatorEmitter
import io.github.ktor_batterypack.validation.symbol.KspCodegenType
import io.github.ktor_batterypack.validation.symbol.KspTypeLookup
import io.github.ktor_batterypack.validation.symbol.KspValidatorInterface
import io.github.ktor_batterypack.validation.symbol.toKspCodegenType
import com.squareup.kotlinpoet.ksp.writeTo

class ValidationGenerator(private val environment: SymbolProcessorEnvironment) : SymbolProcessor {

    private val emitter = ValidatorEmitter()

    private val modelResolver by lazy {
        CodegenModelResolver(
            jsonNamingStrategy = JsonNamingStrategy.fromOption(environment.options[JsonNamingStrategy.OPTION]),
            strict = environment.options[CodegenModelResolver.STRICT_OPTION]?.trim().toBoolean()
        )
    }

    private var deferredValidators = emptyList<DeferredValidator>()

    private var reportedRemovedOption = false
    private val reportedMissingConstraintClasses = mutableSetOf<String>()
    private var moduleConstraintClasses = emptyList<KspCodegenType>()
    private var constraintClasses = emptyList<KspCodegenType>()

    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (REMOVED_CONSTRAINT_DIR_OPTION in environment.options && !reportedRemovedOption) {
            environment.logger.error(
                "KSP option $REMOVED_CONSTRAINT_DIR_OPTION is no longer supported. Annotate check functions with @ConstraintCheck " +
                    "and list their classes in @Validator(constraints = [...]) or @JsonValidator(constraints = [...])"
            )
            reportedRemovedOption = true
        }

        val deferred = mutableListOf<DeferredValidator>()
        val typeLookup = KspTypeLookup(resolver)
        moduleConstraintClasses = findModuleConstraintClasses(resolver)
        constraintClasses = (findConfiguredConstraintClasses(typeLookup) + moduleConstraintClasses).distinctBy { type -> type.fqName }

        for (classDecl in validatorSymbols(resolver, "io.github.ktor_batterypack.annotation.Validator")) {
            generateValidatorClass(classDecl, CodegenMode.TYPED, typeLookup)?.let { validator -> deferred.add(validator) }
        }

        for (classDecl in validatorSymbols(resolver, "io.github.ktor_batterypack.annotation.JsonValidator")) {
            generateValidatorClass(classDecl, CodegenMode.JSON, typeLookup)?.let { validator -> deferred.add(validator) }
        }

        deferredValidators = deferred
        return deferred.map { validator -> validator.classDecl }
    }

    override fun finish() {
        for (validator in deferredValidators) {
            validator.diagnostics.forEach { diagnostic -> report(diagnostic) }
            if (validator.diagnostics.none { diagnostic -> diagnostic.severity == CodegenDiagnostic.Severity.ERROR }) {
                environment.logger.error(
                    "Could not generate a validator for ${validator.classDecl.qualifiedName?.asString()}: " +
                        "some of its types could not be resolved",
                    validator.classDecl
                )
            }
        }
        deferredValidators = emptyList()
    }

    private fun validatorSymbols(resolver: Resolver, annotationName: String): List<KSClassDeclaration> {
        return resolver.getSymbolsWithAnnotation(annotationName)
            .filterIsInstance<KSClassDeclaration>()
            .toList()
    }

    private fun generateValidatorClass(classDecl: KSClassDeclaration, mode: CodegenMode, typeLookup: TypeLookup): DeferredValidator? {
        val qualifiedName = classDecl.qualifiedName?.asString() ?: return null
        environment.logger.info("ValidationGenerator: processing $qualifiedName")

        if (!classDecl.validate()) {
            return defer(classDecl, emptyList())
        }

        try {
            val validatorInterface = KspValidatorInterface(classDecl)
            val resolved = modelResolver.resolve(validatorInterface, mode, typeLookup, constraintClasses)
            if (resolved.hasUnresolvedTypes) {
                return defer(classDecl, resolved.diagnostics)
            }

            resolved.diagnostics.forEach { diagnostic -> report(diagnostic) }
            val model = resolved.model ?: return null

            writeValidatorClass(model, classDecl)
        } catch (e: Exception) {
            environment.logger.error("Could not generate a validator for $qualifiedName: $e", classDecl)
        }
        return null
    }

    private fun defer(classDecl: KSClassDeclaration, diagnostics: List<CodegenDiagnostic>): DeferredValidator {
        environment.logger.info("ValidationGenerator: deferring ${classDecl.qualifiedName?.asString()} until its types are resolved")
        return DeferredValidator(classDecl, diagnostics)
    }

    private fun report(diagnostic: CodegenDiagnostic) {
        val symbol = diagnostic.symbol as? KSNode
        when (diagnostic.severity) {
            CodegenDiagnostic.Severity.ERROR -> environment.logger.error(diagnostic.message, symbol)
            CodegenDiagnostic.Severity.WARNING -> environment.logger.warn(diagnostic.message, symbol)
        }
    }

    private fun writeValidatorClass(model: ValidatorModel, classDecl: KSClassDeclaration) {
        val sourceFile = classDecl.containingFile ?: return
        val aggregating = model.typeMethods.any { method -> method.dispatch != null }
        val dependencies = Dependencies(aggregating, *collectSourceFiles(sourceFile, model, moduleConstraintClasses))

        emitter.emit(model).writeTo(environment.codeGenerator, dependencies)

        environment.logger.info("Generated ${model.implClassName.canonicalName}")
    }

    private fun findConfiguredConstraintClasses(typeLookup: TypeLookup): List<KspCodegenType> {
        val fqNames = environment.options[CONSTRAINT_CLASSES_OPTION]
            ?.split(',')
            ?.map { fqName -> fqName.trim() }
            ?.filter { fqName -> fqName.isNotEmpty() }
            .orEmpty()

        return fqNames.mapNotNull { fqName ->
            val type = typeLookup.findType(fqName) as? KspCodegenType
            if (type == null && reportedMissingConstraintClasses.add(fqName)) {
                environment.logger.error("Constraint class `$fqName` listed in KSP option $CONSTRAINT_CLASSES_OPTION was not found")
            }
            type
        }
    }

    private data class DeferredValidator(
        val classDecl: KSClassDeclaration,
        val diagnostics: List<CodegenDiagnostic>
    )
}

class ValidationGeneratorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor {
        return ValidationGenerator(environment)
    }
}

private const val REMOVED_CONSTRAINT_DIR_OPTION = "ktor.validation.constraint.dir"
private const val CONSTRAINT_CLASSES_OPTION = "ktor.validation.constraint.classes"
private const val CONSTRAINT_CHECK_FQ_NAME = "io.github.ktor_batterypack.validation.ConstraintCheck"

private fun findModuleConstraintClasses(resolver: Resolver): List<KspCodegenType> {
    return resolver.getAllFiles()
        .flatMap { file -> collectClassDeclarations(file) }
        .filter { classDecl -> declaresConstraintCheck(classDecl) }
        .map { classDecl -> toKspCodegenType(classDecl.asStarProjectedType()) }
        .sortedBy { type -> type.fqName }
        .toList()
}

private fun collectClassDeclarations(container: KSDeclarationContainer): Sequence<KSClassDeclaration> {
    return container.declarations
        .filterIsInstance<KSClassDeclaration>()
        .flatMap { classDecl -> sequenceOf(classDecl) + collectClassDeclarations(classDecl) }
}

private fun declaresConstraintCheck(classDecl: KSClassDeclaration): Boolean {
    return classDecl.declarations
        .filterIsInstance<KSFunctionDeclaration>()
        .any { function ->
            function.annotations.any { annotation ->
                annotation.shortName.asString() == CONSTRAINT_CHECK_FQ_NAME.substringAfterLast('.') &&
                    annotation.annotationType.resolve().declaration.qualifiedName?.asString() == CONSTRAINT_CHECK_FQ_NAME
            }
        }
}

private fun collectSourceFiles(interfaceFile: KSFile, model: ValidatorModel, constraintClasses: List<KspCodegenType>): Array<KSFile> {
    val files = linkedSetOf(interfaceFile)
    constraintClasses.forEach { constraintClass -> constraintClass.containingFile?.let { file -> files.add(file) } }
    model.entryMethods.forEach { method -> collectSourceFiles(method.value.type, files) }
    for (method in model.typeMethods) {
        collectSourceFiles(method.type, files)
        method.properties.forEach { property -> collectSourceFiles(property.value.type, files) }
    }
    return files.toTypedArray()
}

private fun collectSourceFiles(type: CodegenType, files: MutableSet<KSFile>) {
    if (type is KspCodegenType) {
        type.containingFile?.let { file -> files.add(file) }
    }
    type.typeParams.forEach { typeParam -> collectSourceFiles(typeParam, files) }
}