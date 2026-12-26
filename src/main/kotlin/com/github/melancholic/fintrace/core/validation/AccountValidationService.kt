package com.github.melancholic.fintrace.core.validation

import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.exception.ActionConflictException
import com.github.melancholic.fintrace.core.exception.CoreErrorCode
import com.github.melancholic.fintrace.core.exception.NotFoundEntityException
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.service.IconRegistry
import com.github.melancholic.fintrace.core.validation.ValidationConstants.ACCOUNT_NAME_PATTERN
import com.github.melancholic.fintrace.core.validation.ValidationConstants.MAX_NAME_LENGTH
import org.springframework.stereotype.Service
import java.util.*

interface AccountValidationService {

    fun checkExists(workspaceId: UUID, accountId: UUID)
    fun checkExists(
        workspaceId: UUID,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        fieldName: String,
    )

    fun checkIdIsFree(workspaceId: UUID, id: UUID?)

    fun checkName(name: String?)
    fun checkIcon(icon: String?)
}

@Service
class AccountValidationServiceImpl(
    private val accountDAO: AccountProjectionDAO,
    private val iconRegistry: IconRegistry,
) : AccountValidationService {

    override fun checkExists(workspaceId: UUID, accountId: UUID) {
        if (!accountDAO.exists(workspaceId, accountId)) {
            throw NotFoundEntityException("Account not found (workspaceId='$workspaceId', accountId='$accountId')")
        }
    }

    override fun checkExists(
        workspaceId: UUID,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        fieldName: String,
    ) {
        if (!accountDAO.allExists(workspaceId, accountIds, includeArchived)) {
            throw ValidationError("Not all accounts found (workspaceId='$workspaceId', accountIds=$accountIds)", fieldName)
        }
    }

    override fun checkIdIsFree(workspaceId: UUID, id: UUID?) {
        if (id != null && accountDAO.exists(workspaceId, id)) {
            throw ActionConflictException(CoreErrorCode.ID_TAKEN, "Couldn't create account '$id': that id is already taken")
        }
    }

    override fun checkName(name: String?) {
        if (name.isNullOrBlank()) {
            throw ValidationError("Account name must not be blank", "name")
        }
        val length = name.codePointCount(0, name.length)
        if (length > MAX_NAME_LENGTH) {
            throw ValidationError(
                "Account name must be at most $MAX_NAME_LENGTH characters, was $length",
                "name",
            )
        }
        if (!NAME_REGEX.matches(name)) {
            throw ValidationError("Account name '$name' contains characters that are not permitted", "name")
        }
    }

    override fun checkIcon(icon: String?) {
        if (icon != null && !iconRegistry.contains(icon)) {
            throw ValidationError("Account icon `$icon` is unknown", "icon")
        }
    }

    private companion object {
        val NAME_REGEX = Regex(ACCOUNT_NAME_PATTERN)
    }
}
