package com.github.melancholic.fintrace.core.service.command.handler.account

import com.github.melancholic.fintrace.core.dao.EventsDAO
import com.github.melancholic.fintrace.core.domain.command.CommandContext
import com.github.melancholic.fintrace.core.domain.command.ReviseAccountCommand
import com.github.melancholic.fintrace.core.domain.event.payload.AccountEventPayload
import com.github.melancholic.fintrace.core.domain.event.payload.AccountRevised
import com.github.melancholic.fintrace.core.domain.event.payload.AccountRevisedV1
import com.github.melancholic.fintrace.core.domain.event.touchedAt
import com.github.melancholic.fintrace.core.domain.projection.AccountProjection
import com.github.melancholic.fintrace.core.exception.ApplicationException
import com.github.melancholic.fintrace.core.service.projection.ProjectionApplier
import com.github.melancholic.fintrace.core.util.TimestampProvider
import com.github.melancholic.fintrace.core.validation.AccountCommandValidationService
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

@Component
class ReviseAccountCommandHandler(
    private val timestampProvider: TimestampProvider,
    private val projectionApplier: ProjectionApplier,
    private val validationService: AccountCommandValidationService,
    eventsDAO: EventsDAO,
) : AbstractAccountCommandHandler<ReviseAccountCommand, AccountProjection, AccountRevised>(
    eventsDAO
) {
    override val commandType: KClass<out ReviseAccountCommand> = ReviseAccountCommand::class

    override fun handle(command: ReviseAccountCommand, context: CommandContext): AccountProjection {
        validationService.validate(command)
        val event = registerEvent(command, context, buildEventPayload(command))
        projectionApplier.apply(event)
        return (event.payload as AccountRevised).projections().single().copy(touchedAt = event.touchedAt())
    }

    private fun buildEventPayload(command: ReviseAccountCommand): AccountRevised {
        val current = currentPayload(command.workspaceId, command.accountId) as? AccountEventPayload
            ?: throw ApplicationException("Latest event for account '${command.accountId}' is not an account payload")

        return AccountRevisedV1(
            id = command.accountId,
            workspaceId = command.workspaceId,
            name = command.name,
            currency = current.currency,
            icon = command.icon,
            archived = current.archived,
            externalRef = current.externalRef,
            recordedAt = timestampProvider.now()
        )
    }
}