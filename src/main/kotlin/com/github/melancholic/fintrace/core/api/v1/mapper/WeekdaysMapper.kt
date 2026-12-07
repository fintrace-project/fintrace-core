package com.github.melancholic.fintrace.core.api.v1.mapper

import com.github.melancholic.fintrace.core.api.v1.dto.WeekdaysResponse
import com.github.melancholic.fintrace.core.domain.statistic.Weekdays
import org.mapstruct.Mapper

@Mapper
interface WeekdaysMapper {
    fun toResponse(domain: Weekdays): WeekdaysResponse
}
