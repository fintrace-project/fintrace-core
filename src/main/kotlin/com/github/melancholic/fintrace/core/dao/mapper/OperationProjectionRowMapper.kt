package com.github.melancholic.fintrace.core.dao.mapper

import com.github.melancholic.fintrace.core.domain.entity.OperationKind
import com.github.melancholic.fintrace.core.domain.projection.OperationProjection
import com.github.melancholic.fintrace.core.util.getInstant
import com.github.melancholic.fintrace.core.util.getOffsetDateTime
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Component
import java.sql.ResultSet
import java.util.*

@Component
class OperationProjectionRowMapper : RowMapper<OperationProjection> {
    override fun mapRow(rs: ResultSet, rowNum: Int): OperationProjection = OperationProjection(
        id = rs.getObject("id", UUID::class.java),
        workspaceId = rs.getObject("workspace_id", UUID::class.java),
        amount = rs.getBigDecimal("amount"),
        kind = OperationKind.valueOf(rs.getString("kind")),
        accountId = rs.getObject("account_id", UUID::class.java),
        categoryId = rs.getObject("category_id", UUID::class.java),
        transferId = rs.getObject("transfer_id", UUID::class.java),
        counterpartId = rs.getObject("counterpart_id", UUID::class.java),
        comment = rs.getString("comment"),
        externalRef = rs.getString("external_ref"),
        occurredAt = rs.getOffsetDateTime("occurred_at", "occurred_offset"),
        recordedAt = rs.getInstant("recorded_at"),
    )
}
