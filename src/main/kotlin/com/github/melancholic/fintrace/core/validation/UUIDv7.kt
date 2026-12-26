package com.github.melancholic.fintrace.core.validation

import com.github.melancholic.fintrace.core.config.UUID_VERSION
import jakarta.validation.Constraint
import jakarta.validation.ConstraintValidator
import jakarta.validation.ConstraintValidatorContext
import jakarta.validation.Payload
import java.util.UUID
import kotlin.reflect.KClass

@Target(AnnotationTarget.FIELD, AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Constraint(validatedBy = [UUIDv7Validator::class])
annotation class UUIDv7(
    val message: String = "must be a version $UUID_VERSION UUID",
    val groups: Array<KClass<*>> = [],
    val payload: Array<KClass<out Payload>> = [],
)

class UUIDv7Validator : ConstraintValidator<UUIDv7, UUID> {
    override fun isValid(value: UUID?, context: ConstraintValidatorContext): Boolean = value == null || value.version() == UUID_VERSION
}
