package com.github.melancholic.fintrace.core.facade

import com.github.melancholic.fintrace.core.api.v1.dto.CategoryTreeNodeRequest
import com.github.melancholic.fintrace.core.api.v1.dto.CreateCategoryRequest
import com.github.melancholic.fintrace.core.api.v1.dto.CreateCategoryTreeRequest
import com.github.melancholic.fintrace.core.api.v1.dto.UpdateCategoryRequest
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.domain.command.CategoryTreeNode
import com.github.melancholic.fintrace.core.domain.command.CategoryTreeResult
import com.github.melancholic.fintrace.core.domain.command.CreateCategoryCommand
import com.github.melancholic.fintrace.core.domain.command.CreateCategoryTreeCommand
import com.github.melancholic.fintrace.core.domain.command.ReviseCategoryCommand
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.projection.CategoryProjection
import com.github.melancholic.fintrace.core.exception.NotFoundEntityException
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.security.IdentityProvider
import com.github.melancholic.fintrace.core.service.WorkspaceService
import com.github.melancholic.fintrace.core.validation.ValidationConstants.MAX_CATEGORY_TREE_NODES
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.*

sealed interface CategoryFacade : RestFacade {
    fun create(workspaceId: UUID, request: CreateCategoryRequest): CategoryProjection
    fun createTree(workspaceId: UUID, request: CreateCategoryTreeRequest): List<CategoryTreeResult>
    fun reviseCategory(
        workspaceId: UUID,
        categoryId: UUID,
        request: UpdateCategoryRequest
    ): CategoryProjection
}

@Service
@Transactional
class CategoryFacadeImpl(
    private val commandFacade: CommandFacade,
    private val workspaceService: WorkspaceService,
    private val identityProvider: IdentityProvider,
    private val categoryDao: CategoryProjectionDAO,
) : CategoryFacade {

    override fun create(workspaceId: UUID, request: CreateCategoryRequest): CategoryProjection {
        // Checked here as well as in processCommand, so the parent lookup never runs on someone else's workspace
        val userId = identityProvider.currentUserId()
        val workspace = workspaceService.requireWritable(userId, workspaceId)
        val parent = categoryDao.getByIdAsOptional(workspaceId, request.parentId)
            .orElseThrow { NotFoundEntityException("Couldn't resolve parent category: there is no category with id=${request.parentId}") }

        return commandFacade.processCommand(
            CreateCategoryCommand.custom(
                workspaceId = workspace.id,
                id = request.id,
                parentId = parent.id,
                kind = parent.kind,
                name = request.name,
                icon = request.icon
            )
        )
    }

    override fun createTree(workspaceId: UUID, request: CreateCategoryTreeRequest): List<CategoryTreeResult> {
        val userId = identityProvider.currentUserId()
        val workspace = workspaceService.requireWritable(userId, workspaceId)
        val count = request.nodes.sumOf { 1 + countOf(it.children) }
        if (count > MAX_CATEGORY_TREE_NODES) {
            throw ValidationError("A tree holds at most $MAX_CATEGORY_TREE_NODES categories, not $count", "nodes")
        }

        val nodes = request.nodes.mapIndexed { i, node ->
            val parent = categoryDao.getByIdAsOptional(workspaceId, node.parentId)
                .orElseThrow { ValidationError("There is no category with id=${node.parentId}", "nodes[$i].parentId") }
            CategoryTreeNode(
                parentId = parent.id,
                kind = parent.kind,
                name = node.name,
                icon = node.icon,
                children = node.children.map { it.toNode(parent.kind) }
            )
        }
        return commandFacade.processCommand(CreateCategoryTreeCommand(workspace.id, nodes))
    }

    override fun reviseCategory(
        workspaceId: UUID,
        categoryId: UUID,
        request: UpdateCategoryRequest
    ): CategoryProjection = commandFacade.processCommand(
        ReviseCategoryCommand(
            workspaceId = workspaceId,
            categoryId = categoryId,
            name = request.name,
            parentId = request.parentId,
            icon = request.icon
        )
    )

    private fun countOf(nodes: List<CategoryTreeNodeRequest>): Int = nodes.sumOf { 1 + countOf(it.children) }

    private fun CategoryTreeNodeRequest.toNode(kind: CategoryKind): CategoryTreeNode = CategoryTreeNode(
        parentId = null,
        kind = kind,
        name = name,
        icon = icon,
        children = children.map { it.toNode(kind) }
    )
}
