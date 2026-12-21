package com.github.melancholic.fintrace.core.service.transfer

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.dao.WorkspaceDAO
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.OperationProjectionDAO
import com.github.melancholic.fintrace.core.exception.BrokenTransferException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.*
import kotlin.test.assertEquals

@Import(TestcontainersConfiguration::class)
@SpringBootTest
class TransferLoaderTest(
    @Autowired private val transferLoader: TransferLoader,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val accountDAO: AccountProjectionDAO,
    @Autowired private val operationDAO: OperationProjectionDAO,
) {
    private lateinit var workspaceId: UUID
    private val transferId = UUID.randomUUID()
    private lateinit var legs: Pair<UUID, UUID>

    @BeforeEach
    fun seed() {
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
        legs = TestWorkspaces.seedTransferPair(
            operationDAO,
            workspaceId,
            sourceAccountId = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "source"),
            targetAccountId = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "target"),
            transferId = transferId,
        )
    }

    @Test
    fun `loads a transfer whose legs point at each other`() {
        val transfer = transferLoader.loadTransfer(workspaceId, transferId)

        assertEquals(legs, transfer.source.operationId to transfer.target.operationId)
    }

    @Test
    fun `refuses a transfer whose leg points elsewhere`() {
        jdbc.sql("UPDATE t_operations SET counterpart_id = id WHERE transfer_id = :transferId AND amount > 0")
            .param("transferId", transferId)
            .update()

        val error = assertThrows<BrokenTransferException> { transferLoader.loadTransfer(workspaceId, transferId) }
        assertEquals(true, error.message?.contains("do not point at each other"), error.message)
    }
}
