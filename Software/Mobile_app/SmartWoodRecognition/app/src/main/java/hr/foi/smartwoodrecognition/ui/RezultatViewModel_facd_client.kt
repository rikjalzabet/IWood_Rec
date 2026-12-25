package hr.foi.smartwoodrecognition.ui

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import hr.foi.smartwoodrecognition.ml.ModelDrvaSingl
import hr.foi.smartwoodrecognition.ml.ObradaSlike_facd_subsys
import hr.foi.smartwoodrecognition.ml.PrepoznajDrvo_facd_facd
import hr.foi.smartwoodrecognition.ml.RezultatPrepoznavanja
import hr.foi.smartwoodrecognition.podaci.DrvaRepozitorij_facd_subsys
import hr.foi.smartwoodrecognition.slika.ucitajZaPrikaz
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Stanje ekrana rezultata (MVVM: ekran samo prikazuje ovo stanje). */
sealed interface StanjeRezultata {
    /** Prepoznavanje je u tijeku. */
    data object Obrada : StanjeRezultata

    /** Prepoznavanje je završeno. */
    data class Gotovo(
        /** Rezultat prepoznavanja. */
        val rezultat: RezultatPrepoznavanja,
        /** Korisnikova slika za prikaz (null ako se ne može učitati). */
        val uslikana: ImageBitmap?,
        /** Referentna slika prikazane vrste (null ako vrsta nije određena ili slike nema). */
        val referentna: ImageBitmap?,
    ) : StanjeRezultata

    /**
     * Prepoznavanje nije uspjelo.
     *
     * @property poruka tekst greške za korisnika
     */
    data class Greska(val poruka: String) : StanjeRezultata
}

/**
 * Uloge u uzorcima: FACADE – Client (zove samo Facade; model dobije preko ModelDrvaSingl i preda ga
 * Facadeu). Literatura: Gamma, Helm, Johnson, Vlissides: Design Patterns (GoF), 1994;
 * refactoring.guru.
 *
 * Arhitektura (modularnost, nije uzorak dizajna): MVVM – ovo je ViewModel, View je RezultatEkran.
 * Literatura: J. Gossman, Microsoft, 2005; Android Developers: Guide to app architecture.
 *
 * Pokrene prepoznavanje jednom, odmah pri stvaranju (preživi rotaciju), i drži rezultat.
 *
 * @param app aplikacija, za pristup datotekama i slici
 * @property uri slika koja se prepoznaje
 */
class RezultatViewModel_facd_client(app: Application, private val uri: Uri) : AndroidViewModel(app) {

    /** Promjenjivo stanje, dostupno samo unutar ViewModela. */
    private val _stanje = MutableStateFlow<StanjeRezultata>(StanjeRezultata.Obrada)
    /** Stanje koje ekran prati (samo za čitanje). */
    val stanje: StateFlow<StanjeRezultata> = _stanje.asStateFlow()

    init {
        viewModelScope.launch {
            _stanje.value = withContext(Dispatchers.Default) { obradi() }
        }
    }

    /**
     * Prepozna drvo i pripremi slike za prikaz. Zove se izvan UI dretve.
     *
     * @return gotov rezultat ili greška s porukom za korisnika
     */
    private fun obradi(): StanjeRezultata {
        /** Context aplikacije. */
        val context = getApplication<Application>()
        return try {
            /** Podaci o vrstama drva. */
            val repozitorij = DrvaRepozitorij_facd_subsys(context.assets)
            /** Facade koji provodi cijelo prepoznavanje. */
            val prepoznaj = PrepoznajDrvo_facd_facd(ModelDrvaSingl.dohvati(context), repozitorij)
            /** Rezultat prepoznavanja slike. */
            val rezultat = prepoznaj.prepoznaj(context.contentResolver, uri)
            /** Referentna slika prepoznate vrste (null ako vrsta nije određena ili slike nema). */
            val referentna = (rezultat as? RezultatPrepoznavanja.Prepoznato)?.let { repozitorij.referentnaSlika(it.info) }
            StanjeRezultata.Gotovo(rezultat, ucitajZaPrikaz(context, uri, 1200), referentna)
        } catch (e: ObradaSlike_facd_subsys.SlikaPremalaException) {
            StanjeRezultata.Greska(
                "Slika je premala (${e.sirina} × ${e.visina} px). Potrebno je barem " +
                    "${ObradaSlike_facd_subsys.VELICINA} × ${ObradaSlike_facd_subsys.VELICINA} piksela – slikajte u punoj rezoluciji."
            )
        } catch (e: Exception) {
            StanjeRezultata.Greska("Prepoznavanje nije uspjelo: ${e.message ?: e.javaClass.simpleName}")
        }
    }
}
