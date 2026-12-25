package hr.foi.smartwoodrecognition.ml

import android.content.ContentResolver
import android.net.Uri
import hr.foi.smartwoodrecognition.podaci.DrvaRepozitorij_facd_subsys
import hr.foi.smartwoodrecognition.podaci.InfoDrva
import kotlin.random.Random

/** Rezultat prepoznavanja jedne slike. */
sealed interface RezultatPrepoznavanja {
    /** Odluka donesena iz vjerojatnosti modela. */
    val odluka: Odluka
    /** Koliko je isječaka 500 × 500 išlo u model. */
    val brojIsjecaka: Int

    /** Vrsta drva je prepoznata. */
    data class Prepoznato(
        /** Podaci o prepoznatoj vrsti. */
        val info: InfoDrva,
        /** Odluka s određenom vrstom. */
        override val odluka: Odluka.Odredena,
        /** Koliko je isječaka 500 × 500 išlo u model. */
        override val brojIsjecaka: Int,
    ) : RezultatPrepoznavanja

    /** Model nije dovoljno siguran, pa vrsta nije određena. */
    data class Nesigurno(
        /** Odluka bez određene vrste. */
        override val odluka: Odluka.Neodredena,
        /** Koliko je isječaka 500 × 500 išlo u model. */
        override val brojIsjecaka: Int,
    ) : RezultatPrepoznavanja
}

/**
 * Uloge u uzorcima: FACADE – Facade (jedan poziv prepoznaj() skriva subsystem klase
 * [ObradaSlike_facd_subsys], [OdlukaOVrsti_facd_subsys], [DrvaRepozitorij_facd_subsys]), a model
 * [KlasifikatorDrva] dobiva preko konstruktora. Literatura: Gamma, Helm, Johnson, Vlissides: Design
 * Patterns (GoF), 1994; refactoring.guru.
 *
 * Tok: slika → isječci → model → prosjek → odluka → podaci o drvu.
 */
class PrepoznajDrvo_facd_facd(
    /** Model koji za isječak vraća vjerojatnosti vrsta. */
    private val klasifikator: KlasifikatorDrva,
    /** Izvor podataka o vrstama drva. */
    private val repozitorij: DrvaRepozitorij_facd_subsys,
    /** Izvor slučajnosti za odabir između izjednačenih vrsta. */
    private val slucajno: Random = Random.Default,
) {
    /**
     * Prepozna vrstu drva na slici. Sporo (sekunde) – zvati izvan UI dretve.
     *
     * @param resolver pristup sadržaju na koji pokazuje [uri]
     * @param uri slika drva u punoj rezoluciji
     * @return prepoznata vrsta s podacima ili nesiguran rezultat
     */
    fun prepoznaj(resolver: ContentResolver, uri: Uri): RezultatPrepoznavanja {
        /** Sivi isječci iz sredine slike. */
        val isjecci = ObradaSlike_facd_subsys.izrezIsjecke(resolver, uri)
        /** Prosjek vjerojatnosti preko svih isječaka. */
        val prosjek = prosjekVjerojatnosti(isjecci.map { klasifikator.klasificiraj(it) })
        /** Prosječna vjerojatnost za svaki ključ vrste. */
        val vjerojatnosti = klasifikator.oznake.zip(prosjek.toList()).toMap()

        return when (val odluka = OdlukaOVrsti_facd_subsys.odluci(vjerojatnosti, slucajno = slucajno)) {
            is Odluka.Neodredena -> RezultatPrepoznavanja.Nesigurno(odluka, isjecci.size)
            is Odluka.Odredena -> {
                /** Podaci o odabranoj vrsti iz drva.json. */
                val info = repozitorij.zaKljuc(odluka.odabrana.kljuc)
                    ?: error("U drva.json nema podataka za vrstu \"${odluka.odabrana.kljuc}\"")
                RezultatPrepoznavanja.Prepoznato(info, odluka, isjecci.size)
            }
        }
    }

    /** Pomoćne funkcije koje ne ovise o instanci. */
    companion object {
        /**
         * Prosjek vjerojatnosti po vrsti preko svih isječaka (kao „po slici” u Pythonu).
         *
         * @param poIsjecku vjerojatnosti za svaki isječak; ne smije biti prazno
         * @return prosječna vjerojatnost za svaku vrstu
         */
        fun prosjekVjerojatnosti(poIsjecku: List<FloatArray>): FloatArray {
            require(poIsjecku.isNotEmpty()) { "Nema isječaka" }
            /** Zbroj vjerojatnosti po vrsti. */
            val zbroj = FloatArray(poIsjecku.first().size)
            poIsjecku.forEach { v -> v.forEachIndexed { i, p -> zbroj[i] += p } }
            return FloatArray(zbroj.size) { zbroj[it] / poIsjecku.size }
        }
    }
}
