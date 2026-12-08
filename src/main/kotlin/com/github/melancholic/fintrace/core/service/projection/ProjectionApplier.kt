package com.github.melancholic.fintrace.core.service.projection

import com.github.melancholic.fintrace.core.dao.projection.ProjectionDAORegistry
import com.github.melancholic.fintrace.core.dao.projection.TouchableProjectionDAO
import com.github.melancholic.fintrace.core.domain.event.Event
import com.github.melancholic.fintrace.core.domain.event.projectionChanges
import com.github.melancholic.fintrace.core.domain.projection.Projection
import com.github.melancholic.fintrace.core.exception.ApplicationException
import org.springframework.stereotype.Service
import java.util.*

interface ProjectionApplier {
    fun apply(event: Event)
    fun clear(workspaceId: UUID)
}

@Service
class ProjectionApplierImpl(
    private val projectionDAORegistry: ProjectionDAORegistry
) : ProjectionApplier {

    override fun apply(event: Event) = event.projectionChanges().forEach { apply(it) }

    override fun clear(workspaceId: UUID) {
        projectionDAORegistry.asList().forEach { it.removeAll(workspaceId) }
    }

    private fun apply(change: ProjectionChange) {
        when (change) {
            is ProjectionChange.Create -> change.rows.forEach { create(it) }
            is ProjectionChange.Update -> change.rows.forEach { update(it) }
            is ProjectionChange.Remove -> remove(change)
            is ProjectionChange.Touch -> touch(change)
        }
    }

    private fun <P : Projection> create(row: P) {
        projectionDAORegistry.resolve(row.javaClass).create(row)
    }

    private fun <P : Projection> update(row: P) {
        projectionDAORegistry.resolve(row.javaClass).update(row)
    }

    private fun remove(change: ProjectionChange.Remove) {
        projectionDAORegistry.resolve(change.target).remove(change.workspaceId, change.ids)
    }

    private fun touch(change: ProjectionChange.Touch) {
        val projectionDAO = projectionDAORegistry.resolve(change.target)
        if (projectionDAO is TouchableProjectionDAO<*>) {
            projectionDAO.touch(
                change.workspaceId,
                change.ids,
                change.touchedAt
            )
        } else {
            throw ApplicationException("Projection '${change.target}' cannot be touched")
        }
    }
}
