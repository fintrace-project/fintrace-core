package com.github.melancholic.fintrace.core.service.command.handler.category

import com.github.melancholic.fintrace.core.dao.EventsDAO
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.domain.command.CommandContext
import com.github.melancholic.fintrace.core.domain.command.SetCategoryArchivedCommand
import com.github.melancholic.fintrace.core.domain.event.payload.CategoryEventPayload
import com.github.melancholic.fintrace.core.domain.event.touchedAt
import com.github.melancholic.fintrace.core.domain.event.payload.CategoryRevised
import com.github.melancholic.fintrace.core.domain.event.payload.CategoryRevisedV1
import com.github.melancholic.fintrace.core.domain.projection.CategoryProjection
import com.github.melancholic.fintrace.core.exception.ApplicationException
import com.github.melancholic.fintrace.core.service.projection.ProjectionApplier
import com.github.melancholic.fintrace.core.util.TimestampProvider
import com.github.melancholic.fintrace.core.validation.CategoryValidationService
import org.springframework.stereotype.Component
import java.util.*
import kotlin.reflect.KClass

@Component
class SetCategoryArchivedCommandHandler(
    private val timestampProvider: TimestampProvider,
    private val projectionApplier: ProjectionApplier,
    private val validationService: CategoryValidationService,
    private val categoryDAO: CategoryProjectionDAO,
    eventsDAO: EventsDAO,
) : AbstractCategoryCommandHandler<SetCategoryArchivedCommand, CategoryProjection, CategoryRevised>(eventsDAO) {

    override val commandType: KClass<out SetCategoryArchivedCommand> = SetCategoryArchivedCommand::class

    override fun handle(command: SetCategoryArchivedCommand, context: CommandContext): CategoryProjection {
        validationService.validate(command)

        if (!command.archived) {
            // Restore only specific category
            return setArchived(command, context, command.categoryId)
        }

        // Archive whole subtree
        return categoryDAO.findSubtreeIds(command.workspaceId, command.categoryId)
            .map { setArchived(command, context, it) }
            .singleOrNull { it.id == command.categoryId }
            ?: throw ApplicationException("Category '${command.categoryId}' was not part of its own subtree")
    }

    private fun setArchived(
        command: SetCategoryArchivedCommand,
        context: CommandContext,
        categoryId: UUID
    ): CategoryProjection {
        val current = currentState(command.workspaceId, categoryId)
        if (current.archived == command.archived) {
            // No event to take the touch time from, so answer with the row as stored
            return categoryDAO.getById(command.workspaceId, categoryId)
        }

        val event = registerEvent(command, context, buildEventPayload(current, command.archived))
        projectionApplier.apply(event)
        return (event.payload as CategoryRevised).projections().single()
            .copy(touchedAt = event.touchedAt())
    }

    private fun currentState(workspaceId: UUID, categoryId: UUID): CategoryEventPayload =
        currentPayload(workspaceId, categoryId) as? CategoryEventPayload
            ?: throw ApplicationException("Latest event for category '$categoryId' is not a category payload")

    private fun buildEventPayload(current: CategoryEventPayload, archived: Boolean) = CategoryRevisedV1(
        id = current.id,
        workspaceId = current.workspaceId,
        parentId = current.parentId,
        name = current.name,
        kind = current.kind,
        icon = current.icon,
        systemCode = current.systemCode,
        archived = archived,
        externalRef = current.externalRef,
        recordedAt = timestampProvider.now()
    )
}
