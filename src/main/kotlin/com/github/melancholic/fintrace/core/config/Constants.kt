package com.github.melancholic.fintrace.core.config

import com.github.melancholic.fintrace.core.config.TimeoutConstants.IMPORT_TIMEOUT_SECONDS

// System Constants
const val UUID_VERSION = 7

// API Constants
const val API_V1_BASE_PATH = "/api/v1"
const val ICONS_API_PATH = API_V1_BASE_PATH + "/icons"
const val USER_API_PATH = API_V1_BASE_PATH + "/users"
const val WORKSPACES_AREA_API_PATH = API_V1_BASE_PATH + "/workspaces"
const val WORKSPACE_AREA_API_PATH = WORKSPACES_AREA_API_PATH + "/{workspaceId}"
const val OPERATIONS_AREA_API_PATH = WORKSPACE_AREA_API_PATH + "/operations"
const val TRANSFERS_AREA_API_PATH = WORKSPACE_AREA_API_PATH + "/transfers"
const val ACCOUNTS_AREA_API_PATH = WORKSPACE_AREA_API_PATH + "/accounts"
const val ACCOUNT_BALANCE_ANCHORS_AREA_API_PATH = ACCOUNTS_AREA_API_PATH + "/{accountId}/balance-anchors"
const val CATEGORIES_AREA_API_PATH = WORKSPACE_AREA_API_PATH + "/categories"
const val STATISTICS_AREA_API_PATH = "$WORKSPACE_AREA_API_PATH/statistics"
const val IMPORT_AREA_API_PATH = "$WORKSPACE_AREA_API_PATH/import"

const val ADMIN_API_V1_BASE_PATH = "admin/api/v1"

// Business constants
const val ROOT_INCOME_CAT_NAME = "Income"
const val ROOT_EXPENSE_CAT_NAME = "Expense"
const val ROOT_OTHERS_CAT_NAME = "Others"

object MDCConstants {
    const val MDC_USER_ID = "userId"
    const val MDC_WORKSPACE_ID = "workspaceId"
}

object SecurityConstants {
    const val ROLE_USER = "USER"
    const val ROLE_ADMIN = "ADMIN"
    const val ROLE_IMPORTER = "IMPORTER"
}

object TimeoutConstants {
    const val IMPORT_TIMEOUT_SECONDS = 180
}

object WorkspaceImportConstants {
    const val IMPORT_LEASE_TIME = IMPORT_TIMEOUT_SECONDS + 60L // + 1min
    const val IMPORT_PROBLEM_ID_LIMIT = 100
}
