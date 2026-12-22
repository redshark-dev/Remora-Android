package io.github.redshark_dev.remora

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

class Colours(val background: Color, val fill: Color, val text: Color, val secondary: Color)

private val dark = Colours(Color.Black, Color(0xFF1C1C1C), Color.White, Color(0xFFA3A3A3))
private val light = Colours(Color.White, Color(0xFFF0F0F0), Color(0xFF0A0A0A), Color(0xFF666666))

@Composable
fun systemColours() = if (isSystemInDarkTheme()) dark else light
