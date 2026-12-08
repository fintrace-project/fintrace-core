package com.github.melancholic.fintrace.core.facade

import com.github.melancholic.fintrace.core.domain.command.Command
import com.github.melancholic.fintrace.core.domain.command.CommandContext
import com.github.melancholic.fintrace.core.domain.entity.WorkspaceStatus
import com.github.melancholic.fintrace.core.security.IdentityProvider
import com.github.melancholic.fintrace.core.service.WorkspaceService
import com.github.melancholic.fintrace.core.service.command.CommandDispatcher
import com.github.melancholic.fintrace.core.util.TimestampProvider
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

sealed interface CommandFacade : RestFacade {
    fun <R> processCommand(command: Command<R>): R
}

@Service
class CommandFacadeImpl(
    private val commandDispatcher: CommandDispatcher,
    private val identityProvider: IdentityProvider,
    private val workspaceService: WorkspaceService,
    private val timestampProvider: TimestampProvider
) : CommandFacade {

    @Transactional
    override fun <R> processCommand(command: Command<R>): R {
        val userId = identityProvider.currentUserId()
        val workspace = workspaceService.requireWritable(userId, command.workspaceId)
        val context = CommandContext(initiator = userId, recordedAt = timestampProvider.now())
        val result = commandDispatcher.dispatch(command, context)
        workspaceService.touchWorkspace(userId, workspace.id, context.recordedAt)
        if (workspace.status == WorkspaceStatus.NEW) workspaceService.activateWorkspace(userId, command.workspaceId)
        return result
    }
}
