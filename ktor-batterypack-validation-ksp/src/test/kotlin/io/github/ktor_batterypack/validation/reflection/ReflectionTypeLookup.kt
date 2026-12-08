package io.github.ktor_batterypack.validation.reflection

import io.github.ktor_batterypack.validation.ksp.CodegenType
import io.github.ktor_batterypack.validation.ksp.TypeLookup
import kotlin.reflect.full.starProjectedType

class ReflectionTypeLookup : TypeLookup {

    override fun findType(fqName: String): CodegenType? {
        val kclass = if (fqName == "kotlin.String") String::class else runCatching { Class.forName(fqName).kotlin }.getOrNull()
        return kclass?.let { toReflectionCodegenType(it.starProjectedType) }
    }
}
