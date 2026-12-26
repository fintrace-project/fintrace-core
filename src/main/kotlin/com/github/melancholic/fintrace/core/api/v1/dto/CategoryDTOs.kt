package com.github.melancholic.fintrace.core.api.v1.dto

import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.CategorySystemCode
import com.github.melancholic.fintrace.core.validation.UUIDv7
import com.github.melancholic.fintrace.core.validation.ValidationConstants.CATEGORY_NAME_PATTERN
import com.github.melancholic.fintrace.core.validation.ValidationConstants.MAX_ICON_LENGTH
import com.github.melancholic.fintrace.core.validation.ValidationConstants.MAX_NAME_LENGTH
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Pattern
import org.hibernate.validator.constraints.CodePointLength
import org.hibernate.validator.constraints.Length
import java.time.Instant
import java.util.*

data class CreateCategoryRequest(
    @UUIDv7
    val id: UUID? = null,
    @CodePointLength(max = MAX_NAME_LENGTH)
    @NotBlank
    @Pattern(regexp = CATEGORY_NAME_PATTERN)
    val name: String,
    val parentId: UUID,
    @Length(max = MAX_ICON_LENGTH)
    val icon: String?
)

data class UpdateCategoryRequest(
    @CodePointLength(max = MAX_NAME_LENGTH)
    @NotBlank
    @Pattern(regexp = CATEGORY_NAME_PATTERN)
    val name: String,
    val parentId: UUID,
    @Length(max = MAX_ICON_LENGTH)
    val icon: String?
)

data class CreateCategoryTreeRequest(
    @NotEmpty
    @Valid
    val nodes: List<CategoryTreeTopNodeRequest>
)

data class CategoryTreeTopNodeRequest(
    val parentId: UUID,
    @CodePointLength(max = MAX_NAME_LENGTH)
    @NotBlank
    @Pattern(regexp = CATEGORY_NAME_PATTERN)
    val name: String,
    @Length(max = MAX_ICON_LENGTH)
    val icon: String?,
    @Valid
    val children: List<CategoryTreeNodeRequest> = emptyList()
)

data class CategoryTreeNodeRequest(
    @CodePointLength(max = MAX_NAME_LENGTH)
    @NotBlank
    @Pattern(regexp = CATEGORY_NAME_PATTERN)
    val name: String,
    @Length(max = MAX_ICON_LENGTH)
    val icon: String?,
    @Valid
    @ArraySchema(schema = Schema(implementation = CategoryTreeNodeRequest::class))
    val children: List<CategoryTreeNodeRequest> = emptyList()
)

data class CategoryTreeNodeResponse(
    val category: CategoryResponse,
    val children: List<CategoryTreeNodeResponse>
)

data class CategoryResponse(
    val id: UUID,
    val workspaceId: UUID,
    val parentId: UUID?,
    val name: String,
    val kind: CategoryKind,
    val archived: Boolean,
    val systemCode: CategorySystemCode?,
    val icon: String?,
    val recordedAt: Instant,
    val touchedAt: Instant?
)
