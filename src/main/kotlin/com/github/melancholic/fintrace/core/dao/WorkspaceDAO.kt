package com.github.melancholic.fintrace.core.dao

import com.github.melancholic.fintrace.core.api.v1.dto.CreateWorkspaceRequest
import com.github.melancholic.fintrace.core.api.v1.dto.EditWorkspaceRequest
import com.github.melancholic.fintrace.core.domain.entity.Workspace
import com.github.melancholic.fintrace.core.domain.entity.WorkspacePurgeData
import com.github.melancholic.fintrace.core.domain.entity.WorkspaceStatus
import com.github.melancholic.fintrace.core.util.TimestampProvider
import com.github.melancholic.fintrace.core.util.UUIDGenerator
import com.github.melancholic.fintrace.core.util.toSqlParam
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.*

interface WorkspaceDAO {

    fun create(userId: UUID, request: CreateWorkspaceRequest): UUID

    fun get(userId: UUID, workspaceId: UUID): Optional<Workspace>

    fun getAllWorkspaces(userId: UUID, includeArchived: Boolean): List<Workspace>

    fun update(
        userId: UUID,
        workspaceId: UUID,
        request: EditWorkspaceRequest,
        version: Long
    ): Int

    fun changeStatus(
        userId: UUID,
        workspaceId: UUID,
        sourceStatuses: Set<WorkspaceStatus>,
        newStatus: WorkspaceStatus
    ): Boolean

    fun changeStatus(
        userId: UUID,
        workspaceId: UUID,
        sourceStatuses: Set<WorkspaceStatus>,
        newStatus: WorkspaceStatus,
        version: Long?
    ): Boolean

    fun touch(
        userId: UUID,
        workspaceId: UUID,
        touchedAt: Instant
    ): Boolean

    fun startImport(
        userId: UUID,
        workspaceId: UUID,
        jobId: UUID,
        version: Long
    ): Boolean

    fun finishImport(
        userId: UUID,
        workspaceId: UUID,
        jobId: UUID,
        newStatus: WorkspaceStatus
    ): Boolean

    fun isEmpty(workspaceId: UUID): Boolean

    fun findDeletedBefore(cutoff: Instant, limit: Int = 100): List<WorkspacePurgeData>

    fun purgeWorkspace(workspacePurgeData: WorkspacePurgeData): Boolean

    fun resetWorkspaceStatusIfImportAbandoned(id: UUID, staleBefore: Instant): Optional<Workspace>

    fun resetMultipleWorkspacesWithAbandonedImport(chunkSize: Int, staleBefore: Instant): List<UUID>
}

@Repository
class WorkspaceDAOImpl(
    private val jdbc: JdbcClient,
    private val uuidGenerator: UUIDGenerator,
    private val timestampProvider: TimestampProvider
) : WorkspaceDAO {

    override fun create(userId: UUID, request: CreateWorkspaceRequest): UUID {
        val workspaceId = jdbc.sql(CREATE_WORKSPACE)
            .param("id", uuidGenerator.nextUUID())
            .param("name", request.workspaceName)
            .param("status", WorkspaceStatus.NEW.name)
            .param("ownerId", userId)
            .param("defaultCurrency", request.defaultCurrency)
            .param("createdAt", timestampProvider.now().toSqlParam())
            .query(UUID::class.java)
            .single()

        return workspaceId
    }

    override fun get(userId: UUID, workspaceId: UUID): Optional<Workspace> = jdbc.sql(GET_BY_ID_AND_OWNER_ID)
        .param("id", workspaceId)
        .param("ownerId", userId)
        .query(Workspace::class.java)
        .optional()

    @Suppress("UNCHECKED_CAST")
    override fun getAllWorkspaces(userId: UUID, includeArchived: Boolean): List<Workspace> {
        val excludedStatuses = mutableSetOf(WorkspaceStatus.DELETED.name)
        if (!includeArchived) {
            excludedStatuses.add(WorkspaceStatus.ARCHIVED.name)
        }

        return jdbc.sql(SELECT_ALL_PER_OWNER)
            .param("ownerId", userId)
            .param("excludedStatuses", excludedStatuses)
            .query(Workspace::class.java)
            .list() as List<Workspace>
    }

    override fun update(
        userId: UUID,
        workspaceId: UUID,
        request: EditWorkspaceRequest,
        version: Long
    ): Int {
        val queryBuilder = jdbc.sql(updateSql(request))
            .param("ownerId", userId)
            .param("id", workspaceId)
            .param("updatedAt", timestampProvider.now().toSqlParam())
            .param("version", version)

        request.workspaceName?.let { queryBuilder.param("name", it) }
        request.defaultCurrency?.let { queryBuilder.param("defaultCurrency", it) }

        return queryBuilder.update()
    }

    override fun changeStatus(
        userId: UUID,
        workspaceId: UUID,
        sourceStatuses: Set<WorkspaceStatus>,
        newStatus: WorkspaceStatus
    ): Boolean = changeStatus(userId, workspaceId, sourceStatuses, newStatus, null)

    override fun changeStatus(
        userId: UUID,
        workspaceId: UUID,
        sourceStatuses: Set<WorkspaceStatus>,
        newStatus: WorkspaceStatus,
        version: Long?,
    ): Boolean {
        val sql = if (version == null) CHANGE_STATUS else "$CHANGE_STATUS AND version = :version"

        val builder = jdbc.sql(sql)
            .param("ownerId", userId)
            .param("id", workspaceId)
            .param("updatedAt", timestampProvider.now().toSqlParam())
            .param("newStatus", newStatus.name)
            .param("sourceStatuses", sourceStatuses.map { it.name })

        if (version != null) {
            builder.param("version", version)
        }

        val updated = builder.update()
        if (updated > 1) {
            throw IllegalStateException("Updated status change failed: were resolved more than 1 records for update (found: $updated)")
        }
        return updated == 1
    }

    override fun touch(
        userId: UUID,
        workspaceId: UUID,
        touchedAt: Instant
    ): Boolean = jdbc.sql(TOUCH)
        .param("workspaceId", workspaceId)
        .param("ownerId", userId)
        .param("touchedAt", touchedAt.toSqlParam())
        .update() == 1

    override fun startImport(
        userId: UUID,
        workspaceId: UUID,
        jobId: UUID,
        version: Long
    ): Boolean = jdbc.sql(START_IMPORT)
        .param("ownerId", userId)
        .param("id", workspaceId)
        .param("jobId", jobId)
        .param("updatedAt", timestampProvider.now().toSqlParam())
        .param("version", version)
        .update() == 1

    override fun finishImport(
        userId: UUID,
        workspaceId: UUID,
        jobId: UUID,
        newStatus: WorkspaceStatus
    ): Boolean = jdbc.sql(FINISH_IMPORT)
        .param("ownerId", userId)
        .param("id", workspaceId)
        .param("jobId", jobId)
        .param("newStatus", newStatus.name)
        .param("updatedAt", timestampProvider.now().toSqlParam())
        .update() == 1

    override fun isEmpty(workspaceId: UUID): Boolean = jdbc.sql("SELECT fn_is_workspace_empty(:workspaceId)")
        .param("workspaceId", workspaceId)
        .query(Boolean::class.java)
        .single()

    override fun findDeletedBefore(cutoff: Instant, limit: Int): List<WorkspacePurgeData> = jdbc.sql(FIND_CANDIDATES_FOR_PURGE)
        .param("cutoffDateTime", cutoff.toSqlParam())
        .param("limit", limit)
        .query(WorkspacePurgeData::class.java)
        .list() as List<WorkspacePurgeData>

    override fun purgeWorkspace(workspacePurgeData: WorkspacePurgeData): Boolean = jdbc.sql(PURGE_WORKSPACE)
        .param("workspaceId", workspacePurgeData.id)
        .param("version", workspacePurgeData.version)
        .update() == 1

    override fun resetWorkspaceStatusIfImportAbandoned(id: UUID, staleBefore: Instant): Optional<Workspace> =
        jdbc.sql(RESET_STATUS_IF_ABANDONED_IMPORT)
            .param("workspaceId", id)
            .param("staleBefore", staleBefore.toSqlParam())
            .param("updatedAt", timestampProvider.now().toSqlParam())
            .query(Workspace::class.java)
            .optional()

    override fun resetMultipleWorkspacesWithAbandonedImport(chunkSize: Int, staleBefore: Instant): List<UUID> =
        jdbc.sql(RESET_MULTIPLE_WORKSPACES_WITH_ABANDONED_IMPORT)
            .param("chunkSize", chunkSize)
            .param("staleBefore", staleBefore.toSqlParam())
            .param("updatedAt", timestampProvider.now().toSqlParam())
            .query(UUID::class.java)
            .list() as List<UUID>

    private fun updateSql(request: EditWorkspaceRequest): String = buildString {
        append("UPDATE t_workspaces SET")
        request.workspaceName?.let { append(" name = :name,") }
        request.defaultCurrency?.let { append(" default_currency = :defaultCurrency,") }
        append(" updated_at = :updatedAt,")
        append(" version = version + 1")
        append(" WHERE id = :id")
        append(" AND owner_id = :ownerId")
        append(" AND status <> 'DELETED'")
        append(" AND version = :version")
    }

    companion object {
        const val TABLE_NAME = "t_workspaces"

        const val ALL_FIELDS =
            "id, name, status, owner_id, default_currency, created_at, updated_at, import_started_at, deleted_at, version, touched_at"
        const val INSERTABLE_COLUMNS =
            "id, name, status, owner_id, default_currency, created_at, updated_at, touched_at, version"

        const val CREATE_WORKSPACE = """
            INSERT INTO $TABLE_NAME ($INSERTABLE_COLUMNS)
            VALUES (:id, :name, :status, :ownerId, :defaultCurrency, :createdAt, :createdAt, :createdAt, 0)
            RETURNING id       
        """

        const val GET_BY_ID_AND_OWNER_ID = """
            SELECT $ALL_FIELDS
            FROM $TABLE_NAME
            WHERE id = :id
            AND owner_id = :ownerId
            AND status <> 'DELETED'
        """

        const val SELECT_ALL_PER_OWNER = """
            SELECT $ALL_FIELDS
            FROM $TABLE_NAME
            WHERE owner_id = :ownerId 
                AND status not in (:excludedStatuses)
            ORDER BY 
                CASE
                    WHEN status = 'ARCHIVED' THEN 0
                    ELSE 1
                END DESC,
                created_at DESC,
                id DESC
        """

        const val CHANGE_STATUS = """
            UPDATE $TABLE_NAME
            SET status = :newStatus,
                updated_at = :updatedAt,
                deleted_at = CASE WHEN :newStatus = 'DELETED' THEN :updatedAt END,
                import_started_at = CASE
                    WHEN :newStatus = 'IMPORTING' THEN :updatedAt
                    WHEN :newStatus = 'NEW'       THEN NULL
                    ELSE import_started_at
                END,
                import_job_id = NULL,
                version = version + 1
            WHERE id = :id
                AND owner_id = :ownerId
                AND status <> 'DELETED'
                AND status in (:sourceStatuses)
        """

        const val START_IMPORT = """
            UPDATE $TABLE_NAME
            SET status = 'IMPORTING',
                import_started_at = :updatedAt,
                import_job_id = :jobId,
                updated_at = :updatedAt,
                version = version + 1
            WHERE id = :id
                AND owner_id = :ownerId
                AND status = 'NEW'
                AND version = :version
        """

        const val FINISH_IMPORT = """
            UPDATE $TABLE_NAME
            SET status = :newStatus,
                import_started_at = NULL,
                import_job_id = NULL,
                updated_at = :updatedAt,
                version = version + 1
            WHERE id = :id
                AND owner_id = :ownerId
                AND status = 'IMPORTING'
                AND import_job_id = :jobId
        """

        const val FIND_CANDIDATES_FOR_PURGE = """
            SELECT
                w.id, w.version, w.deleted_at, 
                (SELECT count(t_events.id) FROM t_events WHERE workspace_id = w.id) AS num_of_events,
                (SELECT count(t_operations.id) FROM t_operations WHERE workspace_id = w.id) AS num_of_operations,
                (SELECT count(t_accounts.id) FROM t_accounts WHERE workspace_id = w.id) AS num_of_accounts,
                (SELECT count(t_categories.id) FROM t_categories WHERE workspace_id = w.id) AS num_of_categories,
                (SELECT count(t_balance_anchors.id) FROM t_balance_anchors WHERE workspace_id = w.id) AS num_of_balance_anchors
            FROM $TABLE_NAME w
            WHERE status = 'DELETED'
                AND deleted_at < :cutoffDateTime
            ORDER BY w.id
            LIMIT :limit
        """

        const val PURGE_WORKSPACE = """
            DELETE FROM $TABLE_NAME
            WHERE id = :workspaceId
                AND version = :version
                AND status = 'DELETED'
        """

        const val ABANDONED_IMPORT = "status = 'IMPORTING' AND import_started_at < :staleBefore"

        const val RESET_STATUS_IF_ABANDONED_IMPORT = """
            UPDATE $TABLE_NAME
            SET
                status = 'NEW',
                import_started_at = NULL,
                import_job_id = NULL,
                updated_at = :updatedAt,
                version = version + 1
            WHERE id = :workspaceId AND $ABANDONED_IMPORT
            RETURNING $ALL_FIELDS
        """

        const val RESET_MULTIPLE_WORKSPACES_WITH_ABANDONED_IMPORT = """
            UPDATE $TABLE_NAME
            SET
                status = 'NEW',
                import_started_at = NULL,
                import_job_id = NULL,
                updated_at = :updatedAt,
                version = version + 1
            WHERE id IN (
                SELECT id FROM $TABLE_NAME
                WHERE $ABANDONED_IMPORT
                ORDER BY import_started_at
                LIMIT :chunkSize
            )
            RETURNING id
        """

        const val TOUCH = """
            UPDATE $TABLE_NAME
            SET touched_at = :touchedAt
            WHERE id = :workspaceId
                AND owner_id = :ownerId
                AND (touched_at IS NULL OR touched_at < :touchedAt)
        """
    }
}
