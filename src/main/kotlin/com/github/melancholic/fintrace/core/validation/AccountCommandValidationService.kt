package com.github.melancholic.fintrace.core.validation

import com.github.melancholic.fintrace.core.domain.command.CreateAccountCommand
import com.github.melancholic.fintrace.core.domain.command.ReviseAccountCommand
import com.github.melancholic.fintrace.core.domain.command.SetAccountArchivedCommand
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.util.TimestampProvider
import org.springframework.stereotype.Service

interface AccountCommandValidationService {
    fun validate(command: CreateAccountCommand)
    fun validate(command: ReviseAccountCommand)
    fun validate(command: SetAccountArchivedCommand)
}

@Service
class AccountCommandValidationServiceImpl(
    private val accountValidationService: AccountValidationService,
    private val timestampProvider: TimestampProvider,
) : AccountCommandValidationService {

    override fun validate(command: CreateAccountCommand) {
        accountValidationService.checkIdIsFree(command.workspaceId, command.id)
        accountValidationService.checkName(command.name)
        accountValidationService.checkIcon(command.icon)
        CurrencyValidator.requireKnown(command.currency, "currency")
        if (command.initialBalance != null && command.initialBalanceAt == null) {
            throw ValidationError("'initialBalanceAt' is required with 'initialBalance'", "initialBalanceAt")
        }
        if (command.initialBalanceAt != null) {
            if (command.initialBalance == null) {
                throw ValidationError("'initialBalance' is required with 'initialBalanceAt'", "initialBalance")
            }
            if (command.initialBalanceAt.toInstant().isAfter(timestampProvider.now())) {
                throw ValidationError("'initialBalanceAt' cannot be dated in the future", "initialBalanceAt")
            }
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
