package com.github.melancholic.fintrace.core.dao.mapper

import com.github.melancholic.fintrace.core.domain.entity.User
import com.github.melancholic.fintrace.core.util.getInstant
import org.springframework.jdbc.core.RowMapper
import org.springframework.stereotype.Component
import java.sql.ResultSet
import java.util.*

@Component
class UserRowMapper : RowMapper<User> {
    override fun mapRow(rs: ResultSet, rowNum: Int): User = User(
        id = rs.getObject("id", UUID::class.java),
        username = rs.getString("username"),
        externalId = rs.getString("external_id"),
        createdAt = rs.getInstant("created_at"),
    )
}
