package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.api.v1.dto.IconEntryResponse
import com.github.melancholic.fintrace.core.api.v1.dto.ListResponse
import com.github.melancholic.fintrace.core.config.ICONS_API_PATH
import com.github.melancholic.fintrace.core.facade.IconsFacade
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping(ICONS_API_PATH)
@Tag(name = "Icons")
class IconsRestController(
    private val iconsFacade: IconsFacade,
) {

    @Operation(summary = "List the icon names")
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Every name an icon field accepts, in a fixed order"),
    )
    @GetMapping
    fun getRegisteredIcons(): ResponseEntity<ListResponse<IconEntryResponse>> {
        val response = ListResponse(
            items = iconsFacade.getRegisteredIcons().map { IconEntryResponse(name = it) },
        )
        return ResponseEntity.ok(response)
    }
}
