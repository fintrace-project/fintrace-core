package com.github.melancholic.fintrace.core.dao.projection

import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.CategorySystemCode
import com.github.melancholic.fintrace.core.domain.projection.CategoryProjection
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

interface CategoryProjectionDAO : TouchableProjectionDAO<CategoryProjection> {
    override fun projectionTarget() = ProjectionTarget.CATEGORY
    override fun supportedClass() = CategoryProjection::class.java

    override fun create(projection: CategoryProjection): UUID
    override fun update(projection: CategoryProjection): CategoryProjection
    override fun getById(workspaceId: UUID, id: UUID): CategoryProjection
    override fun touch(
        workspaceId: UUID,
        ids: Set<UUID>,
        touchedAt: Instant,
    )

    fun getByIdAsOptional(workspaceId: UUID, categoryId: UUID): Optional<CategoryProjection>
    fun remove(workspaceId: UUID, categoryId: UUID)
    fun getAllCategories(workspaceId: UUID, includeArchived: Boolean): List<CategoryProjection>
    fun findSubtreeIds(workspaceId: UUID, categoryId: UUID): List<UUID>
    fun getFallbackCategory(workspaceId: UUID, categoryKind: CategoryKind): CategoryProjection
    fun getBySystemCode(workspaceId: UUID, systemCode: CategorySystemCode): CategoryProjection
    fun getSystemCategories(workspaceId: UUID): Map<CategorySystemCode, CategoryProjection>
}

@Repository
class CategoryProjectionDAOImpl(
    private val jdbc: JdbcClient,
) : CategoryProjectionDAO {
    override fun create(projection: CategoryProjection): UUID = try {
        jdbc.sql(INSERT)
            .param("id", projection.id)
            .param("workspaceId", projection.workspaceId)
            .param("parentId", projection.parentId)
            .param("name", projection.name)
            .param("kind", projection.kind.name)
            .param("icon", projection.icon)
            .param("archived", projection.archived)
            .param("systemCode", projection.systemCode?.name)
            .param("externalRef", projection.externalRef)
            .param("recordedAt", projection.recordedAt.toSqlParam())
            .query(UUID::class.java)
            .single()
    } catch (_: DuplicateKeyException) {
        throw ActionConflictException(
            CoreErrorCode.ID_TAKEN,
            "Couldn't create category '${projection.id}': that id is already taken",
        )
    }

    override fun update(projection: CategoryProjection): CategoryProjection = jdbc.sql(UPDATE)
        .param("id", projection.id)
        .param("workspaceId", projection.workspaceId)
        .param("parentId", projection.parentId)
        .param("name", projection.name)
        .param("kind", projection.kind.name)
        .param("icon", projection.icon)
        .param("archived", projection.archived)
        .param("systemCode", projection.systemCode?.name)
        .param("externalRef", projection.externalRef)
        .param("recordedAt", projection.recordedAt.toSqlParam())
        .query(CategoryProjection::class.java)
        .optional()
        .orElseThrow {
            ApplicationException("Couldn't update category '${projection.id}': no such row in workspace '${projection.workspaceId}'")
        }

    override fun getById(workspaceId: UUID, id: UUID): CategoryProjection = getByIdAsOptional(workspaceId, id)
        .orElseThrow { NotFoundEntityException("Category not found into workspace (workspaceId='$workspaceId', categoryId='$id')") }

    override fun touch(
        workspaceId: UUID,
        ids: Set<UUID>,
        touchedAt: Instant,
    ) {
        jdbc.sql(TOUCH)
            .param("workspaceId", workspaceId)
            .param("ids", ids)
            .param("touchedAt", touchedAt.toSqlParam())
            .update()
    }

    override fun getByIdAsOptional(workspaceId: UUID, categoryId: UUID): Optional<CategoryProjection> =
        jdbc.sql(SELECT_BY_ID).param("id", categoryId).param("workspaceId", workspaceId)
            .query(CategoryProjection::class.java).optional()

    override fun remove(workspaceId: UUID, categoryId: UUID) {
        remove(workspaceId, setOf(categoryId))
    }

    override fun getAllCategories(workspaceId: UUID, includeArchived: Boolean): List<CategoryProjection> {
        var sql = SELECT_ALL
        if (!includeArchived) {
            sql += " AND not archived"
        }

        return jdbc.sql(sql)
            .param("workspaceId", workspaceId)
            .query(CategoryProjection::class.java)
            .list()
            .filterNotNull()
    }

    @Suppress("UNCHECKED_CAST")
    override fun findSubtreeIds(workspaceId: UUID, categoryId: UUID): List<UUID> = jdbc.sql(FIND_SUBTREES_IDS)
        .param("workspaceId", workspaceId)
        .param("categoryId", categoryId)
        .query(UUID::class.java)
        .list() as List<UUID>

    override fun getFallbackCategory(workspaceId: UUID, categoryKind: CategoryKind): CategoryProjection = when (categoryKind) {
        CategoryKind.INCOME -> getBySystemCode(workspaceId, CategorySystemCode.INCOME_OTHERS)
        CategoryKind.EXPENSE -> getBySystemCode(workspaceId, CategorySystemCode.EXPENSE_OTHERS)
    }

    override fun getBySystemCode(workspaceId: UUID, systemCode: CategorySystemCode): CategoryProjection = jdbc.sql(SELECT_BY_SYS_CODE)
        .param("workspaceId", workspaceId)
        .param("systemCode", systemCode.name)
        .query(CategoryProjection::class.java)
        .single()

    override fun getSystemCategories(workspaceId: UUID): Map<CategorySystemCode, CategoryProjection> = jdbc.sql(SELECT_ALL_SYS)
        .param("workspaceId", workspaceId)
        .query(CategoryProjection::class.java)
        .list()
        .filterNotNull()
        .associateBy { it.systemCode!! }

    override fun removeAll(workspaceId: UUID) {
        jdbc.sql(DELETE_BY_WORKSPACE).param("workspaceId", workspaceId).update()
    }

    override fun remove(workspaceId: UUID, ids: Set<UUID>) {
        jdbc.sql(DELETE_BY_IDS_AND_WORKSPACE).param("workspaceId", workspaceId).param("ids", ids).update()
    }

    companion object {
        const val TABLE_NAME = "t_categories"
        const val ALL_COLUMNS =
            "id, workspace_id, parent_id, name, kind, icon, archived, system_code, external_ref, recorded_at, touched_at"
        const val INSERTABLE_COLUMNS =
            "id, workspace_id, parent_id, name, kind, icon, archived, system_code, external_ref, recorded_at"

        const val INSERT = """
            INSERT INTO $TABLE_NAME ($INSERTABLE_COLUMNS)
            VALUES (:id, :workspaceId, :parentId, :name, :kind, :icon, :archived, :systemCode, :externalRef, :recordedAt) 
            RETURNING id
        """

        const val UPDATE = """
            UPDATE $TABLE_NAME
            SET
                parent_id = :parentId,
                name = :name,
                kind = :kind,
                icon = :icon,
                archived = :archived,
                system_code = :systemCode,
                external_ref = :externalRef,
                recorded_at = :recordedAt
            WHERE id = :id AND workspace_id = :workspaceId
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

        const val SELECT_BY_SYS_CODE = SELECT_ALL + """
            AND system_code = :systemCode
        """

        const val SELECT_ALL_SYS = SELECT_ALL + """
            AND system_code IS NOT NULL
        """

        const val DELETE_BY_WORKSPACE = """
            DELETE from $TABLE_NAME WHERE workspace_id = :workspaceId
        """

        const val DELETE_BY_IDS_AND_WORKSPACE = """
            DELETE from $TABLE_NAME WHERE workspace_id = :workspaceId AND id IN (:ids)
        """

        const val FIND_SUBTREES_IDS = """
            WITH RECURSIVE subtree AS (
                SELECT id FROM $TABLE_NAME 
                WHERE workspace_id = :workspaceId AND id = :categoryId 
                    
                UNION
                
                SELECT c.id FROM $TABLE_NAME c
                INNER JOIN subtree s ON s.id = c.parent_id
                WHERE workspace_id = :workspaceId
            )
            SELECT id FROM subtree
        """
    }
}
