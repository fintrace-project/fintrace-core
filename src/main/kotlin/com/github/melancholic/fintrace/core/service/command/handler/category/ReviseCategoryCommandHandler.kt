package com.github.melancholic.fintrace.core.service.command.handler.category

import com.github.melancholic.fintrace.core.dao.EventsDAO
import com.github.melancholic.fintrace.core.domain.command.CommandContext
import com.github.melancholic.fintrace.core.domain.command.ReviseCategoryCommand
import com.github.melancholic.fintrace.core.domain.event.payload.CategoryEventPayload
import com.github.melancholic.fintrace.core.domain.event.payload.CategoryRevised
import com.github.melancholic.fintrace.core.domain.event.payload.CategoryRevisedV1
import com.github.melancholic.fintrace.core.domain.event.touchedAt
import com.github.melancholic.fintrace.core.domain.projection.CategoryProjection
import com.github.melancholic.fintrace.core.exception.ApplicationException
import com.github.melancholic.fintrace.core.service.projection.ProjectionApplier
import com.github.melancholic.fintrace.core.util.TimestampProvider
import com.github.melancholic.fintrace.core.validation.CategoryValidationService
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

@Component
class ReviseCategoryCommandHandler(
    private val timestampProvider: TimestampProvider,
    private val projectionApplier: ProjectionApplier,
    private val validationService: CategoryValidationService,
    eventsDAO: EventsDAO,
) : AbstractCategoryCommandHandler<ReviseCategoryCommand, CategoryProjection, CategoryRevised>(eventsDAO) {
    override val commandType: KClass<out ReviseCategoryCommand> = ReviseCategoryCommand::class

    override fun handle(command: ReviseCategoryCommand, context: CommandContext): CategoryProjection {
        validationService.validate(command)
        val event = registerEvent(command, context, buildEventPayload(command))
        projectionApplier.apply(event)
        return (event.payload as CategoryRevised).projections().single()
            .copy(touchedAt = event.touchedAt())
    }

    private fun buildEventPayload(command: ReviseCategoryCommand): CategoryRevised {
        val current = currentPayload(command.workspaceId, command.categoryId) as? CategoryEventPayload
            ?: throw ApplicationException("Latest event for category '${command.categoryId}' is not an category payload")

        return CategoryRevisedV1(
            id = current.id,
            workspaceId = command.workspaceId,
            name = command.name,
            icon = command.icon,
            parentId = command.parentId,
            kind = current.kind,
            archived = current.archived,
            systemCode = current.systemCode,
            externalRef = current.externalRef,
            recordedAt = timestampProvider.now()
        )
    }
}