package hr.foi.smartwoodrecognition.ui.ekrani

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hr.foi.smartwoodrecognition.slika.ucitajZaPrikaz
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Oblik okvira oko slike. */
private val OKVIR_SLIKE = RoundedCornerShape(16.dp)

/**
 * Pozadina ekrana: blagi prijelaz iz svijetle podloge u boju bukve (prati svijetlu i tamnu temu).
 *
 * @return okomiti prijelaz boja
 */
@Composable
internal fun pozadinaEkrana(): Brush = Brush.verticalGradient(
    listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.secondaryContainer),
)

/**
 * Okvir oko slike: sjena, smeđi obrub i svijetli razmak do slike (isti na svim ekranima).
 *
 * @return modifier s dodanim okvirom
 */
@Composable
internal fun Modifier.okvirSlike(): Modifier = this
    .shadow(6.dp, OKVIR_SLIKE)
    .background(MaterialTheme.colorScheme.surface, OKVIR_SLIKE)
    .border(4.dp, MaterialTheme.colorScheme.primary, OKVIR_SLIKE)
    .padding(4.dp)
    .clip(RoundedCornerShape(12.dp))

/**
 * Prikaz odabrane/uslikane slike: korisnik je potvrđuje ili bira ponovno.
 *
 * @param uri slika koja se potvrđuje
 * @param tekstPonovno tekst gumba za ponovni odabir
 * @param onPotvrdi klik na „Potvrdi”
 * @param onPonovno klik na gumb za ponovni odabir
 */
@Composable
fun PotvrdaSlikeEkran(
    uri: Uri,
    tekstPonovno: String,
    onPotvrdi: () -> Unit,
    onPonovno: () -> Unit,
) {
    /** Trenutni Android context. */
    val context = LocalContext.current
    /** Slika učitana u pozadini (null = učitavanje traje). */
    val slika by produceState<Result<ImageBitmap?>?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { ucitajZaPrikaz(context, uri) } }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(pozadinaEkrana())
            .safeDrawingPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Jeste li sigurni?", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Ova slika bit će korištena za prepoznavanje vrste drva.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            /** Ishod učitavanja u ovom trenutku. */
            val rezultat = slika
            /** Učitana slika (null ako se učitava ili nije uspjelo). */
            val bitmap = rezultat?.getOrNull()
            when {
                rezultat == null -> CircularProgressIndicator()
                bitmap == null -> Text(
                    "Sliku nije moguće učitati.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                else -> Image(
                    bitmap = bitmap,
                    contentDescription = "Odabrana slika",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.okvirSlike(),
                )
            }
        }

        ProvjeraSlike()

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = onPonovno,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
            ) { Text(tekstPonovno, style = MaterialTheme.typography.titleMedium) }
            Button(
                onClick = onPotvrdi,
                enabled = slika?.getOrNull() != null,
                modifier = Modifier.weight(1f),
            ) { Text("Potvrdi", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** Popis provjera prije potvrde slike (slično uputama slikanja na početnom ekranu). */
@Composable
private fun ProvjeraSlike() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "Provjerite da vaša slika:",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            listOf(
                "je oštra, a ne mutna",
                "sadrži samo drvo – bez pozadine, ruku i rubova daske",
                "ima dovoljno ravnomjernog svjetla, bez sjena",
                "prikazuje dasku izbliza (10–20 cm)",
            ).forEach { Text("•  $it", style = MaterialTheme.typography.bodyLarge) }
        }
    }
}
