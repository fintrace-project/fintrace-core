package com.github.melancholic.fintrace.core.dao.projection

import com.github.melancholic.fintrace.core.dao.mapper.BalanceAnchorProjectionRowMapper
import com.github.melancholic.fintrace.core.domain.projection.BalanceAnchorProjection
import com.github.melancholic.fintrace.core.exception.*
import com.github.melancholic.fintrace.core.service.projection.ProjectionTarget
import com.github.melancholic.fintrace.core.util.getInstant
import com.github.melancholic.fintrace.core.util.toSqlParam
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.*

interface BalanceAnchorProjectionDAO : ProjectionDAO<BalanceAnchorProjection> {
    override fun projectionTarget() = ProjectionTarget.BALANCE_ANCHOR
    override fun supportedClass() = BalanceAnchorProjection::class.java

    override fun create(projection: BalanceAnchorProjection): UUID
    override fun update(projection: BalanceAnchorProjection): BalanceAnchorProjection = throw OperationIsNotApplicableException()

    override fun getById(workspaceId: UUID, id: UUID): BalanceAnchorProjection

    fun getAll(workspaceId: UUID, accountId: UUID): List<BalanceAnchorProjection>
    fun getById(
        workspaceId: UUID,
        accountId: UUID,
        anchorId: UUID,
    ): BalanceAnchorProjection

    fun isLast(requested: BalanceAnchorProjection): Boolean
    fun latestOccurredAt(workspaceId: UUID, accountId: UUID): Optional<Instant>
    fun exists(workspaceId: UUID, anchorId: UUID): Boolean
}

@Repository
class BalanceAnchorProjectionDAOImpl(
    private val jdbc: JdbcClient,
    private val rowMapper: BalanceAnchorProjectionRowMapper,
) : BalanceAnchorProjectionDAO {

    override fun create(projection: BalanceAnchorProjection): UUID = try {
        jdbc.sql(INSERT)
            .param("id", projection.id)
            .param("workspaceId", projection.workspaceId)
            .param("accountId", projection.accountId)
            .param("value", projection.value)
            .param("externalRef", projection.externalRef)
            .param("occurredAt", projection.occurredAt)
            .param("occurredOffset", projection.occurredAt.offset.totalSeconds)
            .param("recordedAt", projection.recordedAt.toSqlParam())
            .query(UUID::class.java)
            .single()
    } catch (_: DuplicateKeyException) {
        throw ActionConflictException(CoreErrorCode.ID_TAKEN, "Couldn't create balance anchor '${projection.id}': that id is already taken")
    }

    override fun getById(workspaceId: UUID, id: UUID): BalanceAnchorProjection = jdbc.sql(SELECT_BY_ID)
        .param("id", id)
        .param("workspaceId", workspaceId)
        .query(rowMapper).optional()
        .orElseThrow { NotFoundEntityException("Balance Anchor not found in workspace (workspaceId='$workspaceId', anchorId='$id')") }

    override fun getAll(workspaceId: UUID, accountId: UUID): List<BalanceAnchorProjection> = jdbc.sql(SELECT_ALL_BY_ACCOUNT_ID)
        .param("workspaceId", workspaceId)
        .param("accountId", accountId)
        .query(rowMapper)
        .list()

    override fun getById(
        workspaceId: UUID,
        accountId: UUID,
        anchorId: UUID,
    ): BalanceAnchorProjection = jdbc.sql(SELECT_BY_WORKSPACE_ACCOUNT_ANCHOR)
        .param("workspaceId", workspaceId)
        .param("accountId", accountId)
        .param("anchorId", anchorId)
        .query(rowMapper).optional()
        .orElseThrow {
            NotFoundEntityException(
                "Balance Anchor not found for account (workspaceId='$workspaceId', accountId='$accountId', anchorId='$anchorId')",
            )
        }

    override fun isLast(requested: BalanceAnchorProjection): Boolean = jdbc.sql(IS_LATEST)
        .param("workspaceId", requested.workspaceId)
        .param("accountId", requested.accountId)
        .param("anchorId", requested.id)
        .query(Boolean::class.java)
        .optional()
        .orElseThrow { ApplicationException("Couldn't check that the balance anchor is the latest: nothing was returned") }

    override fun latestOccurredAt(workspaceId: UUID, accountId: UUID): Optional<Instant> = jdbc.sql(SELECT_LATEST_OCCURRED_AT)
        .param("workspaceId", workspaceId)
        .param("accountId", accountId)
        .query { rs, _ -> rs.getInstant("occurred_at") }
        .optional()

    override fun removeAll(workspaceId: UUID) {
        jdbc.sql(DELETE_BY_WORKSPACE)
            .param("workspaceId", workspaceId)
            .update()
    }

    override fun remove(workspaceId: UUID, ids: Set<UUID>) {
        jdbc.sql(DELETE_BY_IDS_AND_WORKSPACE)
            .param("workspaceId", workspaceId)
            .param("ids", ids)
            .update()
    }

    override fun exists(workspaceId: UUID, anchorId: UUID): Boolean = jdbc.sql(CHECK_EXISTS)
        .param("id", anchorId)
        .param("workspaceId", workspaceId)
        .query(Boolean::class.java)
        .single()

    companion object {
        const val TABLE_NAME = "t_balance_anchors"
        const val ALL_COLUMNS = "id, workspace_id, account_id, value, occurred_at, occurred_offset, external_ref, recorded_at"

        const val INSERT = """
            INSERT INTO $TABLE_NAME ($ALL_COLUMNS)
            VALUES (:id, :workspaceId, :accountId, :value, :occurredAt, :occurredOffset, :externalRef, :recordedAt)
            RETURNING id
        """

        const val SELECT_ALL = """
            SELECT $ALL_COLUMNS
            from $TABLE_NAME
            WHERE workspace_id = :workspaceId
        """

        const val SELECT_ALL_BY_ACCOUNT_ID = SELECT_ALL + """
             AND account_id = :accountId
             ORDER BY occurred_at DESC, id DESC
        """

        const val SELECT_BY_WORKSPACE_ACCOUNT_ANCHOR = SELECT_ALL + """
             AND account_id = :accountId
             AND id = :anchorId
        """

        private const val LATEST_ANCHOR_OF_ACCOUNT = """
            FROM $TABLE_NAME
            WHERE workspace_id = :workspaceId AND account_id = :accountId
            ORDER BY occurred_at DESC, id DESC
            LIMIT 1
        """

        const val SELECT_LATEST_OCCURRED_AT = "SELECT occurred_at $LATEST_ANCHOR_OF_ACCOUNT"

        const val IS_LATEST = """
            SELECT :anchorId = (SELECT id $LATEST_ANCHOR_OF_ACCOUNT)
        """

        const val SELECT_BY_ID = SELECT_ALL + """
            AND id = :id
        """

        const val DELETE_BY_WORKSPACE = """
            DELETE from $TABLE_NAME WHERE workspace_id = :workspaceId
        """

        const val DELETE_BY_IDS_AND_WORKSPACE = "$DELETE_BY_WORKSPACE AND id IN (:ids)"

        const val CHECK_EXISTS = """
            SELECT EXISTS(SELECT 1 FROM $TABLE_NAME WHERE workspace_id = :workspaceId AND id = :id)
        """
    }
}
