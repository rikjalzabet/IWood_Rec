package hr.foi.smartwoodrecognition.ui.ekrani

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import hr.foi.smartwoodrecognition.podaci.InfoDrva
import hr.foi.smartwoodrecognition.podaci.SvojstvaDrva
import hr.foi.smartwoodrecognition.podaci.TehnoloskaSvojstva
import hr.foi.smartwoodrecognition.ui.theme.SmartWoodRecognitionTheme

/**
 * Ekran s podacima o jednoj vrsti drva. Prvo je bijela kartica sa smeđom trakom (nazivi lijevo,
 * referentna slika desno), a zatim informacije po karticama (tabovima). Cijeli sadržaj se pomiče prema
 * dolje.
 *
 * @param info podaci o vrsti
 * @param referentnaSlika hardkodirana slika vrste (null = još nije dodana)
 * @param modifier veličina i položaj ekrana
 * @param zaglavlje sadržaj iznad imena (npr. postotak sigurnosti modela)
 * @param podnozje sadržaj na dnu (npr. gumbi)
 */
@Composable
fun DetaljiDrvaEkran(
    info: InfoDrva,
    referentnaSlika: ImageBitmap?,
    modifier: Modifier = Modifier,
    zaglavlje: @Composable ColumnScope.() -> Unit = {},
    podnozje: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        zaglavlje()

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        ) {
            Row(Modifier.height(IntrinsicSize.Min)) {
                Box(
                    Modifier
                        .width(6.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
                )
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Nazivi: ") }
                            append((listOf(info.ime) + info.drugaImena).filter { it.isNotBlank() }.joinToString(", "))
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    OkvirSlike(
                        slika = referentnaSlika,
                        natpis = "Referentna slika",
                        tekstBezSlike = "Slika još nije dodana",
                        modifier = Modifier.width(140.dp),
                    )
                }
            }
        }

        InformacijeUKarticama(info)

        podnozje()
    }
}

/**
 * Kvadratni okvir sa slikom obrezanom da ga ispuni (ContentScale.Crop) i natpisom ispod. Dodir otvara
 * uvećanu sliku u prozoru (isti tip prozora kao „Upute slikanja”).
 *
 * @param slika slika za prikaz (null = prikaže se [tekstBezSlike])
 * @param natpis tekst ispod slike i naslov prozora
 * @param tekstBezSlike tekst u okviru kad slike nema
 * @param modifier veličina i položaj okvira
 */
@Composable
private fun OkvirSlike(
    slika: ImageBitmap?,
    natpis: String,
    tekstBezSlike: String,
    modifier: Modifier = Modifier,
) {
    /** Je li otvoren prozor s uvećanom slikom. */
    var uvecano by remember { mutableStateOf(false) }

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(enabled = slika != null, onClickLabel = "Prikaži veću sliku") { uvecano = true },
            contentAlignment = Alignment.Center,
        ) {
            if (slika != null) {
                Image(
                    bitmap = slika,
                    contentDescription = natpis,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = tekstBezSlike,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(8.dp),
                )
            }
        }
        Text(
            text = natpis,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (slika != null) {
            Text(
                text = "Dodirnite za uvećanje",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (uvecano && slika != null) {
        AlertDialog(
            onDismissRequest = { uvecano = false },
            title = { Text(natpis) },
            text = {
                Image(
                    bitmap = slika,
                    contentDescription = natpis,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp)),
                )
            },
            confirmButton = { TextButton(onClick = { uvecano = false }) { Text("Zatvori") } },
        )
    }
}

/** Naziv kartice koja prikazuje sve odjeljke. */
private const val SVE = "Sve"
/** Naziv kartice s općenitim podacima (zadano odabrana). */
private const val OPCENITO = "Općenito"
/** Naziv kartice s obilježjima i svojstvima drva. */
private const val DRVO = "Drvo"
/** Naziv kartice s tehnološkim svojstvima. */
private const val TEHNOLOGIJA = "Tehnološka svojstva"
/** Naziv kartice s autorima i literaturom. */
private const val IZVOR = "Izvor"

/**
 * Red kartica (Sve, Općenito, Drvo, Tehnološka svojstva, Izvor) koji se pomiče lijevo-desno, a ispod
 * sadržaj odabrane kartice. Zadano je odabrana „Općenito”. Kartica bez ijednog popunjenog podatka se
 * ne prikazuje.
 *
 * @param info podaci o vrsti
 */
@Composable
private fun InformacijeUKarticama(info: InfoDrva) {
    /** Podnaslovi i tekstovi kartice „Općenito”. */
    val opcenito = listOf(
        "Područje rasprostranjenosti" to info.rasprostranjenost,
        "Stablo" to info.stablo,
    )
    /** Podnaslovi i tekstovi kartice „Drvo”. */
    val drvo = listOf(
        "Makroskopska obilježja" to info.drvo.makroskopskaObiljezja,
        "Mikroskopska obilježja" to info.drvo.mikroskopskaObiljezja,
        "Fizička svojstva" to info.drvo.fizickaSvojstva,
        "Mehanička svojstva" to info.drvo.mehanickaSvojstva,
    )
    /** Tehnološka svojstva vrste. */
    val t = info.tehnoloskaSvojstva
    /** Podnaslovi i tekstovi kartice „Tehnološka svojstva”. */
    val tehnologija = listOf(
        "Obradivost" to t.obradivost,
        "Sušenje" to t.susenje,
        "Trajnost" to t.trajnost,
        "Uporaba" to t.uporaba,
        "Sirovina" to t.sirovina,
        "Napomena" to t.napomena,
    )
    /** Podnaslovi i tekstovi kartice „Izvor”. */
    val izvor = listOf(
        "Autori" to info.autori,
        "Literatura" to info.izvor,
    )
    /**
     * Ima li barem jedna stavka popunjen tekst.
     *
     * @param stavke parovi podnaslov – tekst
     * @return true ako postoji tekst za prikaz
     */
    fun imaTeksta(stavke: List<Pair<String, String>>) = stavke.any { it.second.isNotBlank() }

    /** Nazivi kartica koje imaju što prikazati. */
    val popunjene = listOf(OPCENITO to opcenito, DRVO to drvo, TEHNOLOGIJA to tehnologija, IZVOR to izvor)
        .filter { imaTeksta(it.second) }
        .map { it.first }
    if (popunjene.isEmpty()) return
    /** Sve kartice u redu: „Sve” i popunjene. */
    val kartice = listOf(SVE) + popunjene

    /** Kartica koju je korisnik odabrao; čuva se i kod rotacije. */
    var odabrana by rememberSaveable(info.kljuc) { mutableStateOf(OPCENITO) }
    /** Kartica koja se prikazuje (prva popunjena ako odabrana ne postoji). */
    val aktivna = if (odabrana in kartice) odabrana else popunjene.first()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        kartice.forEach { naziv ->
            FilterChip(
                selected = naziv == aktivna,
                onClick = { odabrana = naziv },
                label = { Text(naziv, style = MaterialTheme.typography.titleSmall) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        }
    }

    /** Prikazuju li se svi odjeljci. */
    val sve = aktivna == SVE
    if (sve || aktivna == OPCENITO) {
        opcenito.filter { it.second.isNotBlank() }.forEach { (naslov, tekst) ->
            KarticaOdjeljka(naslov) { Tekst(tekst) }
        }
    }
    if (sve || aktivna == DRVO) OdjeljakSPododjeljcima(DRVO, drvo)
    if (sve || aktivna == TEHNOLOGIJA) OdjeljakSPododjeljcima(TEHNOLOGIJA, tehnologija)
    if (sve || aktivna == IZVOR) OdjeljakSPododjeljcima(IZVOR, izvor)
}

/**
 * Kartica s naslovom i proizvoljnim sadržajem.
 *
 * @param naslov naslov kartice (ispiše se velikim slovima)
 * @param sadrzaj sadržaj ispod naslova
 */
@Composable
private fun KarticaOdjeljka(naslov: String, sadrzaj: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = naslov.uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            sadrzaj()
        }
    }
}

/**
 * Kartica s pododjeljcima; prazni pododjeljci se preskaču, a ako su svi prazni, kartica se ne
 * prikazuje.
 *
 * @param naslov naslov kartice
 * @param stavke parovi podnaslov – tekst
 */
@Composable
private fun OdjeljakSPododjeljcima(naslov: String, stavke: List<Pair<String, String>>) {
    /** Stavke koje imaju tekst. */
    val popunjeno = stavke.filter { (_, tekst) -> tekst.isNotBlank() }
    if (popunjeno.isEmpty()) return
    KarticaOdjeljka(naslov) { Pododjeljci(popunjeno) }
}

/**
 * Podnaslov + tekst za svaki par, s crtom između.
 *
 * @param stavke parovi podnaslov – tekst
 */
@Composable
private fun Pododjeljci(stavke: List<Pair<String, String>>) {
    stavke.forEachIndexed { i, (podnaslov, tekst) ->
        if (i > 0) HorizontalDivider()
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = podnaslov,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Tekst(tekst)
        }
    }
}

/**
 * Običan tekst odjeljka.
 *
 * @param tekst tekst za prikaz
 */
@Composable
private fun Tekst(tekst: String) {
    Text(text = tekst, style = MaterialTheme.typography.bodyMedium)
}

/** Pregled ekrana u Android Studiju s izmišljenim podacima. */
@Preview(name = "Primjer napisan u kodu", showBackground = true, heightDp = 1400)
@Composable
private fun DetaljiDrvaEkranPreview() {
    SmartWoodRecognitionTheme(dynamicColor = false) {
        Surface {
            DetaljiDrvaEkran(
                info = InfoDrva(
                    kljuc = "primjer",
                    slika = "",
                    ime = "Primjer drva",
                    drugaImena = listOf("Drugo ime", "Lignum exemplum"),
                    rasprostranjenost = "Izmišljeni opis rasprostranjenosti.",
                    stablo = "Izmišljeni opis stabla.",
                    drvo = SvojstvaDrva(
                        makroskopskaObiljezja = "Svijetlo drvo.",
                        mikroskopskaObiljezja = "",
                        fizickaSvojstva = "Gustoća oko 0,7 g/cm³.",
                        mehanickaSvojstva = "",
                    ),
                    tehnoloskaSvojstva = TehnoloskaSvojstva(
                        obradivost = "Dobro se obrađuje.",
                        susenje = "",
                        trajnost = "",
                        uporaba = "Namještaj.",
                        sirovina = "",
                        napomena = "",
                    ),
                ),
                referentnaSlika = null,
            )
        }
    }
}
