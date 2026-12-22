package com.archremote.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.archremote.app.ThemeMode
import com.archremote.app.ThemePalette
import com.archremote.app.ThemeSettings

private val CyanDark = darkColorScheme(
    primary = Color(0xFF67D1FF), onPrimary = Color(0xFF00344A),
    primaryContainer = Color(0xFF004C6A), onPrimaryContainer = Color(0xFFC2E8FF),
    secondary = Color(0xFFB5C7FF), secondaryContainer = Color(0xFF2B3E70), onSecondaryContainer = Color(0xFFDCE4FF),
    tertiary = Color(0xFF7BE4B2), tertiaryContainer = Color(0xFF005136), onTertiaryContainer = Color(0xFFA5F7CC),
    background = Color(0xFF0B0E14), onBackground = Color(0xFFE6ECF5),
    surface = Color(0xFF0B0E14), onSurface = Color(0xFFE6ECF5),
    surfaceContainerLowest = Color(0xFF070A0F), surfaceContainerLow = Color(0xFF111621),
    surfaceContainer = Color(0xFF161D2B), surfaceContainerHigh = Color(0xFF1E2738), surfaceContainerHighest = Color(0xFF273247),
)
private val CyanLight = lightColorScheme(
    primary = Color(0xFF00658E), onPrimary = Color.White, primaryContainer = Color(0xFFC7E7FF), onPrimaryContainer = Color(0xFF001E2E),
    secondary = Color(0xFF425B92), secondaryContainer = Color(0xFFD8E2FF),
    tertiary = Color(0xFF006C4A), tertiaryContainer = Color(0xFF9AF6CB),
    background = Color(0xFFF6F9FE), surface = Color(0xFFF6F9FE),
)

private val VioletDark = darkColorScheme(
    primary = Color(0xFFD0BCFF), onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B), onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFF8CD6FF), secondaryContainer = Color(0xFF1B4965),
    tertiary = Color(0xFFEFB8C8), tertiaryContainer = Color(0xFF633B48),
    background = Color(0xFF0E0B14), surface = Color(0xFF0E0B14),
    surfaceContainerLowest = Color(0xFF09070D), surfaceContainer = Color(0xFF1A1526),
    surfaceContainerHigh = Color(0xFF241E33), surfaceContainerHighest = Color(0xFF2F2842),
)
private val VioletLight = lightColorScheme(
    primary = Color(0xFF6750A4), primaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFF006493), secondaryContainer = Color(0xFFCAE6FF),
    tertiary = Color(0xFF7D5260), tertiaryContainer = Color(0xFFFFD8E4),
)

private val EmeraldDark = darkColorScheme(
    primary = Color(0xFF6EE7B7), onPrimary = Color(0xFF003826),
    primaryContainer = Color(0xFF005139), onPrimaryContainer = Color(0xFFA7F3D0),
    secondary = Color(0xFF7DD3FC), secondaryContainer = Color(0xFF0C4A6E),
    tertiary = Color(0xFFFDE047), tertiaryContainer = Color(0xFF524400),
    background = Color(0xFF08110E), surface = Color(0xFF08110E),
    surfaceContainerLowest = Color(0xFF050B09), surfaceContainer = Color(0xFF11201B),
    surfaceContainerHigh = Color(0xFF182C25), surfaceContainerHighest = Color(0xFF213A31),
)
private val EmeraldLight = lightColorScheme(
    primary = Color(0xFF006C4C), primaryContainer = Color(0xFF8FF8CE),
    secondary = Color(0xFF00658E), secondaryContainer = Color(0xFFC7E7FF),
)

private val AmberDark = darkColorScheme(
    primary = Color(0xFFFFB77C), onPrimary = Color(0xFF4D2700),
    primaryContainer = Color(0xFF6E3900), onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFFFFB4A9), secondaryContainer = Color(0xFF73332C),
    tertiary = Color(0xFF9CD0FF), tertiaryContainer = Color(0xFF004B73),
    background = Color(0xFF140E0A), surface = Color(0xFF140E0A),
    surfaceContainerLowest = Color(0xFF0D0906), surfaceContainer = Color(0xFF221912),
    surfaceContainerHigh = Color(0xFF2D2119), surfaceContainerHighest = Color(0xFF392B21),
)
private val AmberLight = lightColorScheme(
    primary = Color(0xFF8F4E00), primaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFF984037), secondaryContainer = Color(0xFFFFDAD5),
)

private val CrimsonDark = darkColorScheme(
    primary = Color(0xFFFF8A8A), onPrimary = Color(0xFF560A0E),
    primaryContainer = Color(0xFF7D1820), onPrimaryContainer = Color(0xFFFFDAD9),
    secondary = Color(0xFFFFB784), secondaryContainer = Color(0xFF5E3415),
    tertiary = Color(0xFF9EC5FF), tertiaryContainer = Color(0xFF193D6E),
    background = Color(0xFF130A0C), surface = Color(0xFF130A0C),
    surfaceContainerLowest = Color(0xFF0C0607), surfaceContainer = Color(0xFF211316),
    surfaceContainerHigh = Color(0xFF2C191D), surfaceContainerHighest = Color(0xFF382126),
)
private val CrimsonLight = lightColorScheme(
    primary = Color(0xFFB3262E), primaryContainer = Color(0xFFFFDAD9),
    secondary = Color(0xFF8B4D1E), secondaryContainer = Color(0xFFFFDCC2),
)

private val SakuraDark = darkColorScheme(
    primary = Color(0xFFFF9ECE), onPrimary = Color(0xFF541036),
    primaryContainer = Color(0xFF7A2050), onPrimaryContainer = Color(0xFFFFD8EA),
    secondary = Color(0xFFCBB6FF), secondaryContainer = Color(0xFF42306E),
    tertiary = Color(0xFF86EFAC), tertiaryContainer = Color(0xFF14532D),
    background = Color(0xFF140B11), surface = Color(0xFF140B11),
    surfaceContainerLowest = Color(0xFF0D060B), surfaceContainer = Color(0xFF22141E),
    surfaceContainerHigh = Color(0xFF2D1B28), surfaceContainerHighest = Color(0xFF3A2334),
)
private val SakuraLight = lightColorScheme(
    primary = Color(0xFFAD2B6B), primaryContainer = Color(0xFFFFD8EA),
    secondary = Color(0xFF664FA3), secondaryContainer = Color(0xFFE9DDFF),
)

private val OceanDark = darkColorScheme(
    primary = Color(0xFF7CB8FF), onPrimary = Color(0xFF002F65),
    primaryContainer = Color(0xFF00458F), onPrimaryContainer = Color(0xFFD4E3FF),
    secondary = Color(0xFF7CE8E0), secondaryContainer = Color(0xFF004F4B),
    tertiary = Color(0xFFB4C5FF), tertiaryContainer = Color(0xFF293B70),
    background = Color(0xFF070D17), surface = Color(0xFF070D17),
    surfaceContainerLowest = Color(0xFF04080F), surfaceContainer = Color(0xFF101A2B),
    surfaceContainerHigh = Color(0xFF17243B), surfaceContainerHighest = Color(0xFF20304D),
)
private val OceanLight = lightColorScheme(
    primary = Color(0xFF0A58B8), primaryContainer = Color(0xFFD4E3FF),
    secondary = Color(0xFF006A65), secondaryContainer = Color(0xFF9DF2EA),
)

private val TokyoDark = darkColorScheme(
    primary = Color(0xFF7AA2F7), onPrimary = Color(0xFF102247),
    primaryContainer = Color(0xFF243B6B), onPrimaryContainer = Color(0xFFDBE6FF),
    secondary = Color(0xFFBB9AF7), secondaryContainer = Color(0xFF3D2E66),
    tertiary = Color(0xFF73DACA), tertiaryContainer = Color(0xFF174A43),
    background = Color(0xFF1A1B26), onBackground = Color(0xFFC0CAF5),
    surface = Color(0xFF1A1B26), onSurface = Color(0xFFC0CAF5),
    surfaceContainerLowest = Color(0xFF13141C), surfaceContainer = Color(0xFF24283B),
    surfaceContainerHigh = Color(0xFF2D324A), surfaceContainerHighest = Color(0xFF383E5C),
)
private val TokyoLight = lightColorScheme(
    primary = Color(0xFF34548A), primaryContainer = Color(0xFFD8E3F8),
    secondary = Color(0xFF5A4A78), secondaryContainer = Color(0xFFE7DDF8),
    tertiary = Color(0xFF166775), tertiaryContainer = Color(0xFFC2F0F7),
    background = Color(0xFFD5D6DB), surface = Color(0xFFD5D6DB),
)

private val GruvboxDark = darkColorScheme(
    primary = Color(0xFFFABD2F), onPrimary = Color(0xFF3C2900),
    primaryContainer = Color(0xFF5C4200), onPrimaryContainer = Color(0xFFFFE5A3),
    secondary = Color(0xFFB8BB26), secondaryContainer = Color(0xFF424508),
    tertiary = Color(0xFF83A598), tertiaryContainer = Color(0xFF274239),
    background = Color(0xFF1D2021), onBackground = Color(0xFFEBDBB2),
    surface = Color(0xFF1D2021), onSurface = Color(0xFFEBDBB2),
    surfaceContainerLowest = Color(0xFF141617), surfaceContainer = Color(0xFF282828),
    surfaceContainerHigh = Color(0xFF32302F), surfaceContainerHighest = Color(0xFF3C3836),
)
private val GruvboxLight = lightColorScheme(
    primary = Color(0xFFB57614), primaryContainer = Color(0xFFF9E2AF),
    secondary = Color(0xFF79740E), secondaryContainer = Color(0xFFE5E6A8),
    background = Color(0xFFFBF1C7), surface = Color(0xFFFBF1C7),
)

private val MonochromeDark = darkColorScheme(
    primary = Color(0xFFF3F4F6), onPrimary = Color(0xFF0A0A0A),
    primaryContainer = Color(0xFF2A2A2A), onPrimaryContainer = Color(0xFFF3F4F6),
    secondary = Color(0xFFD1D5DB), secondaryContainer = Color(0xFF222222), onSecondaryContainer = Color(0xFFE5E7EB),
    tertiary = Color(0xFF9CA3AF), tertiaryContainer = Color(0xFF1F1F1F), onTertiaryContainer = Color(0xFFE5E7EB),
    background = Color(0xFF000000), onBackground = Color(0xFFF3F4F6),
    surface = Color(0xFF000000), onSurface = Color(0xFFF3F4F6),
    surfaceContainerLowest = Color(0xFF000000), surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF1B1B1B), surfaceContainerHighest = Color(0xFF262626),
)
private val MonochromeLight = lightColorScheme(
    primary = Color(0xFF111827), onPrimary = Color.White,
    primaryContainer = Color(0xFFE5E7EB), onPrimaryContainer = Color(0xFF111827),
    secondary = Color(0xFF374151), secondaryContainer = Color(0xFFE5E7EB),
    background = Color(0xFFFFFFFF), surface = Color(0xFFFFFFFF),
)

val ExpressiveShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

val ExpressiveTypography = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
)

@Composable
fun DeM0nstrationTheme(
    settings: ThemeSettings,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (settings.mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val context = LocalContext.current

    val colors: ColorScheme = when (settings.palette) {
        ThemePalette.SYSTEM -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (useDark) CyanDark else CyanLight
            }
        }
        ThemePalette.CYAN -> if (useDark) CyanDark else CyanLight
        ThemePalette.VIOLET -> if (useDark) VioletDark else VioletLight
        ThemePalette.EMERALD -> if (useDark) EmeraldDark else EmeraldLight
        ThemePalette.AMBER -> if (useDark) AmberDark else AmberLight
        ThemePalette.CRIMSON -> if (useDark) CrimsonDark else CrimsonLight
        ThemePalette.SAKURA -> if (useDark) SakuraDark else SakuraLight
        ThemePalette.OCEAN -> if (useDark) OceanDark else OceanLight
        ThemePalette.TOKYO -> if (useDark) TokyoDark else TokyoLight
        ThemePalette.GRUVBOX -> if (useDark) GruvboxDark else GruvboxLight
        ThemePalette.MONOCHROME -> if (useDark) MonochromeDark else MonochromeLight
    }

    MaterialTheme(
        colorScheme = colors,
        shapes = ExpressiveShapes,
        typography = ExpressiveTypography,
        content = content,
    )
}
