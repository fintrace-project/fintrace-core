package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.api.v1.dto.BalanceAnchorResponse
import com.github.melancholic.fintrace.core.api.v1.dto.CreateBalanceAnchorRequest
import com.github.melancholic.fintrace.core.api.v1.dto.ListResponse
import com.github.melancholic.fintrace.core.api.v1.mapper.BalanceAnchorMapper
import com.github.melancholic.fintrace.core.config.ACCOUNT_BALANCE_ANCHORS_AREA_API_PATH
import com.github.melancholic.fintrace.core.domain.command.CancelBalanceAnchorCommand
import com.github.melancholic.fintrace.core.domain.command.CreateBalanceAnchorCommand
import com.github.melancholic.fintrace.core.domain.entity.BalanceAnchorContainer
import com.github.melancholic.fintrace.core.facade.CommandFacade
import com.github.melancholic.fintrace.core.facade.ProjectionFacade
import com.github.melancholic.fintrace.core.util.TimestampProvider
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder
import java.time.ZoneId
import java.util.*

@RestController
@RequestMapping(ACCOUNT_BALANCE_ANCHORS_AREA_API_PATH)
@Tag(name = "Balance Anchors")
class BalanceAnchorsRestController(
    private val commandFacade: CommandFacade,
    private val projectionFacade: ProjectionFacade,
    private val mapper: BalanceAnchorMapper,
    private val timestampProvider: TimestampProvider
) {

    @Operation(summary = "Record a balance anchor")
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Created; `Location` points at it"),
        ApiResponse(responseCode = "400", description = "Malformed body, or a missing or unknown `timeZone`"),
        ApiResponse(responseCode = "404", description = "No such account in this workspace"),
        ApiResponse(responseCode = "409", description = "The account is archived, or the workspace is"),
    )
    @PostMapping
    fun createNewBalanceAnchor(
        @PathVariable("workspaceId") workspaceId: UUID,
        @PathVariable("accountId") accountId: UUID,
        @Parameter(description = "The caller's IANA time zone; the anchor is dated now at its offset")
        @RequestParam("timeZone") zone: ZoneId,
        @Valid @RequestBody request: CreateBalanceAnchorRequest
    ): ResponseEntity<BalanceAnchorResponse> {
        val (projection, difference) = commandFacade.processCommand(
            CreateBalanceAnchorCommand(
                workspaceId = workspaceId,
                id = request.id,
                accountId = accountId,
                value = request.value,
                occurredAt = timestampProvider.now().atZone(zone).toOffsetDateTime(),
            )
        )

        val location = MvcUriComponentsBuilder
            .fromController(BalanceAnchorsRestController::class.java)
            .path("/{anchorId}")
            .buildAndExpand(workspaceId, accountId, projection.id)
            .toUri()

        return ResponseEntity
            .created(location)
            .body(mapper.toResponse(projection, difference))
    }

    @Operation(summary = "List an account's balance anchors")
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Newest first; empty when the account has none"),
        ApiResponse(responseCode = "404", description = "No such account in this workspace"),
    )
    @GetMapping
    fun getAllBalanceAnchors(
        @PathVariable("workspaceId") workspaceId: UUID,
        @PathVariable("accountId") accountId: UUID
    ): ResponseEntity<ListResponse<BalanceAnchorResponse>> {
        val containers: List<BalanceAnchorContainer> =
            projectionFacade.getAllBalanceAnchors(workspaceId, accountId)
        return ResponseEntity
            .ok(ListResponse(mapper.toResponseList(containers)))
    }

    @Operation(summary = "Fetch a balance anchor")
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Found"),
        ApiResponse(responseCode = "404", description = "No such anchor on this account"),
    )
    @GetMapping("/{anchorId}")
    fun getBalanceAnchor(
        @PathVariable("workspaceId") workspaceId: UUID,
        @PathVariable("accountId") accountId: UUID,
        @PathVariable("anchorId") anchorId: UUID
    ): ResponseEntity<BalanceAnchorResponse> {
        val container: BalanceAnchorContainer = projectionFacade.getBalanceAnchor(workspaceId, accountId, anchorId)
        return ResponseEntity
            .ok(mapper.toResponse(container.projection, container.difference))
    }

    @Operation(summary = "Delete a balance anchor")
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Deleted; the row is removed, the event remains"),
        ApiResponse(responseCode = "404", description = "No such anchor on this account"),
        ApiResponse(
            responseCode = "409",
            description = "Not the account's most recent anchor, or the workspace is archived"
        ),
    )
    @DeleteMapping("/{anchorId}")
    fun deleteBalanceAnchor(
        @PathVariable("workspaceId") workspaceId: UUID,
        @PathVariable("accountId") accountId: UUID,
        @PathVariable("anchorId") anchorId: UUID
    ): ResponseEntity<Void> {
        commandFacade.processCommand(
            CancelBalanceAnchorCommand(
                workspaceId = workspaceId,
                accountId = accountId,
                anchorId = anchorId
            )
        )
        return ResponseEntity.noContent().build()
    }
}
