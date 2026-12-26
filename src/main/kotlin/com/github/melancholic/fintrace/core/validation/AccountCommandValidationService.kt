package com.github.melancholic.fintrace.core.validation

import com.github.melancholic.fintrace.core.domain.command.CreateAccountCommand
import com.github.melancholic.fintrace.core.domain.command.ReviseAccountCommand
import com.github.melancholic.fintrace.core.domain.command.SetAccountArchivedCommand
import com.github.melancholic.fintrace.core.exception.ValidationError
import org.springframework.stereotype.Service

interface AccountCommandValidationService {
    fun validate(command: CreateAccountCommand)
    fun validate(command: ReviseAccountCommand)
    fun validate(command: SetAccountArchivedCommand)
}

@Service
class AccountCommandValidationServiceImpl(
    private val accountValidationService: AccountValidationService
) : AccountCommandValidationService {

    override fun validate(command: CreateAccountCommand) {
        accountValidationService.checkIdIsFree(command.workspaceId, command.id)
        accountValidationService.checkName(command.name)
        accountValidationService.checkIcon(command.icon)
        CurrencyValidator.requireKnown(command.currency, "currency")
        if (command.initialBalance != null && command.initialBalanceAt == null) {
            throw ValidationError("'initialBalanceAt' is required with 'initialBalance'", "initialBalanceAt")
        }
    }

    override fun validate(command: ReviseAccountCommand) {
        accountValidationService.checkExists(command.workspaceId, command.accountId)
        accountValidationService.checkName(command.name)
        accountValidationService.checkIcon(command.icon)
    }

    override fun validate(command: SetAccountArchivedCommand) {
        accountValidationService.checkExists(command.workspaceId, command.accountId)
    }
}
