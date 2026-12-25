package hr.foi.smartwoodrecognition.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Boje drva raspoređene po ulogama Material 3 za svijetlu temu. */
private val SvijetleBojeDrva = lightColorScheme(
    primary = Orah,
    onPrimary = NaOrahu,
    primaryContainer = SvijetliHrast,
    onPrimaryContainer = NaSvijetlomHrastu,
    secondary = Tikovina,
    onSecondary = NaTikovini,
    secondaryContainer = Bukva,
    onSecondaryContainer = NaBukvi,
    tertiary = Mahovina,
    onTertiary = NaMahovini,
    tertiaryContainer = SvijetlaMahovina,
    onTertiaryContainer = NaSvijetlojMahovini,
    background = Breza,
    onBackground = NaBrezi,
    surface = Breza,
    onSurface = NaBrezi,
    surfaceVariant = Piljevina,
    onSurfaceVariant = NaPiljevini,
    outline = RubSvijetli,
    outlineVariant = RubSvijetliBlagi,
    surfaceContainerLowest = PodlogaSv0,
    surfaceContainerLow = PodlogaSv1,
    surfaceContainer = PodlogaSv2,
    surfaceContainerHigh = PodlogaSv3,
    surfaceContainerHighest = PodlogaSv4,
)

/** Boje drva raspoređene po ulogama Material 3 za tamnu temu. */
private val TamneBojeDrva = darkColorScheme(
    primary = HrastTamna,
    onPrimary = NaHrastuTamna,
    primaryContainer = OrahTamni,
    onPrimaryContainer = NaOrahuTamnom,
    secondary = TikovinaTamna,
    onSecondary = NaTikoviniTamna,
    secondaryContainer = TikovinaTamnaPodloga,
    onSecondaryContainer = NaTikoviniTamnaPodloga,
    tertiary = MahovinaTamna,
    onTertiary = NaMahoviniTamna,
    tertiaryContainer = MahovinaTamnaPodloga,
    onTertiaryContainer = NaMahoviniTamnaPodloga,
    background = TamniOrah,
    onBackground = NaTamnomOrahu,
    surface = TamniOrah,
    onSurface = NaTamnomOrahu,
    surfaceVariant = KoraTamna,
    onSurfaceVariant = NaKoriTamna,
    outline = RubTamni,
    outlineVariant = RubTamniBlagi,
    surfaceContainerLowest = PodlogaTa0,
    surfaceContainerLow = PodlogaTa1,
    surfaceContainer = PodlogaTa2,
    surfaceContainerHigh = PodlogaTa3,
    surfaceContainerHighest = PodlogaTa4,
)

/**
 * Tema aplikacije u bojama drva (svijetla ili tamna prema postavci sustava). Dinamičke boje (Android
 * 12+, boje iz pozadine mobitela) su isključene, da aplikacija uvijek izgleda „drveno”.
 *
 * @param darkTheme true = tamna tema; zadano prema postavci sustava
 * @param dynamicColor true = boje iz pozadine mobitela (Android 12+)
 * @param content sadržaj na koji se tema primjenjuje
 */
@Composable
fun SmartWoodRecognitionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    /** Odabrana shema boja. */
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            /** Context iz kojeg se čitaju dinamičke boje. */
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> TamneBojeDrva
        else -> SvijetleBojeDrva
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
