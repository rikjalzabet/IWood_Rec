package hr.foi.smartwoodrecognition.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Unit testovi pravila odluke [OdlukaOVrsti_facd_subsys] i prosjeka vjerojatnosti. */
class OdlukaOVrsti_facd_subsysTest {

    /** Najveći postotak iznad praga: odabrana je ta vrsta, a procjene su poredane. */
    @Test
    fun najveciPostotakIznadPraga_odabranaJeTaVrsta() {
        /** Odluka koja se provjerava. */
        val o = OdlukaOVrsti_facd_subsys.odluci(mapOf("bukva" to 0.87f, "jasen" to 0.08f, "jela" to 0.05f))
        o as Odluka.Odredena
        assertEquals("bukva", o.odabrana.kljuc)
        assertFalse(o.nasumicnoOdabrana)
        assertEquals(listOf("bukva", "jasen", "jela"), o.sve.map { it.kljuc })
    }

    /** Najveći postotak ispod 50 %: vrsta nije određena. */
    @Test
    fun ispodPolaPosto_neodredeno() {
        /** Odluka koja se provjerava. */
        val o = OdlukaOVrsti_facd_subsys.odluci(mapOf("bukva" to 0.49f, "jasen" to 0.30f, "jela" to 0.21f))
        assertTrue(o is Odluka.Neodredena)
        assertEquals("bukva", (o as Odluka.Neodredena).najbolja.kljuc)
    }

    /** Točno 50 % je dovoljno za određenu vrstu. */
    @Test
    fun tocnoPolaPosto_jeDovoljno() {
        /** Odluka koja se provjerava. */
        val o = OdlukaOVrsti_facd_subsys.odluci(mapOf("bukva" to 0.5f, "jasen" to 0.3f, "jela" to 0.2f))
        assertTrue(o is Odluka.Odredena)
    }

    /** Obje vrste imaju „63 %”, ali 63,41 % > 63,40 %: nema izjednačenja, a prikazuju se dvije decimale. */
    @Test
    fun isti_postotak_razlicite_decimale_nijeIzjednaceno() {
        /** Odluka koja se provjerava. */
        val o = OdlukaOVrsti_facd_subsys.odluci(mapOf("bukva" to 0.6341f, "jasen" to 0.6340f), prag = 0.5f)
        o as Odluka.Odredena
        assertEquals("bukva", o.odabrana.kljuc)
        assertFalse(o.nasumicnoOdabrana)
        assertEquals(2, OdlukaOVrsti_facd_subsys.decimaleZaPrikaz(o.sve))
    }

    /** Potpuno isti postoci: vrsta se bira nasumično, pa se u 50 pokušaja moraju pojaviti obje. */
    @Test
    fun isti_postotak_i_decimale_izjednaceno_nasumicnoOdabrana() {
        /** Dvije vrste s istim postotkom i jedna bez izgleda. */
        val vjerojatnosti = mapOf("bukva" to 0.5f, "jasen" to 0.5f, "jela" to 0f)
        /** Odluke iz 50 pokušaja s različitim sjemenom slučajnosti. */
        val odabrane = (0 until 50).map {
            (OdlukaOVrsti_facd_subsys.odluci(vjerojatnosti, slucajno = Random(it)) as Odluka.Odredena)
        }
        odabrane.forEach { o ->
            assertTrue(o.nasumicnoOdabrana)
            assertEquals(setOf("bukva", "jasen"), o.izjednacene.map { it.kljuc }.toSet())
            assertTrue(o.odabrana.kljuc in setOf("bukva", "jasen"))
        }
        assertEquals(setOf("bukva", "jasen"), odabrane.map { it.odabrana.kljuc }.toSet())
    }

    /** Razlika manja od stotinke postotka računa se kao izjednačenje. */
    @Test
    fun razlikaManjaOdStotinkePostotka_racunaSeKaoIsto() {
        /** Odluka koja se provjerava. */
        val o = OdlukaOVrsti_facd_subsys.odluci(mapOf("bukva" to 0.500001f, "jasen" to 0.499999f), slucajno = Random(1))
        o as Odluka.Odredena
        assertTrue(o.nasumicnoOdabrana)
    }

    /** Postotak se zapisuje s decimalnim zarezom i zadanim brojem decimala. */
    @Test
    fun zapisPostotka() {
        assertEquals("87,3 %", OdlukaOVrsti_facd_subsys.uPostotak(0.8734f))
        assertEquals("63,41 %", OdlukaOVrsti_facd_subsys.uPostotak(0.6341f, 2))
        assertEquals("50 %", OdlukaOVrsti_facd_subsys.uPostotak(0.5f, 0))
    }

    /** Prosjek se računa po vrsti preko svih isječaka. */
    @Test
    fun prosjekVjerojatnosti() {
        /** Prosjek dvaju isječaka. */
        val p = PrepoznajDrvo_facd_facd.prosjekVjerojatnosti(listOf(floatArrayOf(1f, 0f), floatArrayOf(0.5f, 0.5f)))
        assertEquals(0.75f, p[0], 1e-6f)
        assertEquals(0.25f, p[1], 1e-6f)
    }
}
