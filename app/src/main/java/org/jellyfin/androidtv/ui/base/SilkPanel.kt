package org.jellyfin.androidtv.ui.base

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val panelShape = RoundedCornerShape(18.dp)
private val panelTint = Brush.linearGradient(listOf(Color(0xF32C2C2E), Color(0xF5141517), Color(0xF7191A1D)))
private val panelEdge = Brush.verticalGradient(listOf(Color(0x42FFF9EC), Color(0x12FFF9EC)))

internal fun Modifier.silkPanel() = background(panelTint, panelShape).border(.75.dp, panelEdge, panelShape)
