package com.github.melancholic.fintrace.core.dao.mapper

import com.github.melancholic.fintrace.core.domain.entity.ImportJobHeader
import com.github.melancholic.fintrace.core.domain.entity.ImportJobStatus
import com.github.melancholic.fintrace.core.util.getInstant
import com.github.melancholic.fintrace.core.util.getInstantOrNull
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Component
import java.sql.ResultSet
import java.util.*

@Component
class ImportJobHeaderRowMapper : RowMapper<ImportJobHeader> {
    override fun mapRow(rs: ResultSet, rowNum: Int): ImportJobHeader = ImportJobHeader(
        id = rs.getObject("id", UUID::class.java),
        workspaceId = rs.getObject("workspace_id", UUID::class.java),
        status = ImportJobStatus.valueOf(rs.getString("status")),
        startedBy = rs.getObject("started_by", UUID::class.java),
        startedAt = rs.getInstant("started_at"),
        finishedAt = rs.getInstantOrNull("finished_at"),
        importerName = rs.getString("importer_name"),
        importerVersion = rs.getString("importer_version")
    )
}
