package ru.domovoy.panel

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput

/** Closes the open device sheet the way a hand does: a tap on the dimmed wall just above it. */
internal fun SemanticsNodeInteractionsProvider.dismissSheet() {
    onNodeWithContentDescription(SHEET_DISMISS).performTouchInput { click(Offset(centerX, 1f)) }
}
