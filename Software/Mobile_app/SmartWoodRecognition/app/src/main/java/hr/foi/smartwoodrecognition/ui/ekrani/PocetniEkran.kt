package hr.foi.smartwoodrecognition.ui.ekrani

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import hr.foi.smartwoodrecognition.R
import hr.foi.smartwoodrecognition.slika.IzvorSlike_strgy_strgy
import hr.foi.smartwoodrecognition.ui.theme.SmartWoodRecognitionTheme

/**
 * Početni ekran: po jedan gumb za svaki izvor slike (kamera, galerija …). Ekran ne zna koji su izvori
 * – prikazuje ono što dobije (vidi IzvoriSlika).
 *
 * @param izvori izvori za koje se prikazuju gumbi
 * @param onOdabir poziva se s izvorom koji je korisnik odabrao
 */
@Composable
fun PocetniEkran(izvori: List<IzvorSlike_strgy_strgy>, onOdabir: (IzvorSlike_strgy_strgy) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "Smart Wood Recognition",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 24.dp),
        )
        Text(
            "Aplikacija prepoznaje vrstu drva na temelju fotografije daske.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        UputaZaSlikanje()

        izvori.forEach { izvor -> GumbIzvora(izvor, onClick = { onOdabir(izvor) }) }
    }
}

/**
 * Veliki gumb jednog izvora: ikona, naziv i opis.
 *
 * @param izvor izvor koji gumb predstavlja
 * @param onClick poziva se na dodir
 */
@Composable
private fun GumbIzvora(izvor: IzvorSlike_strgy_strgy, onClick: () -> Unit) {
    ElevatedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(
            Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(izvor.ikona),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(40.dp),
            )
            Column(Modifier.padding(start = 16.dp)) {
                Text(
                    izvor.naziv,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    izvor.opis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

/**
 * Red s ikonom upitnika; klik otvara prozor s uputama za slikanje. Koristi se na početnom ekranu i na
 * ekranu kad rezultat nije dovoljno siguran.
 *
 * @param naslov tekst u redu (npr. „Upute slikanja” ili „Pokušajte ponovno”)
 * @param uvod rečenica iznad uputa u prozoru (null = bez uvoda)
 */
@Composable
internal fun UputaZaSlikanje(naslov: String = "Upute slikanja", uvod: String? = null) {
    /** Je li otvoren prozor s uputama. */
    var prikazi by remember { mutableStateOf(false) }

    OutlinedCard(
        onClick = { prikazi = true },
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_upute),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
            Text(
                naslov,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }

    if (prikazi) {
        AlertDialog(
            onDismissRequest = { prikazi = false },
            icon = { Icon(painterResource(R.drawable.ic_upute), contentDescription = null) },
            title = { Text("Upute slikanja") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    uvod?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
                    listOf(
                        "Kamera blizu daske (10–20 cm), mobitel paralelno s površinom.",
                        "Na slici smije biti samo drvo – bez pozadine, ruku i rubova daske.",
                        "Ravnomjerno dnevno svjetlo, bez sjene. U mraku kamera sama uključi bljeskalicu.",
                        "Slika mora biti oštra – držite mobitel mirno.",
                    ).forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium) }
                }
            },
            confirmButton = { TextButton(onClick = { prikazi = false }) { Text("U redu") } },
        )
    }
}

/** Pregled početnog ekrana u Android Studiju s jednim primjerom izvora. */
@Preview(showBackground = true, heightDp = 800)
@Composable
private fun PocetniEkranPreview() {
    /** Izmišljeni izvor slike, samo za pregled. */
    val primjer = object : IzvorSlike_strgy_strgy {
        /** ID primjera. */
        override val id = "primjer"
        /** Naziv na gumbu. */
        override val naziv = "Fotografiraj kamerom"
        /** Opis ispod naziva. */
        override val opis = "Otvori kameru i slikaj dasku izbliza"
        /** Ikona gumba. */
        override val ikona = R.drawable.ic_kamera
        /** Ne koristi se u pregledu. */
        override val tekstPonovno = ""
        /** Primjer ne traži dozvole. */
        override val dozvole = emptyList<String>()
        /** Ne koristi se u pregledu. */
        override val objasnjenjeDozvole = ""
        /** Pristup je uvijek dopušten. */
        override fun imaPristup(context: Context) = true
        /** Primjer nema vlastito sučelje. */
        @Composable
        override fun Sadrzaj(onSlika: (Uri) -> Unit, onOdustani: () -> Unit, ponovnoTraziDozvolu: () -> Unit) {}
    }
    SmartWoodRecognitionTheme(dynamicColor = false) {
        Surface { PocetniEkran(listOf(primjer), onOdabir = {}) }
    }
}
