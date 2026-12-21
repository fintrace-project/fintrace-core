package com.github.melancholic.fintrace.core.service.command.handler.category

import com.github.melancholic.fintrace.core.domain.command.CategoryTreeNode
import com.github.melancholic.fintrace.core.domain.command.CategoryTreeResult
import com.github.melancholic.fintrace.core.domain.command.CommandContext
import com.github.melancholic.fintrace.core.domain.command.CreateCategoryCommand
import com.github.melancholic.fintrace.core.domain.command.CreateCategoryTreeCommand
import com.github.melancholic.fintrace.core.exception.ActionConflictException
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.service.command.CommandDispatcher
import com.github.melancholic.fintrace.core.service.command.handler.CommandHandler
import org.springframework.stereotype.Component
import java.util.*
import kotlin.reflect.KClass

@Component
class CreateCategoryTreeCommandHandler(
    private val commandDispatcher: CommandDispatcher,
) : CommandHandler<CreateCategoryTreeCommand, List<CategoryTreeResult>, Nothing> {
    override val commandType: KClass<out CreateCategoryTreeCommand> = CreateCategoryTreeCommand::class

    override fun handle(command: CreateCategoryTreeCommand, context: CommandContext): List<CategoryTreeResult> =
        command.nodes.mapIndexed { i, node ->
            create(command.workspaceId, node, node.parentId!!, "nodes[$i]", context)
        }

    private fun create(
        workspaceId: UUID,
        node: CategoryTreeNode,
        parentId: UUID,
        path: String,
        context: CommandContext,
    ): CategoryTreeResult {
        val category = try {
            commandDispatcher.dispatch(
                CreateCategoryCommand.custom(
                    workspaceId = workspaceId,
                    kind = node.kind,
                    name = node.name,
                    parentId = parentId,
                    icon = node.icon,
                ),
                context,
            )
        } catch (e: ValidationError) {
            throw ValidationError(e.message ?: "Invalid category", e.field?.let { "$path.$it" } ?: path)
        } catch (e: ActionConflictException) {
            throw ActionConflictException(e.code, "$path: ${e.message}")
        }
        val children = node.children.mapIndexed { index, child ->
            create(workspaceId, child, category.id, "$path.children[$index]", context)
        }
        return CategoryTreeResult(category, children)
    }
}
