package hr.foi.smartwoodrecognition.slika.galerija

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import hr.foi.smartwoodrecognition.R
import hr.foi.smartwoodrecognition.slika.IzvorSlike_strgy_strgy

/**
 * Uloga u uzorku STRATEGY: Concrete Strategy (sistemski birač). Literatura: Gamma, Helm, Johnson,
 * Vlissides: Design Patterns (GoF), 1994; refactoring.guru.
 *
 * Izvor slike: sistemski birač datoteka (ACTION_OPEN_DOCUMENT) – onaj s bočnim izbornikom (Slike,
 * Preuzimanja, Google Drive, druge aplikacije za pohranu …).
 *
 * Ne treba nikakvu dozvolu: korisnik sam odabere sliku, a aplikacija dobije pristup samo njoj.
 */
object GalerijaIzvor_strgy_concstrat : IzvorSlike_strgy_strgy {
    /** Jedinstveni ID izvora. */
    override val id = "galerija"
    /** Tekst gumba na početnom ekranu. */
    override val naziv = "Odaberi sliku"
    /** Kratki opis ispod naziva. */
    override val opis = "Odaberite sliku iz galerije"
    /** Ikona galerije. */
    override val ikona = R.drawable.ic_galerija
    /** Tekst gumba za odabir druge slike. */
    override val tekstPonovno = "Odaberi drugu"
    /** Prazno: birač ne treba dozvolu. */
    override val dozvole = emptyList<String>()
    /** Prazno jer se dozvola ne traži. */
    override val objasnjenjeDozvole = ""

    /**
     * Otvori sistemski birač slika; dok je otvoren, ispod se vidi indikator učitavanja.
     *
     * @param onSlika poziva se s URI-jem odabrane slike
     * @param onOdustani poziva se kad korisnik zatvori birač bez odabira
     * @param ponovnoTraziDozvolu ne koristi se kod birača
     */
    @Composable
    override fun Sadrzaj(onSlika: (Uri) -> Unit, onOdustani: () -> Unit, ponovnoTraziDozvolu: () -> Unit) {
        /** Je li birač već otvoren. Zbog rememberSaveable se kod rotacije ne otvara drugi put. */
        var otvoren by rememberSaveable { mutableStateOf(false) }
        /** Pokreće birač i obradi odabir (null = korisnik je odustao). */
        val birac = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) onSlika(uri) else onOdustani()
        }
        LaunchedEffect(Unit) {
            if (!otvoren) {
                otvoren = true
                birac.launch(arrayOf("image/*"))
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}
