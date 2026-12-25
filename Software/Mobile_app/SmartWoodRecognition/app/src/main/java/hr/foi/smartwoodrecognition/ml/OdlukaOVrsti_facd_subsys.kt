package hr.foi.smartwoodrecognition.ml

import java.util.Locale
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Procjena modela za jednu vrstu.
 *
 * @property kljuc ključ vrste iz labels.txt
 * @property vjerojatnost vjerojatnost vrste (0–1)
 */
data class ProcjenaVrste(val kljuc: String, val vjerojatnost: Float)

/** Što aplikacija zaključuje iz vjerojatnosti. */
sealed interface Odluka {
    /** Procjene svih vrsta, uvijek poredane od najveće. */
    val sve: List<ProcjenaVrste>

    /** Vrsta je određena (najveći postotak ≥ prag). */
    data class Odredena(
        /** Vrsta koja se prikazuje korisniku. */
        val odabrana: ProcjenaVrste,
        /** Sve vrste s istim (najvećim) postotkom; ako ih je više, [odabrana] je nasumična. */
        val izjednacene: List<ProcjenaVrste>,
        /** Procjene svih vrsta, poredane od najveće. */
        override val sve: List<ProcjenaVrste>,
    ) : Odluka {
        /** Je li [odabrana] nasumično izabrana između više izjednačenih vrsta. */
        val nasumicnoOdabrana: Boolean get() = izjednacene.size > 1
    }

    /** Najveći postotak je ispod praga – ne prikazuje se nijedna vrsta. */
    data class Neodredena(
        /** Vrsta s najvećim postotkom, iako je ispod praga. */
        val najbolja: ProcjenaVrste,
        /** Procjene svih vrsta, poredane od najveće. */
        override val sve: List<ProcjenaVrste>,
    ) : Odluka
}

/**
 * Uloga u uzorku FACADE: Subsystem (odluka o vrsti, skrivena iza Facadea). Literatura: Gamma, Helm,
 * Johnson, Vlissides: Design Patterns (GoF), 1994; refactoring.guru.
 *
 * Pravila odluke (čista logika, bez Androida – pokriveno unit testovima):
 *
 * - najveći postotak ispod [PRAG] (50 %) → [Odluka.Neodredena];
 * - inače se prikazuje vrsta s najvećim postotkom;
 * - ako top 1 i top 2 imaju isti postotak, gledaju se decimale (uspoređuje se na stotinku postotka,
 *   npr. 63,41 %); ako su i one iste, sve takve vrste su „izjednačene” i za prikaz se nasumično
 *   odabere jedna.
 */
object OdlukaOVrsti_facd_subsys {
    /** Najmanja vjerojatnost (50 %) za koju se vrsta prikazuje. */
    const val PRAG = 0.5f

    /**
     * Iz vjerojatnosti odluči koja se vrsta prikazuje.
     *
     * @param vjerojatnosti vjerojatnost (0–1) za svaki ključ vrste; ne smije biti prazno
     * @param prag najmanja vjerojatnost za određenu vrstu
     * @param slucajno izvor slučajnosti za odabir između izjednačenih vrsta
     * @return [Odluka.Odredena] ili [Odluka.Neodredena]
     */
    fun odluci(
        vjerojatnosti: Map<String, Float>,
        prag: Float = PRAG,
        slucajno: Random = Random.Default,
    ): Odluka {
        require(vjerojatnosti.isNotEmpty()) { "Nema vjerojatnosti" }
        /** Procjene svih vrsta, poredane od najveće. */
        val sve = vjerojatnosti.map { (k, v) -> ProcjenaVrste(k, v) }.sortedByDescending { it.vjerojatnost }
        /** Vrsta s najvećom vjerojatnošću. */
        val najbolja = sve.first()

        if (stotinkePostotka(najbolja.vjerojatnost) < stotinkePostotka(prag)) {
            return Odluka.Neodredena(najbolja, sve)
        }
        /** Najveći postotak izražen u stotinkama postotka. */
        val najvise = stotinkePostotka(najbolja.vjerojatnost)
        /** Sve vrste koje na stotinku postotka imaju najveći postotak. */
        val izjednacene = sve.filter { stotinkePostotka(it.vjerojatnost) == najvise }
        /** Vrsta za prikaz; kod izjednačenja nasumična. */
        val odabrana = if (izjednacene.size > 1) izjednacene.random(slucajno) else najbolja
        return Odluka.Odredena(odabrana, izjednacene, sve)
    }

    /**
     * Postotak zaokružen na stotinku, kao cijeli broj (0,634123 → 6341 = 63,41 %).
     *
     * @param p vjerojatnost (0–1)
     * @return broj stotinki postotka
     */
    fun stotinkePostotka(p: Float): Long = (p.toDouble() * 10_000).roundToLong()

    /**
     * Koliko decimala prikazati: jedna, a dvije ako su top 1 i top 2 isti na jednu decimalu (da se
     * vidi po čemu se razlikuju).
     *
     * @param sve procjene poredane od najveće
     * @return 1 ili 2
     */
    fun decimaleZaPrikaz(sve: List<ProcjenaVrste>): Int {
        if (sve.size < 2) return 1
        /** Najveći postotak u desetinkama postotka. */
        val a = (sve[0].vjerojatnost.toDouble() * 1000).roundToLong()
        /** Drugi najveći postotak u desetinkama postotka. */
        val b = (sve[1].vjerojatnost.toDouble() * 1000).roundToLong()
        return if (a == b) 2 else 1
    }

    /**
     * Zapiše vjerojatnost kao postotak: 0,8734 → „87,3 %” (hrvatski zapis, decimalni zarez).
     *
     * @param p vjerojatnost (0–1)
     * @param decimale broj decimala
     * @return tekst postotka
     */
    fun uPostotak(p: Float, decimale: Int = 1): String =
        String.format(Locale.forLanguageTag("hr"), "%.${decimale}f %%", p * 100)
}
