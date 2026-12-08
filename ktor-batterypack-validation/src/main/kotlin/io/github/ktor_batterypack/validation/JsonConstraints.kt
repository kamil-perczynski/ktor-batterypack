package io.github.ktor_batterypack.validation

import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode

object JsonConstraints {

    @ConstraintCheck(Size::class)
    @JvmStatic
    fun checkSize(prop: String, node: ArrayNode, call: ValidationCall, min: Int, max: Int) {
        if (node.size() !in min..max) {
            call.propertyError(prop, SingleConstraintError("Size", "Must have size between [$min, $max]"))
        }
    }

    @ConstraintCheck(Size::class)
    @JvmStatic
    fun checkSize(prop: String, node: ObjectNode, call: ValidationCall, min: Int, max: Int) {
        if (node.size() !in min..max) {
            call.propertyError(prop, SingleConstraintError("Size", "Must have size between [$min, $max]"))
        }
    }

    @ConstraintCheck(Size::class)
    @JvmStatic
    fun checkSize(prop: String, value: String, call: ValidationCall, min: Int, max: Int) {
        return Constraints.checkSize(prop, value, call, min, max)
    }

    @ConstraintCheck(NotEmpty::class, rejectsNull = true)
    @JvmStatic
    fun checkNotEmpty(prop: String, value: String, call: ValidationCall) {
        return Constraints.checkNotEmpty(prop, value, call)
    }

    @ConstraintCheck(NotEmpty::class, rejectsNull = true)
    @JvmStatic
    fun checkNotEmpty(prop: String, value: ArrayNode, call: ValidationCall) {
        if (value.isEmpty) {
            call.propertyError(prop, SingleConstraintError("NotEmpty", "Must not be empty array"))
        }
    }

    @ConstraintCheck(NotEmpty::class, rejectsNull = true)
    @JvmStatic
    fun checkNotEmpty(prop: String, value: ObjectNode, call: ValidationCall) {
        if (value.isEmpty) {
            call.propertyError(prop, SingleConstraintError("NotEmpty", "Must not be empty object"))
        }
    }

}
