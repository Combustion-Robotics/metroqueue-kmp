/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.utils

import androidx.compose.runtime.Composable

/** Whether the system is saving battery now. Decorative motion stops while it is. */
@Composable
internal expect fun rememberPowerSaveMode(): Boolean
