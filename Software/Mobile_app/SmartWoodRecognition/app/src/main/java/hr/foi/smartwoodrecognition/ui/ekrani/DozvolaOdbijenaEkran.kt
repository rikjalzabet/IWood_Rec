package hr.foi.smartwoodrecognition.ui.ekrani

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import hr.foi.smartwoodrecognition.R
import hr.foi.smartwoodrecognition.ui.theme.SmartWoodRecognitionTheme

/**
 * Ekran „Potrebna je dozvola”: prikazuje se kad korisnik odbije dozvolu koju izvor slike traži.
 *
 * Ekran ne zna ništa o dozvolama ni Androidu – samo prikaže tekst i gumbe i javi klik. Odluku o tome
 * kada se prikazuje i što gumbi rade donosi
 * [hr.foi.smartwoodrecognition.ui.dozvole.ProvjeraDozvoleAplikacije_strgy_context].
 *
 * @param ikona ikona izvora (npr. kamera)
 * @param objasnjenje zašto izvor treba dozvolu
 * @param moziPitatiPonovno true = odbijeno jednom (prikaže se i „Pokušaj ponovno”), false = odbijeno
 *   dvaput, Android više ne prikazuje upit (ostaju samo postavke)
 * @param onPostavke klik na „Otvori postavke”
 * @param onPonovno klik na „Pokušaj ponovno”
 * @param onOdustani klik na „Natrag”
 */
@Composable
fun DozvolaOdbijenaEkran(
    @DrawableRes ikona: Int,
    objasnjenje: String,
    moziPitatiPonovno: Boolean,
    onPostavke: () -> Unit,
    onPonovno: () -> Unit,
    onOdustani: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(ikona),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp),
        )
        Text(
            text = "Potrebna je dozvola",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Text(
            text = objasnjenje + "\n\nBez dozvole ne možete koristiti ovu mogućnost. " +
                "Uključite je ručno u postavkama aplikacije (Dozvole).",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onPostavke, modifier = Modifier.fillMaxWidth()) {
            Text("Otvori postavke")
        }
        if (moziPitatiPonovno) {
            OutlinedButton(onClick = onPonovno, modifier = Modifier.fillMaxWidth()) {
                Text("Pokušaj ponovno")
            }
        }
        TextButton(onClick = onOdustani) { Text("Natrag") }
    }
}

/** Primjer objašnjenja za preglede u Android Studiju. */
private const val PRIMJER_OBJASNJENJA =
    "Aplikacija treba kameru da biste mogli slikati drvo koje želite prepoznati."

/** Pregled ekrana kad je dozvola odbijena jednom. */
@Preview(name = "Odbijeno jednom", showBackground = true, heightDp = 800)
@Composable
private fun OdbijenoJednomPreview() {
    SmartWoodRecognitionTheme(dynamicColor = false) {
        Surface {
            DozvolaOdbijenaEkran(R.drawable.ic_kamera, PRIMJER_OBJASNJENJA, moziPitatiPonovno = true, {}, {}, {})
        }
    }
}

/** Pregled ekrana kad je dozvola odbijena dvaput. */
@Preview(name = "Odbijeno dvaput", showBackground = true, heightDp = 800)
@Composable
private fun OdbijenoDvaputPreview() {
    SmartWoodRecognitionTheme(dynamicColor = false) {
        Surface {
            DozvolaOdbijenaEkran(R.drawable.ic_kamera, PRIMJER_OBJASNJENJA, moziPitatiPonovno = false, {}, {}, {})
        }
    }
}
