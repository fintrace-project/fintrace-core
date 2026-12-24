package com.github.melancholic.fintrace.core.validation

object ValidationConstants {
    const val MAX_NAME_LENGTH = 60
    const val MAX_ICON_LENGTH = 60
    const val MAX_EXTERNAL_REF_LENGTH = 60
    const val MAX_CATEGORY_TREE_NODES = 200

    // A denylist, see design-decisions §4.13.2
    const val NAME_PATTERN = "[^\\p{C}\\p{Z}\\p{M}](?:[^\\p{C}\\p{Z}]| )*"
    const val WORKSPACE_NAME_PATTERN = NAME_PATTERN
    const val ACCOUNT_NAME_PATTERN = NAME_PATTERN
    const val CATEGORY_NAME_PATTERN = NAME_PATTERN
    const val CURRENCY_PATTERN = "[A-Z]{3}"
}
