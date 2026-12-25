package hr.foi.smartwoodrecognition.slika

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat

/**
 * Uloga u uzorku STRATEGY: Strategy (zajedničko sučelje izvora slike). Literatura: Gamma, Helm,
 * Johnson, Vlissides: Design Patterns (GoF), 1994; refactoring.guru.
 *
 * Izvor slike drva.
 *
 * Svaki način dobivanja slike (kamera, galerija, …) je zasebna implementacija ovog sučelja. Ostatak
 * aplikacije (početni ekran, dozvole, potvrda, kasnije obrada) radi samo sa sučeljem i ne zna koji je
 * izvor u pitanju. Novi izvor = nova klasa + jedan redak u [IzvoriSlika].
 */
interface IzvorSlike_strgy_strgy {
    /** Jedinstveni ID (koristi se u navigaciji). */
    val id: String
    /** Tekst gumba na početnom ekranu. */
    val naziv: String
    /** Kratki opis ispod naziva. */
    val opis: String
    /** Ikona gumba (drawable resurs). */
    @get:DrawableRes
    val ikona: Int
    /** Tekst gumba na ekranu potvrde za ponovni pokušaj („Slikaj ponovno” …). */
    val tekstPonovno: String

    /** Android dozvole koje se traže prije otvaranja izvora (može biti prazno). */
    val dozvole: List<String>
    /** Objašnjenje zašto je dozvola potrebna (prikazuje se kad je korisnik odbije). */
    val objasnjenjeDozvole: String

    /**
     * Jesu li dozvole dane. Zadano: sve iz [dozvole].
     *
     * @param context context za provjeru dozvola
     * @return true ako se izvor smije koristiti
     */
    fun imaPristup(context: Context): Boolean = dozvole.all { context.imaDozvolu(it) }

    /**
     * Sučelje izvora (prikazuje se tek kad su dozvole dane).
     *
     * @param onSlika pozvati s URI-jem odabrane/uslikane slike (puna rezolucija)
     * @param onOdustani korisnik se vraća na početni ekran
     * @param ponovnoTraziDozvolu ponovno prikaže sistemski upit za dozvole (npr. „odaberi još slika”)
     */
    @Composable
    fun Sadrzaj(onSlika: (Uri) -> Unit, onOdustani: () -> Unit, ponovnoTraziDozvolu: () -> Unit)

    /**
     * Poziva se kad korisnik odbaci sliku na ekranu potvrde (npr. brisanje privremene datoteke).
     * Zadano ne radi ništa.
     *
     * @param context context za pristup datotekama
     * @param uri odbačena slika
     */
    fun odbaci(context: Context, uri: Uri) {}
}

/**
 * Provjeri je li dozvola dana aplikaciji.
 *
 * @param dozvola naziv Android dozvole
 * @return true ako je dozvola dana
 */
fun Context.imaDozvolu(dozvola: String): Boolean =
    ContextCompat.checkSelfPermission(this, dozvola) == PackageManager.PERMISSION_GRANTED
