package com.github.melancholic.fintrace.core.service.command.handler.operation

import com.github.melancholic.fintrace.core.dao.EventsDAO
import com.github.melancholic.fintrace.core.domain.command.CancelOperationCommand
import com.github.melancholic.fintrace.core.domain.command.CommandContext
import com.github.melancholic.fintrace.core.domain.event.payload.OperationCanceled
import com.github.melancholic.fintrace.core.domain.event.payload.OperationCanceledV1
import com.github.melancholic.fintrace.core.domain.event.projectionChanges
import com.github.melancholic.fintrace.core.service.projection.ProjectionApplier
import com.github.melancholic.fintrace.core.validation.OperationValidationService
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

@Component
class CancelOperationCommandHandler(
    private val projectionApplier: ProjectionApplier,
    private val validationService: OperationValidationService,
    eventsDAO: EventsDAO,
) : AbstractOperationCommandHandler<CancelOperationCommand, Unit, OperationCanceled>(
    eventsDAO
) {
    override val commandType: KClass<out CancelOperationCommand> = CancelOperationCommand::class

    override fun handle(command: CancelOperationCommand, context: CommandContext) {
        validationService.validate(command)
        val event = registerEvent(command, context, buildEventPayload(command, context))
        projectionApplier.apply(event)
    }

    private fun buildEventPayload(command: CancelOperationCommand, context: CommandContext): OperationCanceled {
        return OperationCanceledV1(
            id = command.operationId,
            workspaceId = command.workspaceId,
            recordedAt = context.recordedAt
        )
    }
}