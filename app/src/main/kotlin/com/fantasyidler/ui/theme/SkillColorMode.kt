package com.fantasyidler.ui.theme

import androidx.compose.runtime.compositionLocalOf

/**
 * Settings > Skill colours: "skill" gives every skill its own accent, "category" one accent per
 * Skills tab section, "theme" the theme's primary everywhere so custom themes apply (issue #2219).
 */
val LocalSkillColorMode = compositionLocalOf { "skill" }
