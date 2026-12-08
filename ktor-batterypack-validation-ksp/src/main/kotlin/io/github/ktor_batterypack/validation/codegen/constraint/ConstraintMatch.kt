package io.github.ktor_batterypack.validation.codegen.constraint

sealed interface ConstraintMatch {

    data object Unregistered : ConstraintMatch

    data class Found(val call: ConstraintCall) : ConstraintMatch

    data class Rejected(val message: String) : ConstraintMatch
}
