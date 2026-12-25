package hr.foi.smartwoodrecognition.slika.kamera

import android.Manifest
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import hr.foi.smartwoodrecognition.R
import hr.foi.smartwoodrecognition.slika.IzvorSlike_strgy_strgy
import java.io.File

/**
 * Uloga u uzorku STRATEGY: Concrete Strategy (kamera). Literatura: Gamma, Helm, Johnson, Vlissides:
 * Design Patterns (GoF), 1994; refactoring.guru.
 *
 * Izvor slike: slikanje kamerom unutar aplikacije (CameraX), s okvirom za skeniranje.
 */
object KameraIzvor_strgy_concstrat : IzvorSlike_strgy_strgy {
    /** Jedinstveni ID izvora. */
    override val id = "kamera"
    /** Tekst gumba na početnom ekranu. */
    override val naziv = "Fotografiraj kamerom"
    /** Kratki opis ispod naziva. */
    override val opis = "Otvori kameru i slikaj dasku izbliza"
    /** Ikona kamere. */
    override val ikona = R.drawable.ic_kamera
    /** Tekst gumba za ponovno slikanje. */
    override val tekstPonovno = "Slikaj ponovno"
    /** Potrebna je dozvola za kameru. */
    override val dozvole = listOf(Manifest.permission.CAMERA)
    /** Objašnjenje zašto je potrebna kamera. */
    override val objasnjenjeDozvole =
        "Aplikacija treba kameru da biste mogli slikati drvo koje želite prepoznati."

    /**
     * Mapa za privremene fotografije (u cache-u; Android ih smije sam obrisati).
     *
     * @param context context za pristup cache mapi
     * @return mapa, stvorena ako nije postojala
     */
    fun mapaSlika(context: Context): File = File(context.cacheDir, "slike").apply { mkdirs() }

    /**
     * Prikaže ekran kamere.
     *
     * @param onSlika poziva se s URI-jem uslikane fotografije
     * @param onOdustani poziva se kad korisnik zatvori kameru
     * @param ponovnoTraziDozvolu ne koristi se kod kamere
     */
    @Composable
    override fun Sadrzaj(onSlika: (Uri) -> Unit, onOdustani: () -> Unit, ponovnoTraziDozvolu: () -> Unit) {
        KameraEkran(onSlika = onSlika, onOdustani = onOdustani)
    }

    /**
     * Obriše odbačenu sliku, ali samo vlastite privremene fotografije.
     *
     * @param context context za pristup cache mapi
     * @param uri odbačena slika
     */
    override fun odbaci(context: Context, uri: Uri) {
        /** Putanja iz URI-ja. */
        val put = uri.path ?: return
        /** Datoteka odbačene slike. */
        val datoteka = File(put)
        if (uri.scheme == "file" && datoteka.parentFile == mapaSlika(context)) datoteka.delete()
    }
}
