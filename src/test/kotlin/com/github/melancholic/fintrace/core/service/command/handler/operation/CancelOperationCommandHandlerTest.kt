package com.github.melancholic.fintrace.core.service.command.handler.operation

import com.github.melancholic.fintrace.core.domain.command.CancelOperationCommand
import com.github.melancholic.fintrace.core.domain.event.EntityType
import com.github.melancholic.fintrace.core.domain.event.EventType
import com.github.melancholic.fintrace.core.domain.event.payload.OperationCanceledV1
import com.github.melancholic.fintrace.core.exception.NotFoundEntityException
import com.github.melancholic.fintrace.core.service.command.handler.operation.HandlerFixtures.CONTEXT
import com.github.melancholic.fintrace.core.service.command.handler.operation.HandlerFixtures.OPERATION
import com.github.melancholic.fintrace.core.service.command.handler.operation.HandlerFixtures.RECORDED_AT
import com.github.melancholic.fintrace.core.service.command.handler.operation.HandlerFixtures.RECORDER
import com.github.melancholic.fintrace.core.service.command.handler.operation.HandlerFixtures.WORKSPACE
import com.github.melancholic.fintrace.core.service.projection.ProjectionTarget
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The cancel handler in isolation. Its projection effect is a removal, not a row. */
class CancelOperationCommandHandlerTest {

    private val events = RecordingEventsDAO()
    private val projections = RecordingProjectionApplier()
    private val validation = RecordingValidation()

    private fun handler(validation: RecordingValidation = this.validation) = CancelOperationCommandHandler(
        projectionApplier = projections,
        validationService = validation,
        eventsDAO = events,
    )

    @Test
    fun `appends one event and removes one row`() {
        handler().handle(command(), CONTEXT)

        assertEquals(1, events.registered.size)
        val removal = projections.removals.single()
        assertEquals(ProjectionTarget.OPERATION, removal.target)
        assertEquals(WORKSPACE, removal.workspaceId)
        assertEquals(setOf(OPERATION), removal.ids)
        assertTrue(projections.writtenRows.isEmpty(), "a cancellation writes no row")
    }

    @Test
    fun `classifies the event as a cancellation of the operation named by the command`() {
        handler().handle(command(), CONTEXT)

        val event = events.registered.single()
        assertEquals(EntityType.OPERATION, event.entityType)
        assertEquals(EventType.CANCELLED, event.eventType)
        // The event must name the operation it cancels; a fresh id would leave the row in place
        // and the log pointing at an aggregate that never existed.
        assertEquals(OPERATION, event.entityId)
    }

    @Test
    fun `records the cancellation without restating the operation's state`() {
        handler().handle(command(), CONTEXT)

        val payload = events.registered.single().payload as OperationCanceledV1
        // The resulting state of a cancellation is "gone", so the payload identifies rather than
        // describes; the previous event still holds what was cancelled.
        assertEquals(OPERATION, payload.id)
        assertEquals(WORKSPACE, payload.workspaceId)
        assertEquals(RECORDED_AT, payload.recordedAt)
        assertEquals(1, payload.version)
    }

    @Test
    fun `records the caller carried by the context`() {
        handler().handle(command(), CONTEXT)

        assertEquals(RECORDER, events.registered.single().recordedBy)
    }

    @Test
    fun `removes the row the event names`() {
        handler().handle(command(), CONTEXT)

        val event = events.registered.single()
        val removal = projections.removals.single()
        assertEquals(event.workspaceId, removal.workspaceId)
        assertEquals(setOf(event.entityId), removal.ids)
    }

    @Test
    fun `validates before appending anything`() {
        val rejecting = RecordingValidation(NotFoundEntityException("no such operation"))

        assertFailsWith<NotFoundEntityException> { handler(rejecting).handle(command(), CONTEXT) }

        // Cancelling twice arrives here: the row is already gone, so validation rejects and the
        // log gains nothing.
        assertEquals(1, rejecting.calls)
        assertTrue(events.registered.isEmpty())
        assertTrue(projections.applied.isEmpty())
    }

    private fun command() = CancelOperationCommand(
        workspaceId = WORKSPACE,
        operationId = OPERATION,
    )
}
