package hr.foi.smartwoodrecognition.slika.kamera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Udio kraće strane ekrana koji zauzima kvadratni okvir.
 *
 * 90 %: fotografija je izrezana na omjer ekrana, pa okvir na fotografiji od 12 MP (širina ≈ 1800 px)
 * iznosi ≈ 1620 px, a mreža isječaka koju model gleda (najviše 3 × 500 = 1500 px) stane cijela u
 * okvir. Na većim rezolucijama tim više; samo kod fotografija užih od ≈ 1700 px mreža viri izvan
 * okvira.
 */
private const val UDIO_OKVIRA = 0.9f

/**
 * Zatamnjeni sloj s kvadratnim „prozorom” u sredini i kutnim oznakama; uputa je odmah ispod okvira.
 * Kvadrat odgovara sredini slike iz koje model kasnije uzima isječke.
 *
 * @param uputa tekst ispod okvira
 * @param modifier veličina i položaj sloja
 */
@Composable
fun OkvirZaSkeniranje(uputa: String, modifier: Modifier = Modifier) {
    /** Boja kutnih oznaka. */
    val akcent = MaterialTheme.colorScheme.primaryContainer

    BoxWithConstraints(modifier) {
        /** Gustoća ekrana za pretvorbu između dp i piksela. */
        val gustoca = LocalDensity.current
        /** Stranica okvira u pikselima. */
        val stranicaPx = with(gustoca) { minOf(maxWidth, maxHeight).toPx() } * UDIO_OKVIRA
        /** Stranica okvira u dp. */
        val stranicaDp = with(gustoca) { stranicaPx.toDp() }

        Canvas(
            Modifier
                .matchParentSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            /** Lijevi rub okvira. */
            val lijevo = (size.width - stranicaPx) / 2
            /** Gornji rub okvira. */
            val gore = (size.height - stranicaPx) / 2
            /** Zaobljenje kutova prozirne rupe u zatamnjenju. */
            val radijus = CornerRadius(16.dp.toPx())

            drawRect(Color.Black.copy(alpha = 0.55f))
            drawRoundRect(
                color = Color.Transparent,
                topLeft = Offset(lijevo, gore),
                size = Size(stranicaPx, stranicaPx),
                cornerRadius = radijus,
                blendMode = BlendMode.Clear,
            )

            /** Duljina crte kutne oznake. */
            val duljina = stranicaPx * 0.12f
            /** Debljina crte kutne oznake. */
            val debljina = 5.dp.toPx()
            /** Desni rub okvira. */
            val desno = lijevo + stranicaPx
            /** Donji rub okvira. */
            val dolje = gore + stranicaPx
            listOf(
                Triple(Offset(lijevo, gore), 1f, 1f),
                Triple(Offset(desno, gore), -1f, 1f),
                Triple(Offset(lijevo, dolje), 1f, -1f),
                Triple(Offset(desno, dolje), -1f, -1f),
            ).forEach { (kut, sx, sy) ->
                drawLine(akcent, kut, kut + Offset(duljina * sx, 0f), debljina, StrokeCap.Round)
                drawLine(akcent, kut, kut + Offset(0f, duljina * sy), debljina, StrokeCap.Round)
            }
        }

        Box(
            Modifier
                .align(Alignment.Center)
                .offset(y = stranicaDp / 2 + 36.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = uputa,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
    }
}
