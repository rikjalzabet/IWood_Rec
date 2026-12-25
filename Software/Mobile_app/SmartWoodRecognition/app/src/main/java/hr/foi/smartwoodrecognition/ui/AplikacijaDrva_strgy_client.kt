package hr.foi.smartwoodrecognition.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import hr.foi.smartwoodrecognition.podaci.DrvaRepozitorij_facd_subsys
import hr.foi.smartwoodrecognition.slika.IzvoriSlika
import hr.foi.smartwoodrecognition.ui.dozvole.ProvjeraDozvoleAplikacije_strgy_context
import hr.foi.smartwoodrecognition.ui.ekrani.PocetniEkran
import hr.foi.smartwoodrecognition.ui.ekrani.PotvrdaSlikeEkran
import hr.foi.smartwoodrecognition.ui.ekrani.RezultatEkran

/** Ekrani aplikacije (jednostavna navigacija stanjem, bez dodatne biblioteke). */
sealed interface Ekran {
    /** Početni ekran s izborom izvora slike. */
    data object Pocetni : Ekran
    /**
     * Ekran izvora slike (kamera, galerija …).
     *
     * @property izvorId ID odabranog izvora
     */
    data class Izvor(val izvorId: String) : Ekran
    /**
     * Ekran na kojem korisnik potvrđuje sliku.
     *
     * @property izvorId ID izvora iz kojeg je slika
     * @property uri slika koja se potvrđuje
     */
    data class Potvrda(val izvorId: String, val uri: Uri) : Ekran
    /**
     * Ekran s rezultatom prepoznavanja.
     *
     * @property uri potvrđena slika
     */
    data class Rezultat(val uri: Uri) : Ekran
}

/** Sprema trenutni ekran kod rotacije / ponovnog stvaranja Activityja. */
private val EkranSaver = Saver<Ekran, List<String>>(
    save = { e ->
        when (e) {
            Ekran.Pocetni -> listOf("pocetni")
            is Ekran.Izvor -> listOf("izvor", e.izvorId)
            is Ekran.Potvrda -> listOf("potvrda", e.izvorId, e.uri.toString())
            is Ekran.Rezultat -> listOf("rezultat", e.uri.toString())
        }
    },
    restore = { p ->
        when (p[0]) {
            "izvor" -> Ekran.Izvor(p[1])
            "potvrda" -> Ekran.Potvrda(p[1], Uri.parse(p[2]))
            "rezultat" -> Ekran.Rezultat(Uri.parse(p[1]))
            else -> Ekran.Pocetni
        }
    },
)

/**
 * Uloga u uzorku STRATEGY: Client – odabere konkretnu strategiju (IzvoriSlika.poId) i preda je
 * Contextu [ProvjeraDozvoleAplikacije_strgy_context]. Literatura: Gamma, Helm, Johnson, Vlissides:
 * Design Patterns (GoF), 1994; refactoring.guru.
 *
 * Navigacija aplikacije: koji je ekran prikazan.
 */
@Composable
fun AplikacijaDrva_strgy_client() {
    /** Trenutni Android context. */
    val context = LocalContext.current
    /** Ekran koji je trenutno prikazan. */
    var ekran by rememberSaveable(stateSaver = EkranSaver) { mutableStateOf<Ekran>(Ekran.Pocetni) }
    /** Podaci o vrstama drva. */
    val repozitorij = remember { DrvaRepozitorij_facd_subsys(context.assets) }
    /** Pretvori ključ vrste u ime za prikaz (ako imena nema, ostaje ključ). */
    val imenaVrsta: (String) -> String = { kljuc -> repozitorij.zaKljuc(kljuc)?.ime ?: kljuc }

    /**
     * Odbaci sliku i vrati korisnika na izvor iz kojeg je došla.
     *
     * @param e ekran potvrde s odbačenom slikom
     */
    fun odbaciIVratiNaIzvor(e: Ekran.Potvrda) {
        IzvoriSlika.poId(e.izvorId)?.odbaci(context, e.uri)
        ekran = Ekran.Izvor(e.izvorId)
    }

    BackHandler(enabled = ekran != Ekran.Pocetni) {
        when (val e = ekran) {
            is Ekran.Potvrda -> odbaciIVratiNaIzvor(e)
            else -> ekran = Ekran.Pocetni
        }
    }

    when (val e = ekran) {
        Ekran.Pocetni -> PocetniEkran(IzvoriSlika.svi, onOdabir = { ekran = Ekran.Izvor(it.id) })

        is Ekran.Izvor -> {
            /** Odabrani izvor (null ako više nije na popisu). */
            val izvor = IzvoriSlika.poId(e.izvorId)
            if (izvor == null) {
                LaunchedEffect(e) { ekran = Ekran.Pocetni }
            } else {
                ProvjeraDozvoleAplikacije_strgy_context(izvor, onOdustani = { ekran = Ekran.Pocetni }) { ponovnoTrazi ->
                    izvor.Sadrzaj(
                        onSlika = { uri -> ekran = Ekran.Potvrda(izvor.id, uri) },
                        onOdustani = { ekran = Ekran.Pocetni },
                        ponovnoTraziDozvolu = ponovnoTrazi,
                    )
                }
            }
        }

        is Ekran.Potvrda -> PotvrdaSlikeEkran(
            uri = e.uri,
            tekstPonovno = IzvoriSlika.poId(e.izvorId)?.tekstPonovno ?: "Natrag",
            onPotvrdi = { ekran = Ekran.Rezultat(e.uri) },
            onPonovno = { odbaciIVratiNaIzvor(e) },
        )

        is Ekran.Rezultat -> RezultatEkran(
            uri = e.uri,
            imenaVrsta = imenaVrsta,
            onNovaSlika = { ekran = Ekran.Pocetni },
        )
    }
}
