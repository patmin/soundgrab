package at.minich.soundgrab.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object C {
    val Bg = Color(0xFF121212)
    val Surface = Color(0xFF181818)
    val Card = Color(0xFF242424)
    val CardHi = Color(0xFF2E2E2E)
    val Green = Color(0xFF1ED760)
    val GreenDark = Color(0xFF1DB954)
    val Text = Color(0xFFFFFFFF)
    val Sub = Color(0xFFB3B3B3)
    val Muted = Color(0xFF7A7A7A)
    val Error = Color(0xFFF15E6C)
}

private val scheme = darkColorScheme(
    primary = C.Green,
    onPrimary = Color.Black,
    secondary = C.Green,
    background = C.Bg,
    onBackground = C.Text,
    surface = C.Bg,
    onSurface = C.Text,
    surfaceVariant = C.Card,
    onSurfaceVariant = C.Sub,
    surfaceContainer = C.Surface,
    surfaceContainerHigh = C.Card,
    surfaceContainerHighest = C.CardHi,
    surfaceContainerLow = C.Surface,
    error = C.Error,
    outline = C.Muted,
)

private val typo = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 13.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun SoundGrabTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typo, content = content)
}
