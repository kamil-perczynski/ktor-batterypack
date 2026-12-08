package io.github.ktor_batterypack.validation.symbol

import com.google.devtools.ksp.processing.Resolver
import io.github.ktor_batterypack.validation.ksp.CodegenType
import io.github.ktor_batterypack.validation.ksp.TypeLookup

class KspTypeLookup(private val resolver: Resolver) : TypeLookup {

    override fun findType(fqName: String): CodegenType? {
        val classDecl = resolver.getClassDeclarationByName(resolver.getKSNameFromString(fqName)) ?: return null
        return toKspCodegenType(classDecl.asStarProjectedType())
    }
}
