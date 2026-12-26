package com.github.melancholic.fintrace.core.validation

import com.github.melancholic.fintrace.core.config.ROOT_OTHERS_CAT_NAME
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.domain.command.CreateCategoryCommand
import com.github.melancholic.fintrace.core.domain.command.ReviseCategoryCommand
import com.github.melancholic.fintrace.core.domain.command.SetCategoryArchivedCommand
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.projection.CategoryProjection
import com.github.melancholic.fintrace.core.exception.ActionConflictException
import com.github.melancholic.fintrace.core.exception.CoreErrorCode
import com.github.melancholic.fintrace.core.exception.NotFoundEntityException
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.service.IconRegistry
import com.github.melancholic.fintrace.core.validation.ValidationConstants.CATEGORY_NAME_PATTERN
import com.github.melancholic.fintrace.core.validation.ValidationConstants.MAX_NAME_LENGTH
import org.springframework.stereotype.Service
import java.util.*

interface CategoryValidationService {
    fun validate(createCommand: CreateCategoryCommand)
    fun validate(reviseCommand: ReviseCategoryCommand)
    fun validate(setArchivedCommand: SetCategoryArchivedCommand)
    fun checkExists(
        workspaceId: UUID,
        categoryIds: Set<UUID>,
        fieldName: String,
    )
}

@Service
class CategoryValidationServiceImpl(
    private val categoryDAO: CategoryProjectionDAO,
    private val iconRegistry: IconRegistry,
) : CategoryValidationService {

    override fun validate(createCommand: CreateCategoryCommand) {
        checkIdIsFree(createCommand)
        checkName(createCommand.name)
        checkIcon(createCommand.icon)

        if (createCommand.systemCode == null) {
            checkParentForCreation(createCommand.workspaceId, createCommand.parentId, createCommand.kind)
        }
    }

    override fun validate(reviseCommand: ReviseCategoryCommand) {
        checkName(reviseCommand.name)
        checkIcon(reviseCommand.icon)
        val category = requireExists(reviseCommand.workspaceId, reviseCommand.categoryId)
        checkSystem(category)
        checkArchived(category)
        checkParent(category.workspaceId, category, reviseCommand.parentId)
    }

    private fun checkArchived(category: CategoryProjection) {
        if (category.archived) {
            throw ActionConflictException(CoreErrorCode.CATEGORY_ARCHIVED, "Can't modify archived category")
        }
    }

    override fun validate(setArchivedCommand: SetCategoryArchivedCommand) {
        val category = requireExists(setArchivedCommand.workspaceId, setArchivedCommand.categoryId)
        checkSystem(category)
        if (!setArchivedCommand.archived && category.archived && category.parentId != null) {
            val parent = requireExists(setArchivedCommand.workspaceId, category.parentId)
            if (parent.archived) {
                throw ActionConflictException(
                    CoreErrorCode.CATEGORY_ARCHIVED,
                    "Couldn't restore category '${category.id}': its parent '${category.parentId}' is archived; restore the parent first",
                )
            }
        }
    }

    override fun checkExists(
        workspaceId: UUID,
        categoryIds: Set<UUID>,
        fieldName: String,
    ) {
        val known = categoryDAO.getAllCategories(workspaceId, includeArchived = true).map { it.id }.toSet()
        val unknown = categoryIds - known
        if (unknown.isNotEmpty()) {
            throw ValidationError("Categories not found (workspaceId='$workspaceId', categoryIds=$unknown)", fieldName)
        }
    }

    private fun checkSystem(category: CategoryProjection) {
        if (category.systemCode != null) {
            throw ActionConflictException(
                CoreErrorCode.SYSTEM_CATEGORY,
                "Can't modify system category",
            )
        }
    }

    private fun requireExists(workspaceId: UUID, categoryId: UUID): CategoryProjection =
        categoryDAO.getByIdAsOptional(workspaceId, categoryId)
            .orElseThrow { NotFoundCategoryException(workspaceId, categoryId) }

    private fun checkName(name: String) {
        if (name.isBlank()) {
            throw ValidationError("Category name must not be blank", "name")
        }
        val length = name.codePointCount(0, name.length)
        if (length > MAX_NAME_LENGTH) {
            throw ValidationError(
                "Category name must be at most $MAX_NAME_LENGTH characters, was $length",
                "name",
            )
        }
        if (!NAME_REGEX.matches(name)) {
            throw ValidationError("Category name '$name' contains characters that are not permitted", "name")
        }
    }

    private fun checkIcon(icon: String?) {
        if (icon != null && !iconRegistry.contains(icon)) {
            throw ValidationError("Category icon `$icon` is unknown", "icon")
        }
    }

    private fun checkParent(
        workspaceId: UUID,
        category: CategoryProjection,
        newParentId: UUID?,
    ) {
        newParentId ?: throw ValidationError("Category parent must not be null", "parentId")

        if (category.id == newParentId) {
            throw ValidationError("Category id cannot be the same as the parent id", "parentId")
        }
        val parent = categoryDAO.getByIdAsOptional(workspaceId, newParentId)
            .orElseThrow { NotFoundCategoryException(workspaceId, newParentId) }

        if (parent.archived) {
            throw ActionConflictException(CoreErrorCode.CATEGORY_ARCHIVED, "Can't move under archived category")
        }

        if (newParentId in categoryDAO.findSubtreeIds(workspaceId, category.id)) {
            throw ActionConflictException(CoreErrorCode.CATEGORY_PARENT_REFUSED, "Can't move under current category")
        }

        if (category.kind != parent.kind) {
            throw CategoryKindConflictException()
        }

        if (parent.isOthersCategory()) {
            throw CantNestCategoryUnderOthersException()
        }
    }

    private fun checkParentForCreation(
        workspaceId: UUID,
        parentId: UUID?,
        kind: CategoryKind,
    ) {
        parentId ?: throw ValidationError("Category parent must not be null", "parentId")

        val parent = categoryDAO.getByIdAsOptional(workspaceId, parentId)
            .orElseThrow { NotFoundCategoryException(workspaceId, parentId) }

        if (parent.archived) {
            throw ActionConflictException(
                CoreErrorCode.CATEGORY_ARCHIVED,
                "Can't create category under archived category",
            )
        }

        if (kind != parent.kind) {
            throw CategoryKindConflictException()
        }

        if (parent.isOthersCategory()) {
            throw CantNestCategoryUnderOthersException()
        }
    }

    private class NotFoundCategoryException(
        workspaceId: UUID,
        categoryId: UUID,
    ) : NotFoundEntityException("Category not found (workspaceId='$workspaceId', categoryId='$categoryId')")

    private class CategoryKindConflictException :
        ActionConflictException(
            CoreErrorCode.CATEGORY_KIND_MISMATCH,
            "Category kind should be the same as the parent id",
        )

    private class CantNestCategoryUnderOthersException :
        ActionConflictException(
            CoreErrorCode.CATEGORY_PARENT_REFUSED,
            "Can't nest a category under an $ROOT_OTHERS_CAT_NAME category",
        )

    private fun checkIdIsFree(command: CreateCategoryCommand) {
        val id = command.id ?: return
        if (categoryDAO.getByIdAsOptional(command.workspaceId, id).isPresent) {
            throw ActionConflictException(CoreErrorCode.ID_TAKEN, "Couldn't create category '$id': that id is already taken")
        }
    }

    private companion object {
        val NAME_REGEX = Regex(CATEGORY_NAME_PATTERN)
    }
}
