package hr.foi.smartwoodrecognition.ui.ekrani

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import hr.foi.smartwoodrecognition.R
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import hr.foi.smartwoodrecognition.ml.Odluka
import hr.foi.smartwoodrecognition.ml.OdlukaOVrsti_facd_subsys
import hr.foi.smartwoodrecognition.ml.ProcjenaVrste
import hr.foi.smartwoodrecognition.ml.RezultatPrepoznavanja
import hr.foi.smartwoodrecognition.ui.RezultatViewModel_facd_client
import hr.foi.smartwoodrecognition.ui.StanjeRezultata

/** Upozorenje da je rezultat samo procjena modela. */
private const val UPOZORENJE = "Model može pogriješiti – rezultat je procjena, a ne sigurna tvrdnja."

/**
 * Ekran nakon potvrde slike: obrada → vrsta drva s postotkom, ili poruka o nesigurnosti.
 *
 * @param uri potvrđena slika
 * @param imenaVrsta pretvara ključ vrste u ime za prikaz
 * @param onNovaSlika klik na „Nova slika”
 */
@Composable
fun RezultatEkran(
    uri: Uri,
    imenaVrsta: (String) -> String,
    onNovaSlika: () -> Unit,
) {
    /** ViewModel koji provodi prepoznavanje; po jedan za svaku sliku. */
    val vm: RezultatViewModel_facd_client = viewModel(key = "rezultat_$uri") {
        RezultatViewModel_facd_client(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application, uri)
    }
    /** Trenutno stanje prepoznavanja. */
    val stanje by vm.stanje.collectAsStateWithLifecycle()

    when (val s = stanje) {
        StanjeRezultata.Obrada -> Obrada()
        is StanjeRezultata.Greska -> Poruka(
            naslov = "Greška",
            tekst = s.poruka,
            slika = null,
            onNovaSlika = onNovaSlika,
        )
        is StanjeRezultata.Gotovo -> when (val r = s.rezultat) {
            is RezultatPrepoznavanja.Prepoznato -> DetaljiDrvaEkran(
                info = r.info,
                referentnaSlika = s.referentna,
                modifier = Modifier.safeDrawingPadding(),
                zaglavlje = { ProcjenaKartica(r.odluka, imenaVrsta, vasaSlika = s.uslikana, brojIsjecaka = r.brojIsjecaka) },
                podnozje = {
                    Button(onClick = onNovaSlika, modifier = Modifier.fillMaxWidth()) { Text("Nova slika") }
                },
            )
            is RezultatPrepoznavanja.Nesigurno -> NesigurnoEkran(
                najbolja = r.odluka.najbolja.vjerojatnost,
                slika = s.uslikana,
                onNovaSlika = onNovaSlika,
            )
        }
    }
}

/** Prikaz dok prepoznavanje traje. */
@Composable
private fun Obrada() {
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text("Prepoznajem drvo…", style = MaterialTheme.typography.titleMedium)
        Text(
            "Slika se reže na isječke 500 × 500 i šalje modelu.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Postotak za prikazanu vrstu + upozorenje; kod izjednačenja popis vrsta i napomena o nasumičnom
 * odabiru.
 *
 * Pozadina kartice je slika koju je korisnik uslikao/odabrao; preko nje je prijelaz boje: lijevo,
 * ispod teksta, sloj je gotovo neproziran, a desno se vidi uzorak slike.
 *
 * Info ikona u gornjem desnom kutu otvara sve procjene modela; ima podlogu, da se vidi na svakoj
 * slici.
 *
 * @param odluka odluka s određenom vrstom
 * @param imenaVrsta pretvara ključ vrste u ime za prikaz
 * @param vasaSlika korisnikova slika (null = jednobojna pozadina)
 * @param brojIsjecaka koliko je isječaka išlo u model
 */
@Composable
private fun ProcjenaKartica(
    odluka: Odluka.Odredena,
    imenaVrsta: (String) -> String,
    vasaSlika: ImageBitmap?,
    brojIsjecaka: Int,
) {
    /** Je li otvoren prozor sa svim procjenama. */
    var prikaziSve by remember { mutableStateOf(false) }
    /** Broj decimala u prikazu postotka. */
    val decimale = OdlukaOVrsti_facd_subsys.decimaleZaPrikaz(odluka.sve)
    /** Prosječna boja korisnikove slike (null ako slike nema). */
    val bojaSlike = remember(vasaSlika) { vasaSlika?.let(::prosjecnaBoja) }
    /**
     * Boje prema svjetlini slike: tamna slika → tamni sloj + bijeli tekst, svijetla slika → svijetli
     * sloj + tamni tekst (bira se kombinacija s većim kontrastom).
     */
    val boje = remember(bojaSlike) { bojeZaPodlogu(bojaSlike) }
    /** Boja sloja preko slike. */
    val podloga = boje?.podloga ?: MaterialTheme.colorScheme.primary
    /** Boja teksta na kartici; unatoč nazivu, na svijetloj slici je tamna. */
    val bijela = boje?.tekst ?: MaterialTheme.colorScheme.onPrimary

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        Box(Modifier.heightIn(min = 220.dp)) {
            if (vasaSlika != null) {
                Image(
                    bitmap = vasaSlika,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        if (vasaSlika != null) {
                            Brush.horizontalGradient(
                                0f to podloga.copy(alpha = ALFA_ISPOD_TEKSTA),
                                0.65f to podloga.copy(alpha = 0.7f),
                                1f to podloga.copy(alpha = 0.25f),
                            )
                        } else {
                            Brush.horizontalGradient(listOf(podloga, podloga))
                        },
                    ),
            )
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "MODEL PROCJENJUJE VAŠU SLIKU",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = bijela.copy(alpha = 0.85f),
                    modifier = Modifier.padding(end = 40.dp),
                )
                Text(
                    OdlukaOVrsti_facd_subsys.uPostotak(odluka.odabrana.vjerojatnost, decimale),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = bijela,
                )
                Text(
                    imenaVrsta(odluka.odabrana.kljuc),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = bijela,
                )
                if (odluka.nasumicnoOdabrana) {
                    Text(
                        "⚠ Više vrsta drva dobilo je isti, najveći postotak " +
                            "(${OdlukaOVrsti_facd_subsys.uPostotak(odluka.odabrana.vjerojatnost, 2)}): " +
                            odluka.izjednacene.joinToString(", ") { imenaVrsta(it.kljuc) } + ".\n" +
                            "Za prikaz je nasumično odabrana vrsta ${imenaVrsta(odluka.odabrana.kljuc)} " +
                            "zbog istog postotka više vrsta.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = bijela,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = bijela.copy(alpha = 0.35f))
                Text(
                    UPOZORENJE,
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = bijela.copy(alpha = 0.9f),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(podloga.copy(alpha = 0.75f))
                    .clickable(onClickLabel = "Prikaži sve procjene modela") { prikaziSve = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_info),
                    contentDescription = "Sve procjene modela",
                    tint = bijela,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }

    if (prikaziSve) {
        AlertDialog(
            onDismissRequest = { prikaziSve = false },
            icon = { Icon(painterResource(R.drawable.ic_info), contentDescription = null) },
            title = { Text("Sve procjene modela") },
            text = { SveProcjene(odluka, imenaVrsta, brojIsjecaka) },
            confirmButton = { TextButton(onClick = { prikaziSve = false }) { Text("U redu") } },
        )
    }
}

/**
 * Prosječna boja lijevih 60 % slike (tamo je tekst); dio se smanji na 1 × 1 piksel.
 *
 * @param slika slika čija se boja računa
 * @return prosječna boja ili null ako računanje ne uspije
 */
private fun prosjecnaBoja(slika: ImageBitmap): Color? = runCatching {
    /** Android bitmapa zadane slike. */
    val izvor = slika.asAndroidBitmap()
    /**
     * Bitmapa čiji se pikseli mogu čitati. Slika s ImageDecodera je HARDWARE bitmapa, pa za čitanje
     * piksela treba obična kopija.
     */
    val b = if (izvor.config == android.graphics.Bitmap.Config.HARDWARE) {
        izvor.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
    } else {
        izvor
    }
    /** Lijevih 60 % slike. */
    val lijevo = android.graphics.Bitmap.createBitmap(b, 0, 0, (b.width * 0.6f).toInt().coerceAtLeast(1), b.height)
    /** Lijevi dio smanjen na jedan piksel. */
    val jedan = android.graphics.Bitmap.createScaledBitmap(lijevo, 1, 1, true)
    Color(jedan.getPixel(0, 0))
}.getOrNull()

/** Neprozirnost sloja ispod teksta (lijevi dio kartice). */
private const val ALFA_ISPOD_TEKSTA = 0.88f

/** Tamni tekst za svijetle slike (tamno smeđa). */
private val TAMNI_TEKST = Color(0xFF2B1D10)

/**
 * Par boja za karticu s procjenom.
 *
 * @property podloga boja sloja preko slike
 * @property tekst boja teksta na tom sloju
 */
private class BojeKartice(val podloga: Color, val tekst: Color)

/**
 * Bira sloj i boju teksta s većim kontrastom (WCAG omjer) za danu prosječnu boju slike: tamni sloj +
 * bijeli tekst ili svijetli sloj + tamni tekst.
 *
 * @param prosjek prosječna boja slike
 * @return boje kartice ili null ako prosječna boja nije poznata
 */
private fun bojeZaPodlogu(prosjek: Color?): BojeKartice? {
    if (prosjek == null) return null
    /** Boja slike potamnjena za 50 %. */
    val tamnaPodloga = lerp(prosjek, Color.Black, 0.5f)
    /** Boja slike posvijetljena za 60 %. */
    val svijetlaPodloga = lerp(prosjek, Color.White, 0.6f)
    /** Stvarna boja ispod teksta kad je tamni sloj (88 %) preko slike. */
    val ispodTamnog = lerp(prosjek, tamnaPodloga, ALFA_ISPOD_TEKSTA)
    /** Stvarna boja ispod teksta kad je svijetli sloj (88 %) preko slike. */
    val ispodSvijetlog = lerp(prosjek, svijetlaPodloga, ALFA_ISPOD_TEKSTA)
    return if (kontrast(TAMNI_TEKST, ispodSvijetlog) > kontrast(Color.White, ispodTamnog)) {
        BojeKartice(svijetlaPodloga, TAMNI_TEKST)
    } else {
        BojeKartice(tamnaPodloga, Color.White)
    }
}

/**
 * Omjer kontrasta dviju boja (1 = isto, 21 = crno/bijelo).
 *
 * @param a prva boja
 * @param b druga boja
 * @return omjer kontrasta prema WCAG-u
 */
private fun kontrast(a: Color, b: Color): Float {
    /** Relativna svjetlina prve boje. */
    val la = a.luminance()
    /** Relativna svjetlina druge boje. */
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/**
 * Popis svih vrsta s postotkom (od najveće), za prozor „Sve procjene modela”. Duljina trake uz svaku
 * vrstu odgovara postotku, a najvjerojatnija vrsta ima jaču boju.
 *
 * @param odluka odluka sa svim procjenama
 * @param imenaVrsta pretvara ključ vrste u ime za prikaz
 * @param brojIsjecaka koliko je isječaka išlo u model
 */
@Composable
private fun SveProcjene(odluka: Odluka, imenaVrsta: (String) -> String, brojIsjecaka: Int) {
    /** Broj decimala u prikazu postotka. */
    val decimale = OdlukaOVrsti_facd_subsys.decimaleZaPrikaz(odluka.sve)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        odluka.sve.forEachIndexed { i, p: ProcjenaVrste ->
            /** Je li ovo najvjerojatnija vrsta. */
            val prva = i == 0
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        imenaVrsta(p.kljuc),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (prva) FontWeight.Bold else FontWeight.Normal,
                    )
                    Text(
                        OdlukaOVrsti_facd_subsys.uPostotak(p.vjerojatnost, decimale),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (prva) FontWeight.Bold else FontWeight.Normal,
                    )
                }
                LinearProgressIndicator(
                    progress = { p.vjerojatnost.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (prva) 10.dp else 8.dp),
                    color = if (prva) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
        Text(
            "Prosjek ${isjecakaTekst(brojIsjecaka)} 500 × 500 iz sredine slike.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/**
 * Ekran s porukom (npr. greška) i gumbom „Nova slika”.
 *
 * @param naslov naslov poruke
 * @param tekst tekst poruke
 * @param slika korisnikova slika (null = bez slike)
 * @param onNovaSlika klik na „Nova slika”
 */
@Composable
private fun Poruka(
    naslov: String,
    tekst: String,
    slika: androidx.compose.ui.graphics.ImageBitmap?,
    onNovaSlika: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        slika?.let {
            Image(
                it,
                contentDescription = "Vaša slika",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(200.dp)
                    .clip(RoundedCornerShape(16.dp)),
            )
        }
        Text(naslov, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            tekst,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onNovaSlika, modifier = Modifier.fillMaxWidth()) { Text("Nova slika") }
    }
}

/**
 * Ekran kad je najveća procjena ispod praga (50 %): slika, rezultat, upute i napomena.
 *
 * Upute se otvaraju klikom (kao „Upute slikanja” na početnom ekranu), da sve stane na ekran; pomicanje
 * ostaje samo kao rezerva za vrlo male ekrane.
 *
 * @param najbolja najveća vjerojatnost koju je model dao (0–1)
 * @param slika korisnikova slika (null = bez slike)
 * @param onNovaSlika klik na „Nova slika”
 */
@Composable
private fun NesigurnoEkran(
    najbolja: Float,
    slika: androidx.compose.ui.graphics.ImageBitmap?,
    onNovaSlika: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(pozadinaEkrana())
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        slika?.let {
            Image(
                it,
                contentDescription = "Vaša slika",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(170.dp)
                    .okvirSlike(),
            )
        }
        Text(
            "Ne možemo s dovoljnom sigurnošću odrediti koje je ovo drvo",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )

        OdjeljakNesigurno("Rezultat procjene", istaknuto = true) {
            Text(
                "Najveća procjena modela je ${OdlukaOVrsti_facd_subsys.uPostotak(najbolja)}, a za prikaz vrste " +
                    "potrebno je barem ${OdlukaOVrsti_facd_subsys.uPostotak(OdlukaOVrsti_facd_subsys.PRAG, 0)}.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }

        UputaZaSlikanje(
            naslov = "Pokušajte ponovno",
            uvod = "Uslikajte dasku ponovno i pazite na sljedeće:",
        )

        OdjeljakNesigurno("Napomena") {
            Text(
                UPOZORENJE,
                style = MaterialTheme.typography.bodyLarge,
                fontStyle = FontStyle.Italic,
            )
        }

        Button(onClick = onNovaSlika, modifier = Modifier.fillMaxWidth()) {
            Text("Nova slika", style = MaterialTheme.typography.titleMedium)
        }
    }
}

/**
 * Kartica jednog odjeljka na ekranu nesigurnog rezultata.
 *
 * @param naslov naslov kartice (ispiše se velikim slovima)
 * @param istaknuto true = obojena podloga (za rezultat), inače svijetla s rubom
 * @param sadrzaj sadržaj ispod naslova
 */
@Composable
private fun OdjeljakNesigurno(
    naslov: String,
    istaknuto: Boolean = false,
    sadrzaj: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (istaknuto) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                naslov.uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (istaknuto) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
            )
            sadrzaj()
        }
    }
}

/**
 * Hrvatska množina: 1 isječka, 2–4 isječka, 5+ isječaka („prosjek … isječaka”).
 *
 * @param n broj isječaka
 * @return broj s ispravnim oblikom riječi
 */
private fun isjecakaTekst(n: Int): String = when {
    n % 10 in 1..4 && n % 100 !in 11..14 -> "$n isječka"
    else -> "$n isječaka"
}
