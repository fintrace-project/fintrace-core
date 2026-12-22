package com.github.melancholic.fintrace.core.service.conversion

import java.time.ZoneId
import java.time.ZoneOffset

// Rates are dated by publication day, as Frankfurter keeps them in UTC; no caller's zone applies
val RATES_ZONE: ZoneId = ZoneOffset.UTC
