package com.github.melancholic.fintrace.core.service

import com.github.melancholic.fintrace.core.api.v1.dto.ImportCategoryRequest
import com.github.melancholic.fintrace.core.api.v1.dto.ImportEnvelopRequest
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.domain.command.*
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.CategorySystemCode
import com.github.melancholic.fintrace.core.domain.entity.ImportJobInfo
import com.github.melancholic.fintrace.core.domain.entity.ImportJobStatistics
import com.github.melancholic.fintrace.core.domain.event.EntityType
import com.github.melancholic.fintrace.core.exception.ApplicationException
import com.github.melancholic.fintrace.core.exception.ImportCommandFailedException
import com.github.melancholic.fintrace.core.service.command.CommandDispatcher
import com.github.melancholic.fintrace.core.util.CategoriesTreeTraverser
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.*

interface ImportExecutionService {
    fun importWorkspaceData(
        workspaceId: UUID,
        userId: UUID,
        importJob: ImportJobInfo,
        request: ImportEnvelopRequest
    ): ImportJobStatistics
}

@Service
@Transactional(propagation = Propagation.MANDATORY)
class ImportExecutionServiceImpl(
    private val commandDispatcher: CommandDispatcher,
    private val categoryProjectionDAO: CategoryProjectionDAO
) : ImportExecutionService {

    override fun importWorkspaceData(
        workspaceId: UUID,
        userId: UUID,
        importJob: ImportJobInfo,
        request: ImportEnvelopRequest
    ): ImportJobStatistics {
        val context = CommandContext(
            initiator = userId,
            recordedAt = importJob.startedAt,
            importer = request.importer(),
            importJobId = importJob.id
        )

        val statistics = ImportJobStatistics(
            accounts = importAccounts(context, workspaceId, request),
            categories = importCategories(context, workspaceId, request),
            operations = importOperations(context, workspaceId, request),
            transfers = importTransfers(context, workspaceId, request),
            anchors = importAnchors(context, workspaceId, request),
        )
        archiveAccounts(context, workspaceId, request)
        return statistics
    }

    private fun importAccounts(
        context: CommandContext,
        workspaceId: UUID,
        request: ImportEnvelopRequest
    ): Int {
        val imported = request.payload.accounts.asSequence()
            .map {
                CreateAccountCommand(
                    id = it.id,
                    externalRef = it.externalRef,
                    workspaceId = workspaceId,
                    name = it.name,
                    currency = it.currency,
                    icon = it.icon,
                    initialBalance = it.initialBalance,
                    initialBalanceAt = it.initialBalanceAt,
                )
            }
            .map { dispatch(it, EntityType.ACCOUNT, it.id, context) }
            .count()
        logger.info { "[importId=${context.importJobId}] Imported $imported accounts into workspace" }
        return imported
    }

    private fun importCategories(
        context: CommandContext,
        workspaceId: UUID,
        request: ImportEnvelopRequest
    ): Int {
        val roots = mapOf(
            CategoryKind.INCOME to categoryProjectionDAO.getBySystemCode(
                workspaceId,
                CategorySystemCode.INCOME_ROOT
            ).id,
            CategoryKind.EXPENSE to categoryProjectionDAO.getBySystemCode(
                workspaceId,
                CategorySystemCode.EXPENSE_ROOT
            ).id
        )

        val imported = CategoriesTreeTraverser.parentsFirstOrdering(
            request.payload.categories,
            ImportCategoryRequest::id,
            ImportCategoryRequest::parentId
        ).asSequence()
            .map {
                CreateCategoryCommand.custom(
                    id = it.id,
                    externalRef = it.externalRef,
                    workspaceId = workspaceId,
                    parentId = it.parentId ?: roots[it.kind]
                        ?: throw ApplicationException("Couldn't perform category import: parent category couldn't be resolved"),
                    name = it.name,
                    kind = it.kind,
                    icon = it.icon
                )
            }
            .map { dispatch(it, EntityType.CATEGORY, it.id, context) }
            .count()

        logger.info { "[importId=${context.importJobId}] Imported $imported categories into workspace" }
        return imported
    }

    private fun importOperations(
        context: CommandContext,
        workspaceId: UUID,
        request: ImportEnvelopRequest
    ): Int {
        val imported = request.payload.operations.asSequence()
            .map {
                CreateOperationCommand(
                    id = it.id,
                    externalRef = it.externalRef,
                    workspaceId = workspaceId,
                    occurredAt = it.occurredAt,
                    amount = it.amount,
                    accountId = it.accountId,
                    kind = it.kind,
                    categoryId = it.categoryId,
                    comment = it.comment
                )
            }
            .map { dispatch(it, EntityType.OPERATION, it.id, context) }
            .count()
        logger.info { "[importId=${context.importJobId}] Imported $imported operations into workspace" }
        return imported
    }

    private fun importTransfers(
        context: CommandContext,
        workspaceId: UUID,
        request: ImportEnvelopRequest
    ): Int {
        val imported = request.payload.transfers.asSequence()
            .map {
                CreateTransferCommand(
                    id = it.id,
                    externalRef = it.externalRef,
                    workspaceId = workspaceId,
                    occurredAt = it.occurredAt,
                    sourceAccountId = it.source.accountId,
                    sourceAmount = it.source.amount,
                    targetAccountId = it.target.accountId,
                    targetAmount = it.target.amount,
                    comment = it.comment,
                )
            }
            .map { dispatch(it, EntityType.TRANSFER, it.id, context) }
            .count()
        logger.info { "[importId=${context.importJobId}] Imported $imported transfers into workspace" }
        return imported
    }

    private fun importAnchors(
        context: CommandContext,
        workspaceId: UUID,
        request: ImportEnvelopRequest
    ): Int {
        val imported = request.payload.balanceAnchors.asSequence()
            .map {
                CreateBalanceAnchorCommand(
                    id = it.id,
                    externalRef = it.externalRef,
                    workspaceId = workspaceId,
                    accountId = it.accountId,
                    value = it.value,
                    occurredAt = it.occurredAt
                )
            }
            .map { dispatch(it, EntityType.BALANCE_ANCHOR, it.id, context) }
            .count()
        logger.info { "[importId=${context.importJobId}] Imported $imported balance anchors into workspace" }
        return imported
    }

    private fun archiveAccounts(
        context: CommandContext,
        workspaceId: UUID,
        request: ImportEnvelopRequest
    ) {
        val archived = request.payload.accounts.asSequence()
            .filter { it.archived }
            .map {
                SetAccountArchivedCommand(
                    workspaceId = workspaceId,
                    accountId = it.id,
                    archived = true,
                )
            }
            .map { dispatch(it, EntityType.ACCOUNT, it.accountId, context) }
            .count()
        logger.info { "[importId=${context.importJobId}] Archived $archived accounts" }
    }

    private fun <R> dispatch(
        command: Command<R>,
        entityType: EntityType,
        entityId: UUID?,
        context: CommandContext
    ): R = try {
        commandDispatcher.dispatch(command, context)
    } catch (e: Exception) {
        throw ImportCommandFailedException(entityType, entityId, e)
    }

    companion object {
        private val logger = KotlinLogging.logger {}
    }
}
