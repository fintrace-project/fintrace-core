package com.github.melancholic.fintrace.core.validation

import com.github.melancholic.fintrace.core.config.IconsProperties
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.domain.command.CreateAccountCommand
import com.github.melancholic.fintrace.core.domain.command.ReviseAccountCommand
import com.github.melancholic.fintrace.core.domain.command.SetAccountArchivedCommand
import com.github.melancholic.fintrace.core.domain.projection.AccountProjection
import com.github.melancholic.fintrace.core.exception.NotFoundEntityException
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.service.DefaultIconRegistry
import com.github.melancholic.fintrace.core.util.TimestampProvider
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Rules that hold whoever the caller is: no Spring, no HTTP, no database. */
class AccountCommandValidationServiceTest {

    private class FakeAccountDAO(
        private val known: Set<Pair<UUID, UUID>>
    ) : AccountProjectionDAO {
        val asked = mutableListOf<Pair<UUID, UUID>>()

        override fun exists(workspaceId: UUID, accountId: UUID): Boolean {
            asked += workspaceId to accountId
            return workspaceId to accountId in known
        }

        override fun create(projection: AccountProjection): UUID = unsupported()
        override fun update(row: AccountProjection): AccountProjection = unsupported()
        override fun getById(workspaceId: UUID, accountId: UUID): AccountProjection = unsupported()
        override fun getAllAccounts(workspaceId: UUID, includeArchived: Boolean): List<AccountProjection> = unsupported()

        override fun allExists(
            workspaceId: UUID,
            accountIds: Set<UUID>,
            includeArchived: Boolean
        ): Boolean = unsupported()

        override fun remove(workspaceId: UUID, accountId: UUID): Unit = unsupported()
        override fun remove(workspaceId: UUID, ids: Set<UUID>): Unit = unsupported()
        override fun removeAll(workspaceId: UUID): Unit = unsupported()
        override fun touch(
            workspaceId: UUID,
            ids: Set<UUID>,
            touchedAt: Instant
        ): Unit = unsupported()

        private fun unsupported(): Nothing = throw UnsupportedOperationException("validation reads existence only")
    }

    private fun service(known: Set<Pair<UUID, UUID>> = emptySet(), dao: FakeAccountDAO = FakeAccountDAO(known)) =
        dao to AccountCommandValidationServiceImpl(AccountValidationServiceImpl(dao, ICONS), FixedClock)

    private object FixedClock : TimestampProvider {
        override fun now(): Instant = NOW
        override fun today(zone: ZoneId): LocalDate = LocalDate.ofInstant(NOW, zone)
    }

    @Test
    fun `accepts a well-formed account`() {
        val (_, validation) = service()

        validation.validate(CreateAccountCommand(workspaceId = WORKSPACE, name = "cash-eur", currency = "EUR", icon = null))
    }

    @Test
    fun `rejects a blank name`() {
        val (_, validation) = service()

        assertFailsWith<ValidationError> {
            validation.validate(CreateAccountCommand(workspaceId = WORKSPACE, name = "   ", currency = "EUR", icon = null))
        }
    }

    @Test
    fun `accepts any visible text on create and revise`() {
        val (_, validation) = service(known = setOf(WORKSPACE to ACCOUNT))

        (NameExamples.ACCEPTED + listOf("-leading", "semi;colon", "slash/name", NameExamples.LONGEST)).forEach {
            validation.validate(CreateAccountCommand(workspaceId = WORKSPACE, name = it, currency = "EUR", icon = null))
            validation.validate(ReviseAccountCommand(WORKSPACE, ACCOUNT, it, icon = null))
        }
    }

    @Test
    fun `rejects a refused or too long name on create and revise`() {
        val (_, validation) = service(known = setOf(WORKSPACE to ACCOUNT))

        (NameExamples.REFUSED + NameExamples.TOO_LONG).forEach {
            assertFailsWith<ValidationError>("expected '$it' to be rejected on create") {
                validation.validate(CreateAccountCommand(workspaceId = WORKSPACE, name = it, currency = "EUR", icon = null))
            }
            assertFailsWith<ValidationError>("expected '$it' to be rejected on revise") {
                validation.validate(ReviseAccountCommand(WORKSPACE, ACCOUNT, it, icon = null))
            }
        }
    }

    @Test
    fun `rejects a currency that is well-shaped but does not exist`() {
        val (_, validation) = service()

        // The reason the check is here and not only in the DTO: a regex cannot tell ZZZ from EUR.
        assertFailsWith<ValidationError> {
            validation.validate(CreateAccountCommand(workspaceId = WORKSPACE, name = "cash", currency = "ZZZ", icon = null))
        }
    }

    @Test
    fun `rejects a currency of the wrong shape`() {
        val (_, validation) = service()

        listOf("eur", "EURO", "EU", "").forEach {
            assertFailsWith<ValidationError>("expected '$it' to be rejected") {
                validation.validate(CreateAccountCommand(workspaceId = WORKSPACE, name = "cash", currency = it, icon = null))
            }
        }
    }

    @Test
    fun `accepts an icon from the set`() {
        val (_, validation) = service()

        validation.validate(CreateAccountCommand(workspaceId = WORKSPACE, name = "cash", currency = "EUR", icon = KNOWN_ICON))
    }

    @Test
    fun `rejects an icon outside the set on create`() {
        val (_, validation) = service()

        val error = assertFailsWith<ValidationError> {
            validation.validate(CreateAccountCommand(workspaceId = WORKSPACE, name = "cash", currency = "EUR", icon = "no-such-icon"))
        }
        assertEquals("icon", error.field)
    }

    @Test
    fun `rejects an icon outside the set on revise`() {
        val (_, validation) = service(known = setOf(WORKSPACE to ACCOUNT))

        val error = assertFailsWith<ValidationError> {
            validation.validate(ReviseAccountCommand(WORKSPACE, ACCOUNT, "renamed", icon = "no-such-icon"))
        }
        assertEquals("icon", error.field)
    }

    @Test
    fun `accepts an initial balance dated up to now, whatever its offset`() {
        val (_, validation) = service()

        validation.validate(withInitialBalance(NOW.atOffset(ZoneOffset.UTC)))
        validation.validate(withInitialBalance(NOW.atOffset(ZoneOffset.ofHours(9))))
    }

    @Test
    fun `rejects an initial balance dated in the future`() {
        val (_, validation) = service()

        val error = assertFailsWith<ValidationError> {
            validation.validate(withInitialBalance(NOW.plusSeconds(1).atOffset(ZoneOffset.ofHours(-5))))
        }
        assertEquals("initialBalanceAt", error.field)
    }

    @Test
    fun `rejects an initial balance and its time one without the other`() {
        val (_, validation) = service()

        val undated = assertFailsWith<ValidationError> { validation.validate(withInitialBalance(at = null)) }
        assertEquals("initialBalanceAt", undated.field)
        val absent = assertFailsWith<ValidationError> {
            validation.validate(withInitialBalance(NOW.atOffset(ZoneOffset.UTC), balance = null))
        }
        assertEquals("initialBalance", absent.field)
    }

    @Test
    fun `accepts a revision of an account that exists in the workspace`() {
        val (_, validation) = service(known = setOf(WORKSPACE to ACCOUNT))

        validation.validate(ReviseAccountCommand(WORKSPACE, ACCOUNT, "renamed", icon = null))
    }

    @Test
    fun `rejects a revision of an unknown account`() {
        val (_, validation) = service()

        assertFailsWith<NotFoundEntityException> {
            validation.validate(ReviseAccountCommand(WORKSPACE, ACCOUNT, "renamed", icon = null))
        }
    }

    @Test
    fun `looks the account up within the command's workspace`() {
        val (dao, validation) = service(known = setOf(WORKSPACE to ACCOUNT))

        assertFailsWith<NotFoundEntityException> {
            validation.validate(ReviseAccountCommand(OTHER_WORKSPACE, ACCOUNT, "renamed", icon = null))
        }

        // The same id in another workspace must not resolve — the lookup is scoped by both keys.
        assertEquals(listOf(OTHER_WORKSPACE to ACCOUNT), dao.asked)
    }

    @Test
    fun `accepts archiving and unarchiving an account that exists`() {
        val (_, validation) = service(known = setOf(WORKSPACE to ACCOUNT))

        // Setting a flag to the value it already holds is not a conflict, matching workspaces.
        validation.validate(SetAccountArchivedCommand(WORKSPACE, ACCOUNT, archived = true))
        validation.validate(SetAccountArchivedCommand(WORKSPACE, ACCOUNT, archived = false))
    }

    @Test
    fun `rejects archiving an unknown account`() {
        val (_, validation) = service()

        assertFailsWith<NotFoundEntityException> {
            validation.validate(SetAccountArchivedCommand(WORKSPACE, ACCOUNT, archived = true))
        }
    }

    private fun withInitialBalance(at: OffsetDateTime?, balance: BigDecimal? = BigDecimal.TEN) = CreateAccountCommand(
        workspaceId = WORKSPACE,
        name = "cash",
        currency = "EUR",
        icon = null,
        initialBalance = balance,
        initialBalanceAt = at,
    )

    private companion object {
        val NOW: Instant = Instant.parse("2026-12-15T21:30:00Z")
        val WORKSPACE: UUID = UUID.fromString("0199a1c2-3d4e-7f80-8123-000000000001")
        val OTHER_WORKSPACE: UUID = UUID.fromString("0199a1c2-3d4e-7f80-8123-000000000002")
        val ACCOUNT: UUID = UUID.fromString("0199a1c2-3d4e-7f80-8123-4567890abcde")
        const val KNOWN_ICON = "icon.finance.wallet"
        val ICONS = DefaultIconRegistry(IconsProperties(listOf(KNOWN_ICON)))
    }
}
