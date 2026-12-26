package com.github.melancholic.fintrace.core.validation

import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.BalanceAnchorProjectionDAO
import com.github.melancholic.fintrace.core.domain.command.BalanceAnchorCommand
import com.github.melancholic.fintrace.core.domain.command.CancelBalanceAnchorCommand
import com.github.melancholic.fintrace.core.domain.command.CreateBalanceAnchorCommand
import com.github.melancholic.fintrace.core.exception.ActionConflictException
import com.github.melancholic.fintrace.core.exception.CoreErrorCode
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.util.TimestampProvider
import org.springframework.stereotype.Service

interface BalanceAnchorValidationService {
    fun validate(command: CreateBalanceAnchorCommand)
    fun validate(command: CancelBalanceAnchorCommand)
}

@Service
class BalanceAnchorValidationServiceImpl(
    private val projectionDAO: BalanceAnchorProjectionDAO,
    private val accountDAO: AccountProjectionDAO,
    private val timestampProvider: TimestampProvider
) : BalanceAnchorValidationService {
    override fun validate(command: CreateBalanceAnchorCommand) {
        checkIdIsFree(command)
        checkAccount(command)
        checkOccurredAt(command)
    }

    private fun checkOccurredAt(command: CreateBalanceAnchorCommand) {
        if (command.occurredAt.toInstant().isAfter(timestampProvider.now())) {
            throw ValidationError("A balance anchor cannot be dated in the future", "occurredAt")
        }

        projectionDAO.latestOccurredAt(command.workspaceId, command.accountId)
            .filter { command.occurredAt.toInstant().isBefore(it) }
            .ifPresent {
                throw ActionConflictException(
                    CoreErrorCode.ANCHOR_ORDER,
                    "Couldn't record balance anchor: it precedes the account's newest anchor ($it)"
                )
            }
    }

    override fun validate(command: CancelBalanceAnchorCommand) {
        checkAccount(command)
        checkAnchorId(command)
    }

    private fun checkAnchorId(command: CancelBalanceAnchorCommand) {
        val requested = projectionDAO.getById(command.workspaceId, command.accountId, command.anchorId)
        if (!projectionDAO.isLast(requested)) {
            throw ActionConflictException(CoreErrorCode.ANCHOR_ORDER, "Couldn't remove balance anchor: only last anchor may be deleted.")
        }
    }

    private fun checkAccount(command: BalanceAnchorCommand<*>) {
        val account = accountDAO.getById(command.workspaceId, command.accountId)
        if (account.archived) {
            throw ActionConflictException(CoreErrorCode.ACCOUNT_ARCHIVED, "Couldn't manage balance anchor: account shouldn't be archived")
        }
    }

    private fun checkIdIsFree(command: CreateBalanceAnchorCommand) {
        val id = command.id ?: return
        if (projectionDAO.exists(command.workspaceId, id)) {
            throw ActionConflictException(CoreErrorCode.ID_TAKEN, "Couldn't create balance anchor '$id': that id is already taken")
        }
    }
}
