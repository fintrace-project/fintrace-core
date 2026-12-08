package com.github.melancholic.fintrace.core.service.command.handler.account

import com.github.melancholic.fintrace.core.dao.EventsDAO
import com.github.melancholic.fintrace.core.domain.command.CommandContext
import com.github.melancholic.fintrace.core.domain.command.CreateAccountCommand
import com.github.melancholic.fintrace.core.domain.command.CreateBalanceAnchorCommand
import com.github.melancholic.fintrace.core.domain.event.payload.AccountCreated
import com.github.melancholic.fintrace.core.domain.event.payload.AccountCreatedV1
import com.github.melancholic.fintrace.core.domain.event.touchedAt
import com.github.melancholic.fintrace.core.domain.projection.AccountProjection
import com.github.melancholic.fintrace.core.service.command.CommandDispatcher
import com.github.melancholic.fintrace.core.service.projection.ProjectionApplier
import com.github.melancholic.fintrace.core.util.TimestampProvider
import com.github.melancholic.fintrace.core.util.UUIDGenerator
import com.github.melancholic.fintrace.core.validation.AccountCommandValidationService
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

@Component
class CreateAccountCommandHandler(
    private val timestampProvider: TimestampProvider,
    private val uuidGenerator: UUIDGenerator,
    private val projectionApplier: ProjectionApplier,
    private val validationService: AccountCommandValidationService,
    private val commandDispatcher: CommandDispatcher,
    eventsDAO: EventsDAO,
) : AbstractAccountCommandHandler<CreateAccountCommand, AccountProjection, AccountCreated>(eventsDAO) {
    override val commandType: KClass<out CreateAccountCommand> = CreateAccountCommand::class

    override fun handle(command: CreateAccountCommand, context: CommandContext): AccountProjection {
        validationService.validate(command)

        val payload = buildEventPayload(command)
        val event = registerEvent(command, context, payload)

        projectionApplier.apply(event)
        val anchor = command.initialBalance?.let {
            commandDispatcher.dispatch(
                CreateBalanceAnchorCommand(
                    workspaceId = command.workspaceId,
                    accountId = payload.id,
                    value = it,
                    occurredAt = command.initialBalanceAt ?: timestampProvider.now(),
                ),
                context
            )
        }
        // The opening anchor's event touches the account again, after the account's own
        val touchedAt = event.touchedAt()?.let { anchor?.projection?.recordedAt ?: it }
        return payload.projections().single().copy(touchedAt = touchedAt)
    }

    private fun buildEventPayload(command: CreateAccountCommand): AccountCreated {
        return AccountCreatedV1(
            id = command.id ?: uuidGenerator.nextUUID(),
            workspaceId = command.workspaceId,
            name = command.name,
            currency = command.currency,
            icon = command.icon,
            archived = false,
            externalRef = command.externalRef,
            recordedAt = timestampProvider.now()
        )
    }
}