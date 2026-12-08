package io.github.kperczynski.controllers

import io.github.ktor_batterypack.annotation.JsonValidator
import io.github.ktor_batterypack.validation.ValidationParamType
import io.github.ktor_batterypack.validation.ValidationResult
import pl.kperczynski.florin.rest.dto.WalletTopupRequestDto
import tools.jackson.databind.JsonNode

@JsonValidator
interface WalletApiValidator {

    companion object : WalletApiValidator by WalletApiValidatorImpl()

    @ValidationParamType(WalletTopupRequestDto::class)
    fun validateWalletTopupRequestDto(dto: JsonNode): ValidationResult<JsonNode>

}
