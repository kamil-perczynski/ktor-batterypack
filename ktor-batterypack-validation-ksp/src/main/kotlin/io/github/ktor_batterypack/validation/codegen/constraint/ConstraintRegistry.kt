package io.github.ktor_batterypack.validation.codegen.constraint

import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.MemberName
import io.github.ktor_batterypack.validation.ksp.AnnotationValue
import io.github.ktor_batterypack.validation.ksp.CodegenAnnotation
import io.github.ktor_batterypack.validation.ksp.CodegenType
import io.github.ktor_batterypack.validation.ksp.MemberFn

class ConstraintRegistry(tiers: List<List<CodegenType>>) {

    private val checks: Map<String, List<RegisteredCheck>> = tiers
        .flatMapIndexed { tier, constraintClasses -> constraintClasses.map { constraintClass -> tier to constraintClass } }
        .distinctBy { (_, constraintClass) -> constraintClass.fqName }
        .flatMap { (tier, constraintClass) ->
            constraintClass.memberFunctions.mapNotNull { function -> register(tier, constraintClass, function) }
        }
        .groupBy { check -> check.annotationFqName }

    fun isRegistered(annotationFqName: String): Boolean {
        return annotationFqName in checks
    }

    fun resolve(annotation: CodegenAnnotation, valueType: CodegenType, location: String, type: CodegenType): ConstraintMatch {
        val candidates = checks[annotation.fqName] ?: return ConstraintMatch.Unregistered

        val malformed = candidates.find { check -> !hasCheckShape(check.function) }
        if (malformed != null) {
            return ConstraintMatch.Rejected(
                "Constraint check `${malformed.displayName}` for @${annotation.name} must be a public non-suspend function declared as " +
                    "`fun ${malformed.function.name}(prop: String, value: T, call: ValidationCall, <annotation arguments>)`"
            )
        }

        val accepting = candidates.filter { check -> accepts(check.function.params[1].type, valueType) }
        if (accepting.isEmpty()) {
            val supportedTypes = candidates.map { check -> check.function.params[1].type.fqName }.distinct()
            return ConstraintMatch.Rejected(
                "Constraint @${annotation.name} cannot be applied to $location of type `${type.fqName}`. " +
                    "Supported types: ${supportedTypes.joinToString(", ")}"
            )
        }

        val tier = accepting.minOf { check -> check.tier }
        val inTier = accepting.filter { check -> check.tier == tier }
        val owners = inTier.map { check -> check.owner }.distinct()
        if (owners.size > 1) {
            return ConstraintMatch.Rejected(
                "Constraint @${annotation.name} on $location matches checks of several classes: " +
                    inTier.map { check -> check.displayName }.distinct().joinToString(", ")
            )
        }

        val owner = owners.single()
        val names = inTier.map { check -> check.function.name }.distinct()
        if (names.size > 1) {
            return ConstraintMatch.Rejected(
                "Constraint @${annotation.name} on $location matches several checks of `${owner.canonicalName}`: " +
                    names.joinToString(", ")
            )
        }

        for (check in inTier) {
            val paramNames = check.function.params.drop(ARGS_OFFSET).map { param -> param.name }.toSet()
            val missing = annotation.args.keys.filter { arg -> arg !in paramNames }
            if (missing.isNotEmpty()) {
                return ConstraintMatch.Rejected(
                    "Constraint check `${check.displayName}` for @${annotation.name} must declare a parameter for each annotation " +
                        "argument. Missing: ${missing.joinToString(", ")}"
                )
            }
        }

        return ConstraintMatch.Found(
            ConstraintCall(
                member = MemberName(owner, names.single()),
                args = annotation.args,
                rejectsNull = inTier.any { check -> check.rejectsNull }
            )
        )
    }

    fun unwrapContainerAnnotations(annotations: List<CodegenAnnotation>): List<CodegenAnnotation> {
        return annotations.flatMap { annotation ->
            if (isRegistered(annotation.fqName)) {
                return@flatMap listOf(annotation)
            }
            val containedAnnotations = findContainedAnnotations(annotation) ?: return@flatMap listOf(annotation)
            unwrapContainerAnnotations(containedAnnotations)
        }
    }

    private fun register(tier: Int, constraintClass: CodegenType, function: MemberFn): RegisteredCheck? {
        val constraintCheck = function.annotations.find { annotation -> annotation.fqName == CONSTRAINT_CHECK_FQ_NAME } ?: return null
        val annotationClass = constraintCheck.args[CONSTRAINT_CHECK_VALUE_ARG] as? AnnotationValue.ClassReference ?: return null
        val owner = constraintClass.typeName.copy(nullable = false) as? ClassName ?: return null
        return RegisteredCheck(
            tier = tier,
            annotationFqName = annotationClass.className.canonicalName,
            owner = owner,
            function = function,
            rejectsNull = constraintCheck.args[CONSTRAINT_CHECK_REJECTS_NULL_ARG] == true
        )
    }

    private fun hasCheckShape(function: MemberFn): Boolean {
        val params = function.params
        return function.isPublic
            && !function.isSuspend
            && params.size >= ARGS_OFFSET
            && params[0].type.fqName == STRING_FQ_NAME
            && params[2].type.fqName == VALIDATION_CALL_FQ_NAME
    }

    private fun accepts(paramType: CodegenType, valueType: CodegenType): Boolean {
        return paramType.fqName == ANY_FQ_NAME
            || paramType.fqName == valueType.fqName
            || valueType.supertypes.any { supertype -> supertype.fqName == paramType.fqName }
    }

    private fun findContainedAnnotations(annotation: CodegenAnnotation): List<CodegenAnnotation>? {
        if (annotation.args.keys != setOf(CONTAINER_VALUE_ARG)) {
            return null
        }
        val value = annotation.args.getValue(CONTAINER_VALUE_ARG) as? List<*> ?: return null
        if (value.any { item -> item !is CodegenAnnotation }) {
            return null
        }
        return value.filterIsInstance<CodegenAnnotation>()
    }

    private data class RegisteredCheck(
        val tier: Int,
        val annotationFqName: String,
        val owner: ClassName,
        val function: MemberFn,
        val rejectsNull: Boolean
    ) {
        val displayName: String
            get() = "${owner.canonicalName}.${function.name}"
    }
}

private const val ARGS_OFFSET = 3
private const val CONSTRAINT_CHECK_FQ_NAME = "io.github.ktor_batterypack.validation.ConstraintCheck"
private const val CONTAINER_VALUE_ARG = "value"
private const val CONSTRAINT_CHECK_VALUE_ARG = "value"
private const val CONSTRAINT_CHECK_REJECTS_NULL_ARG = "rejectsNull"
private const val ANY_FQ_NAME = "kotlin.Any"
private const val STRING_FQ_NAME = "kotlin.String"
private const val VALIDATION_CALL_FQ_NAME = "io.github.ktor_batterypack.validation.ValidationCall"
