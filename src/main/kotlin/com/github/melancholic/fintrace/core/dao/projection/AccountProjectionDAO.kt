package com.github.melancholic.fintrace.core.dao.projection

import com.github.melancholic.fintrace.core.domain.projection.AccountProjection
import com.github.melancholic.fintrace.core.exception.ActionConflictException
import com.github.melancholic.fintrace.core.exception.ApplicationException
import com.github.melancholic.fintrace.core.exception.CoreErrorCode
import com.github.melancholic.fintrace.core.exception.NotFoundEntityException
import com.github.melancholic.fintrace.core.service.projection.ProjectionTarget
import com.github.melancholic.fintrace.core.util.toSqlParam
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.*

interface AccountProjectionDAO : TouchableProjectionDAO<AccountProjection> {
    override fun projectionTarget() = ProjectionTarget.ACCOUNT
    override fun supportedClass() = AccountProjection::class.java

    override fun create(projection: AccountProjection): UUID
    override fun update(projection: AccountProjection): AccountProjection
    override fun getById(workspaceId: UUID, id: UUID): AccountProjection
    override fun touch(
        workspaceId: UUID,
        ids: Set<UUID>,
        touchedAt: Instant
    )

    fun remove(workspaceId: UUID, accountId: UUID)
    fun exists(workspaceId: UUID, accountId: UUID): Boolean
    fun allExists(
        workspaceId: UUID,
        accountIds: Set<UUID>,
        includeArchived: Boolean
    ): Boolean
    fun getAllAccounts(workspaceId: UUID, includeArchived: Boolean): List<AccountProjection>
}

@Repository
class AccountProjectionDAOImpl(
    private val jdbc: JdbcClient
) : AccountProjectionDAO {

    override fun create(projection: AccountProjection): UUID = try {
        jdbc.sql(INSERT)
            .param("id", projection.id)
            .param("workspaceId", projection.workspaceId)
            .param("name", projection.name)
            .param("currency", projection.currency)
            .param("icon", projection.icon)
            .param("archived", projection.archived)
            .param("externalRef", projection.externalRef)
            .param("recordedAt", projection.recordedAt.toSqlParam())
            .query(UUID::class.java)
            .single()
    } catch (_: DuplicateKeyException) {
        throw ActionConflictException(
            CoreErrorCode.ID_TAKEN,
            "Couldn't create account '${projection.id}': that id is already taken"
        )
    }

    override fun update(projection: AccountProjection): AccountProjection = jdbc.sql(UPDATE)
        .param("id", projection.id)
        .param("workspaceId", projection.workspaceId)
        .param("name", projection.name)
        .param("currency", projection.currency)
        .param("icon", projection.icon)
        .param("archived", projection.archived)
        .param("externalRef", projection.externalRef)
        .param("recordedAt", projection.recordedAt.toSqlParam())
        .query(AccountProjection::class.java)
        .optional()
        .orElseThrow {
            ApplicationException("Couldn't update account '${projection.id}': no such row in workspace '${projection.workspaceId}'")
        }

    override fun getById(workspaceId: UUID, id: UUID): AccountProjection =
        jdbc.sql(SELECT_BY_ID).param("id", id).param("workspaceId", workspaceId)
            .query(AccountProjection::class.java).optional()
            .orElseThrow { NotFoundEntityException("Account not found into workspace (workspaceId='$workspaceId', accountId='$id')") }

    override fun touch(
        workspaceId: UUID,
        ids: Set<UUID>,
        touchedAt: Instant
    ) {
        jdbc.sql(TOUCH)
            .param("workspaceId", workspaceId)
            .param("ids", ids)
            .param("touchedAt", touchedAt.toSqlParam())
            .update()
    }

    override fun remove(workspaceId: UUID, accountId: UUID) {
        remove(workspaceId, setOf(accountId))
    }

    override fun exists(workspaceId: UUID, accountId: UUID): Boolean = jdbc.sql(CHECK_EXISTS)
        .param("id", accountId)
        .param("workspaceId", workspaceId)
        .query(Boolean::class.java)
        .single()

    override fun allExists(
        workspaceId: UUID,
        accountIds: Set<UUID>,
        includeArchived: Boolean
    ): Boolean {
        val existingIds = jdbc.sql(CHECK_ALL_EXISTS)
            .param("workspaceId", workspaceId)
            .param("ids", accountIds)
            .param("archived", includeArchived)
            .query(UUID::class.java)
            .list().filterNotNull().toSet()
        return (accountIds - existingIds).isEmpty()
    }

    override fun getAllAccounts(workspaceId: UUID, includeArchived: Boolean): List<AccountProjection> {
        var sql = SELECT_ALL
        if (!includeArchived) {
            sql += " AND not archived"
        }

        return jdbc.sql(sql)
            .param("workspaceId", workspaceId)
            .query(AccountProjection::class.java)
            .list()
            .filterNotNull()
    }

    override fun removeAll(workspaceId: UUID) {
        jdbc.sql(DELETE_BY_WORKSPACE).param("workspaceId", workspaceId).update()
    }

    override fun remove(workspaceId: UUID, ids: Set<UUID>) {
        jdbc.sql(DELETE_BY_IDS_AND_WORKSPACE).param("workspaceId", workspaceId).param("ids", ids).update()
    }

    companion object {
        const val TABLE_NAME = "t_accounts"
        const val ALL_COLUMNS =
            "id, workspace_id, name, currency, archived, recorded_at, icon, external_ref, touched_at"
        const val INSERTABLE_COLUMNS = "id, workspace_id, name, currency, archived, recorded_at, icon, external_ref"

        const val INSERT = """
            INSERT INTO $TABLE_NAME ($INSERTABLE_COLUMNS)
            VALUES (:id, :workspaceId, :name, :currency, :archived, :recordedAt, :icon, :externalRef)
            RETURNING id
        """

        const val UPDATE = """
            UPDATE $TABLE_NAME
            SET name = :name, currency = :currency, archived = :archived, recorded_at = :recordedAt, icon = :icon, external_ref = :externalRef
            WHERE workspace_id = :workspaceId AND id = :id
            RETURNING $ALL_COLUMNS
        """

        const val TOUCH = """
            UPDATE $TABLE_NAME
            SET touched_at = :touchedAt
            WHERE workspace_id = :workspaceId AND id IN (:ids) AND (touched_at IS NULL OR touched_at < :touchedAt)
        """

        const val SELECT_ALL = """
            SELECT $ALL_COLUMNS
            from $TABLE_NAME
            WHERE workspace_id = :workspaceId
        """

        const val SELECT_BY_ID = SELECT_ALL + """
            AND id = :id
        """

        const val CHECK_EXISTS = """
            SELECT EXISTS(SELECT 1 FROM $TABLE_NAME WHERE workspace_id = :workspaceId AND id = :id)
        """

        const val CHECK_ALL_EXISTS = """
            SELECT id FROM $TABLE_NAME WHERE workspace_id = :workspaceId AND id IN (:ids)
            AND (:archived OR NOT archived)
        """

        const val DELETE_BY_WORKSPACE = """
            DELETE from $TABLE_NAME WHERE workspace_id = :workspaceId
        """

        const val DELETE_BY_IDS_AND_WORKSPACE = """
            DELETE from $TABLE_NAME WHERE workspace_id = :workspaceId AND id IN (:ids)
        """
    }
}
