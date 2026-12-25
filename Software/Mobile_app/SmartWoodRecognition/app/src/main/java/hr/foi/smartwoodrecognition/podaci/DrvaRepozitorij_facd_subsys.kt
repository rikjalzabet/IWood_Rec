package hr.foi.smartwoodrecognition.podaci

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException

/**
 * Uloga u uzorku FACADE: Subsystem (podaci o drvima, skriveni iza Facadea). Literatura: Gamma, Helm,
 * Johnson, Vlissides: Design Patterns (GoF), 1994; refactoring.guru.
 *
 * Čita hardkodirane podatke o drvima iz assets/drva/drva.json i referentne slike iz assets/drva/slike.
 *
 * @property assets pristup datotekama aplikacije
 */
class DrvaRepozitorij_facd_subsys(private val assets: AssetManager) {

    /** Sve vrste iz JSON-a. JSON se pročita samo jednom (pri prvom pristupu) i drži u memoriji. */
    private val drva: List<InfoDrva> by lazy {
        /** Cijeli sadržaj datoteke drva.json. */
        val tekst = assets.open(PUTANJA_JSON).bufferedReader(Charsets.UTF_8).use { it.readText() }
        izJsona(tekst)
    }

    /** Sve vrste, redoslijedom iz JSON-a. */
    fun sva(): List<InfoDrva> = drva

    /**
     * Pronađe vrstu po ključu.
     *
     * @param kljuc ključ iz labels.txt
     * @return podaci o vrsti ili null ako je nema
     */
    fun zaKljuc(kljuc: String): InfoDrva? = drva.firstOrNull { it.kljuc == kljuc }

    /**
     * Ključevi iz labels.txt za koje nema podataka u JSON-u (mora biti prazno).
     *
     * @param labels ključevi koje model poznaje
     * @return ključevi bez podataka
     */
    fun nedostajuZa(labels: List<String>): List<String> {
        /** Ključevi vrsta koje postoje u JSON-u. */
        val poznati = drva.map { it.kljuc }.toSet()
        return labels.filterNot { it in poznati }
    }

    /**
     * Učita referentnu sliku vrste, smanjenu s `inSampleSize` (potencija broja 2) kad je znatno veća
     * od [najvecaStrana]. Dulja strana učitane slike može i dalje biti nešto veća od zadane, ali manja
     * od dvostruke.
     *
     * @param info vrsta čija se slika učitava
     * @param najvecaStrana ciljna duljina dulje strane u pikselima
     * @return slika ili null ako još nije dodana u assets
     */
    fun referentnaSlika(info: InfoDrva, najvecaStrana: Int = 1200): ImageBitmap? {
        if (info.slika.isBlank()) return null
        /** Putanja slike unutar mape assets. */
        val putanja = "$MAPA_SLIKA/${info.slika}"
        return try {
            /** Samo dimenzije slike, pročitane bez učitavanja piksela. */
            val granice = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            assets.open(putanja).use { BitmapFactory.decodeStream(it, null, granice) }

            /** Faktor smanjenja slike (potencija broja 2). */
            var uzorak = 1
            while (maxOf(granice.outWidth, granice.outHeight) / (uzorak * 2) >= najvecaStrana) {
                uzorak *= 2
            }
            /** Postavke za učitavanje smanjene slike. */
            val opcije = BitmapFactory.Options().apply { inSampleSize = uzorak }
            assets.open(putanja).use { BitmapFactory.decodeStream(it, null, opcije) }
                ?.asImageBitmap()
        } catch (_: FileNotFoundException) {
            null
        }
    }

    /** Putanje podataka i čitanje JSON-a. */
    companion object {
        /** Putanja datoteke s podacima o drvima unutar mape assets. */
        const val PUTANJA_JSON = "drva/drva.json"
        /** Mapa s referentnim slikama unutar mape assets. */
        const val MAPA_SLIKA = "drva/slike"

        /**
         * Parsira sadržaj drva.json. Polje koje nedostaje postaje "" ili prazna lista (ne ruši
         * aplikaciju); obavezan je samo "kljuc".
         *
         * @param tekst sadržaj JSON datoteke
         * @return vrste redoslijedom iz datoteke
         */
        fun izJsona(tekst: String): List<InfoDrva> {
            /** JSON polje sa svim vrstama. */
            val niz = JSONObject(tekst).getJSONArray("drva")
            return (0 until niz.length()).map { i -> drvoIzJsona(niz.getJSONObject(i)) }
        }

        /**
         * Pretvori jedan JSON zapis u [InfoDrva].
         *
         * @param o JSON objekt jedne vrste
         * @return podaci o vrsti
         */
        private fun drvoIzJsona(o: JSONObject): InfoDrva {
            /** Odjeljak „drvo” (prazan objekt ako ne postoji). */
            val drvo = o.optJSONObject("drvo") ?: JSONObject()
            /** Odjeljak „tehnoloskaSvojstva” (prazan objekt ako ne postoji). */
            val teh = o.optJSONObject("tehnoloskaSvojstva") ?: JSONObject()
            return InfoDrva(
                kljuc = o.getString("kljuc"),
                slika = o.tekst("slika"),
                ime = o.tekst("ime"),
                drugaImena = listaTekstova(o.optJSONArray("drugaImena")),
                rasprostranjenost = o.tekst("rasprostranjenost"),
                stablo = o.tekst("stablo"),
                drvo = SvojstvaDrva(
                    makroskopskaObiljezja = drvo.tekst("makroskopskaObiljezja"),
                    mikroskopskaObiljezja = drvo.tekst("mikroskopskaObiljezja"),
                    fizickaSvojstva = drvo.tekst("fizickaSvojstva"),
                    mehanickaSvojstva = drvo.tekst("mehanickaSvojstva"),
                ),
                tehnoloskaSvojstva = TehnoloskaSvojstva(
                    obradivost = teh.tekst("obradivost"),
                    susenje = teh.tekst("susenje"),
                    trajnost = teh.tekst("trajnost"),
                    uporaba = teh.tekst("uporaba"),
                    sirovina = teh.tekst("sirovina"),
                    napomena = teh.tekst("napomena"),
                ),
                izvor = o.tekst("izvor"),
                autori = o.tekst("autori"),
            )
        }

        /**
         * Tekst polja; ako polje ne postoji ili je `null`, vraća "" (taj dio se ne prikazuje).
         *
         * @param kljuc naziv polja
         * @return tekst bez razmaka na rubovima
         */
        private fun JSONObject.tekst(kljuc: String): String =
            if (isNull(kljuc)) "" else optString(kljuc).trim()

        /**
         * Pretvori JSON polje u listu tekstova, bez praznih i `null` vrijednosti.
         *
         * @param niz JSON polje ili null ako ne postoji
         * @return lista tekstova (može biti prazna)
         */
        private fun listaTekstova(niz: JSONArray?): List<String> =
            if (niz == null) emptyList()
            else (0 until niz.length()).filter { !niz.isNull(it) }.map { niz.optString(it).trim() }.filter { it.isNotBlank() }
    }
}
