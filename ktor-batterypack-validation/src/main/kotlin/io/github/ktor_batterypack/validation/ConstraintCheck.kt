package io.github.ktor_batterypack.validation

import kotlin.reflect.KClass

@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class ConstraintCheck(val value: KClass<out Annotation>, val rejectsNull: Boolean = false)
