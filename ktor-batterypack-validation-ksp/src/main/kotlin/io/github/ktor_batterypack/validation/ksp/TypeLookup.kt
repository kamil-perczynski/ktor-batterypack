package io.github.ktor_batterypack.validation.ksp

fun interface TypeLookup {
    fun findType(fqName: String): CodegenType?
}
