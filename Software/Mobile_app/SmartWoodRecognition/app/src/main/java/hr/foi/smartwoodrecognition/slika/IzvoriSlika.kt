package hr.foi.smartwoodrecognition.slika

import hr.foi.smartwoodrecognition.slika.galerija.GalerijaIzvor_strgy_concstrat
import hr.foi.smartwoodrecognition.slika.kamera.KameraIzvor_strgy_concstrat

/**
 * Popis izvora – jedino mjesto gdje se odlučuje koje mogućnosti aplikacija ima. Makne li se izvor s
 * popisa, aplikacija i dalje radi s ostalima.
 */
object IzvoriSlika {
    /** Svi izvori, redoslijedom kojim se prikazuju na početnom ekranu. */
    val svi: List<IzvorSlike_strgy_strgy> = listOf(
        KameraIzvor_strgy_concstrat,
        GalerijaIzvor_strgy_concstrat,
    )

    /**
     * Pronađe izvor po ID-u.
     *
     * @param id jedinstveni ID izvora
     * @return izvor ili null ako nije na popisu
     */
    fun poId(id: String): IzvorSlike_strgy_strgy? = svi.firstOrNull { it.id == id }
}
