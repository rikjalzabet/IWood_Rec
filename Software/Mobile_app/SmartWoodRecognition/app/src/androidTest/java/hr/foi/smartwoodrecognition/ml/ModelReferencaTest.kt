package hr.foi.smartwoodrecognition.ml

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * Model u aplikaciji mora dati iste vjerojatnosti kao Python (referenca.json) za 6 referentnih sivih
 * isječaka 500 × 500 – razlika < 0,01. Time se provjeravaju ulaz, sivo i redoslijed labela.
 */
@RunWith(AndroidJUnit4::class)
class ModelReferencaTest {

    /** Usporedi vjerojatnosti iz aplikacije s onima iz Pythona za svaki referentni isječak. */
    @Test
    fun vjerojatnostiSePoklapajuSPythonom() {
        /** Datoteke testa (referentni isječci). */
        val testAssets = InstrumentationRegistry.getInstrumentation().context.assets
        /** Context aplikacije koja se testira. */
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        /** Model koji se provjerava. */
        val klasifikator = ModelDrvaSingl.dohvati(appContext)

        /** Sadržaj datoteke referenca.json. */
        val referenca = JSONObject(testAssets.open("referenca/referenca.json").bufferedReader().readText())
        /** Popis referentnih isječaka. */
        val isjecci = referenca.getJSONArray("isjecci")
        assertEquals(6, isjecci.length())

        /** Najveća dosad izmjerena razlika prema Pythonu. */
        var najvecaRazlika = 0f
        for (i in 0 until isjecci.length()) {
            /** Podaci o trenutnom isječku. */
            val zapis = isjecci.getJSONObject(i)
            /** Postavke dekodiranja: 8 bita po kanalu (ARGB_8888). */
            val opcije = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            /** Učitani referentni isječak. */
            val bitmap = testAssets.open("referenca/" + zapis.getString("datoteka"))
                .use { BitmapFactory.decodeStream(it, null, opcije) }!!
            assertEquals(500, bitmap.width)
            assertEquals(500, bitmap.height)

            /** Vjerojatnosti koje je dao model u aplikaciji. */
            val dobiveno = klasifikator.klasificiraj(ObradaSlike_facd_subsys.uSivo(bitmap))
            /** Vjerojatnosti izračunate u Pythonu. */
            val ocekivano = zapis.getJSONObject("vjerojatnosti")
            klasifikator.oznake.forEachIndexed { k, kljuc ->
                /** Razlika za jednu vrstu. */
                val razlika = abs(dobiveno[k] - ocekivano.getDouble(kljuc).toFloat())
                najvecaRazlika = maxOf(najvecaRazlika, razlika)
                assertTrue("${zapis.getString("datoteka")} / $kljuc: razlika $razlika", razlika < 0.01f)
            }
            /** Vrsta s najvećom vjerojatnošću. */
            val najbolja = klasifikator.oznake[dobiveno.indices.maxBy { dobiveno[it] }]
            assertEquals(zapis.getString("stvarno"), najbolja)
        }
        println("Najveća razlika prema Pythonu: $najvecaRazlika")
    }
}
