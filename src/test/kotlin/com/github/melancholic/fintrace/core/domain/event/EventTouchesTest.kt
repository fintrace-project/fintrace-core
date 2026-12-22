package com.github.melancholic.fintrace.core.domain.event

import com.github.melancholic.fintrace.core.domain.event.SamplePayloads.ACCOUNT
import com.github.melancholic.fintrace.core.domain.event.SamplePayloads.CATEGORY
import com.github.melancholic.fintrace.core.domain.event.SamplePayloads.OTHER_ACCOUNT
import com.github.melancholic.fintrace.core.domain.event.SamplePayloads.RECORDED_AT
import com.github.melancholic.fintrace.core.domain.event.SamplePayloads.WORKSPACE
import com.github.melancholic.fintrace.core.domain.event.payload.AccountEventPayload
import com.github.melancholic.fintrace.core.domain.event.payload.BalanceAnchorEventPayload
import com.github.melancholic.fintrace.core.domain.event.payload.CategoryEventPayload
import com.github.melancholic.fintrace.core.domain.event.payload.EventPayload
import com.github.melancholic.fintrace.core.domain.event.payload.OperationEventPayload
import com.github.melancholic.fintrace.core.domain.event.payload.TransferEventPayload
import com.github.melancholic.fintrace.core.service.projection.ProjectionChange
import com.github.melancholic.fintrace.core.service.projection.ProjectionTarget
import org.junit.jupiter.api.Test
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** §4.13 and the 4.15a plan's D2–D3: what each event touches, and that an imported one touches nothing. */
class EventTouchesTest {

    @Test
    fun `an operation touches its account and its category`() {
        listOf(SamplePayloads.operationCreated, SamplePayloads.operationRevised).forEach {
            assertEquals(
                listOf(it.projectionChange(), touch(ProjectionTarget.ACCOUNT, ACCOUNT), touch(ProjectionTarget.CATEGORY, CATEGORY)),
                eventOf(it).projectionChanges(),
                it::class.simpleName,
            )
        }
    }

    @Test
    fun `an account touches itself`() {
        listOf(SamplePayloads.accountCreated, SamplePayloads.accountRevised).forEach {
            assertEquals(
                listOf(it.projectionChange(), touch(ProjectionTarget.ACCOUNT, ACCOUNT)),
                eventOf(it).projectionChanges(),
                it::class.simpleName,
            )
        }
    }

    @Test
    fun `a category touches itself`() {
        listOf(SamplePayloads.categoryCreated, SamplePayloads.categoryRevised).forEach {
            assertEquals(
                listOf(it.projectionChange(), touch(ProjectionTarget.CATEGORY, CATEGORY)),
                eventOf(it).projectionChanges(),
                it::class.simpleName,
            )
        }
    }

    @Test
    fun `a transfer touches both its accounts and no category`() {
        listOf(SamplePayloads.transferCreated, SamplePayloads.transferRevised).forEach {
            assertEquals(
                listOf(it.projectionChange(), touch(ProjectionTarget.ACCOUNT, ACCOUNT, OTHER_ACCOUNT)),
                eventOf(it).projectionChanges(),
                it::class.simpleName,
            )
        }
    }

    @Test
    fun `an anchor touches its account`() {
        val payload = SamplePayloads.anchorCreated

        assertEquals(
            listOf(payload.projectionChange(), touch(ProjectionTarget.ACCOUNT, ACCOUNT)),
            eventOf(payload).projectionChanges(),
        )
    }

    @Test
    fun `a cancellation touches nothing`() {
        // D3: a cancel payload names only what it removes, and looking up the rest would read projection state
        listOf(SamplePayloads.operationCanceled, SamplePayloads.transferCanceled, SamplePayloads.anchorCanceled).forEach {
            assertEquals(listOf(it.projectionChange()), eventOf(it).projectionChanges(), it::class.simpleName)
        }
    }

    @Test
    fun `an imported event touches nothing`() {
        SamplePayloads.all.forEach {
            val event = eventOf(it, importJobId = IMPORT_JOB)

            assertNull(event.touchedAt(), it::class.simpleName)
            assertEquals(listOf(it.projectionChange()), event.projectionChanges(), it::class.simpleName)
        }
    }

    @Test
    fun `a touch takes the event's recorded time`() {
        assertEquals(RECORDED_AT, eventOf(SamplePayloads.operationCreated).touchedAt())
    }

    private fun touch(target: ProjectionTarget, vararg ids: UUID) =
        ProjectionChange.Touch(target = target, workspaceId = WORKSPACE, ids = ids.toSet(), touchedAt = RECORDED_AT)

    private fun eventOf(payload: EventPayload, importJobId: UUID? = null) = Event(
        id = 1L,
        workspaceId = payload.workspaceId,
        entityType = when (payload) {
            is OperationEventPayload -> EntityType.OPERATION
            is AccountEventPayload -> EntityType.ACCOUNT
            is CategoryEventPayload -> EntityType.CATEGORY
            is TransferEventPayload -> EntityType.TRANSFER
            is BalanceAnchorEventPayload -> EntityType.BALANCE_ANCHOR
            else -> error("no entity type for ${payload::class.simpleName}")
        },
        entityId = payload.id,
        eventType = payload.eventType(),
        payload = payload,
        occurredAt = SamplePayloads.OCCURRED_AT.toInstant(),
        recordedAt = payload.recordedAt,
        recordedBy = RECORDER,
        importJobId = importJobId,
    )

    private companion object {
        val RECORDER: UUID = UUID.fromString("01930000-0000-7000-8000-00000000b001")
        val IMPORT_JOB: UUID = UUID.fromString("01930000-0000-7000-8000-00000000b002")
    }
}
