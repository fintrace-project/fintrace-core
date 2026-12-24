package com.github.melancholic.fintrace.core.validation

import com.github.melancholic.fintrace.core.config.IconsProperties
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.domain.command.CreateCategoryCommand
import com.github.melancholic.fintrace.core.domain.command.ReviseCategoryCommand
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.CategorySystemCode
import com.github.melancholic.fintrace.core.domain.projection.CategoryProjection
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.service.DefaultIconRegistry
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.*
import kotlin.test.assertFailsWith

/** The name rule on categories (§4.13.2): no Spring, no HTTP, no database. */
class CategoryValidationServiceTest {

    private class FakeCategoryDAO : CategoryProjectionDAO {
        private val categories = listOf(
            category(ROOT, parentId = null, systemCode = CategorySystemCode.EXPENSE_ROOT),
            category(CATEGORY, parentId = ROOT, systemCode = null),
        ).associateBy { it.id }

        override fun getByIdAsOptional(workspaceId: UUID, categoryId: UUID): Optional<CategoryProjection> =
            Optional.ofNullable(categories[categoryId])

        override fun findSubtreeIds(workspaceId: UUID, categoryId: UUID): List<UUID> = listOf(categoryId)

        override fun getById(workspaceId: UUID, id: UUID): CategoryProjection = unsupported()
        override fun create(projection: CategoryProjection): UUID = unsupported()
        override fun update(projection: CategoryProjection): CategoryProjection = unsupported()
        override fun getAllCategories(workspaceId: UUID, includeArchived: Boolean): List<CategoryProjection> = unsupported()
        override fun getFallbackCategory(workspaceId: UUID, categoryKind: CategoryKind): CategoryProjection = unsupported()
        override fun getBySystemCode(workspaceId: UUID, systemCode: CategorySystemCode): CategoryProjection = unsupported()
        override fun getSystemCategories(workspaceId: UUID): Map<CategorySystemCode, CategoryProjection> = unsupported()
        override fun remove(workspaceId: UUID, categoryId: UUID): Unit = unsupported()
        override fun remove(workspaceId: UUID, ids: Set<UUID>): Unit = unsupported()
        override fun removeAll(workspaceId: UUID): Unit = unsupported()
        override fun touch(
            workspaceId: UUID,
            ids: Set<UUID>,
            touchedAt: Instant
        ): Unit = unsupported()

        private fun category(
            id: UUID,
            parentId: UUID?,
            systemCode: CategorySystemCode?
        ) = CategoryProjection(
            id = id,
            workspaceId = WORKSPACE,
            parentId = parentId,
            name = "category",
            kind = CategoryKind.EXPENSE,
            archived = false,
            systemCode = systemCode,
            icon = null,
            externalRef = null,
            recordedAt = Instant.EPOCH,
        )

        private fun unsupported(): Nothing = throw UnsupportedOperationException("validation reads by id and subtree only")
    }

    private val validation = CategoryValidationServiceImpl(FakeCategoryDAO(), DefaultIconRegistry(IconsProperties(emptyList())))

    private fun create(name: String) = CreateCategoryCommand(
        workspaceId = WORKSPACE,
        parentId = ROOT,
        name = name,
        kind = CategoryKind.EXPENSE,
        systemCode = null,
        icon = null,
    )

    private fun revise(name: String) = ReviseCategoryCommand(WORKSPACE, CATEGORY, ROOT, name, icon = null)

    @Test
    fun `accepts any visible text on create and revise`() {
        (NameExamples.ACCEPTED + NameExamples.LONGEST).forEach {
            validation.validate(create(it))
            validation.validate(revise(it))
        }
    }

    @Test
    fun `rejects a blank, refused or too long name on create and revise`() {
        (NameExamples.REFUSED + NameExamples.TOO_LONG + "   ").forEach {
            assertFailsWith<ValidationError>("expected '$it' to be rejected on create") { validation.validate(create(it)) }
            assertFailsWith<ValidationError>("expected '$it' to be rejected on revise") { validation.validate(revise(it)) }
        }
    }

    private companion object {
        val WORKSPACE: UUID = UUID.fromString("0199a1c2-3d4e-7f80-8123-000000000001")
        val ROOT: UUID = UUID.fromString("0199a1c2-3d4e-7f80-8123-000000000002")
        val CATEGORY: UUID = UUID.fromString("0199a1c2-3d4e-7f80-8123-000000000003")
    }
}
