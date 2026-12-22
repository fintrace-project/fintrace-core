package com.github.melancholic.fintrace.core.dao.mapper

import com.github.melancholic.fintrace.core.domain.projection.BalanceAnchorProjection
import com.github.melancholic.fintrace.core.util.getInstant
import com.github.melancholic.fintrace.core.util.getOffsetDateTime
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Component
import java.sql.ResultSet
import java.util.*

@Component
class BalanceAnchorProjectionRowMapper : RowMapper<BalanceAnchorProjection> {
    override fun mapRow(rs: ResultSet, rowNum: Int): BalanceAnchorProjection = BalanceAnchorProjection(
        id = rs.getObject("id", UUID::class.java),
        workspaceId = rs.getObject("workspace_id", UUID::class.java),
        accountId = rs.getObject("account_id", UUID::class.java),
        value = rs.getBigDecimal("value"),
        occurredAt = rs.getOffsetDateTime("occurred_at", "occurred_offset"),
        externalRef = rs.getString("external_ref"),
        recordedAt = rs.getInstant("recorded_at"),
    )
}
