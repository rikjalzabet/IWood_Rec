package hr.foi.smartwoodrecognition.ml

import android.content.res.AssetManager
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer

/**
 * Model koji za jedan isječak vraća vjerojatnosti vrsta.
 *
 * Klasifikator s LiteRT-om (API CompiledModel, LiteRT 2.x) na CPU-u.
 * Model: assets/model/drvo_model.tflite – ulaz [1, 500, 500, 1] float32 (sivo 0–255), izlaz [1, 6]
 * vjerojatnosti (softmax je u modelu).
 *
 * @param assets pristup datotekama aplikacije iz kojih se čitaju model i oznake
 */
class KlasifikatorDrva(assets: AssetManager) : AutoCloseable {

    /** Ključevi vrsta redoslijedom izlaza modela (= assets/model/labels.txt). */
    val oznake: List<String> =
        assets.open(PUTANJA_OZNAKA).bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() }

    /** Učitani LiteRT model koji se izvodi na CPU-u. */
    private val model: CompiledModel =
        CompiledModel.create(assets, PUTANJA_MODELA, CompiledModel.Options(Accelerator.CPU))
    /** Ulazni međuspremnici modela (jedan: sivi isječak). */
    private val ulazi: List<TensorBuffer> = model.createInputBuffers()
    /** Izlazni međuspremnici modela (jedan: vjerojatnosti vrsta). */
    private val izlazi: List<TensorBuffer> = model.createOutputBuffers()

    /**
     * Pokrene model na jednom isječku. Istodobno ga može izvoditi samo jedna dretva.
     *
     * @param isjecak 500 × 500 sivih vrijednosti 0–255 (red po red), bez normalizacije
     * @return vjerojatnost za svaku vrstu iz [oznake] (zbroj = 1)
     */
    @Synchronized
    fun klasificiraj(isjecak: FloatArray): FloatArray {
        require(isjecak.size == VELICINA_ULAZA) { "Isječak mora imati $VELICINA_ULAZA vrijednosti, ima ${isjecak.size}" }
        ulazi[0].writeFloat(isjecak)
        model.run(ulazi, izlazi)
        /** Izlaz modela: po jedna vjerojatnost za svaku vrstu. */
        val vjerojatnosti = izlazi[0].readFloat()
        check(vjerojatnosti.size == oznake.size) {
            "Model vraća ${vjerojatnosti.size} vrijednosti, a labels.txt ima ${oznake.size} vrsta"
        }
        return vjerojatnosti
    }

    /** Oslobodi međuspremnike i model. */
    @Synchronized
    override fun close() {
        ulazi.forEach { it.close() }
        izlazi.forEach { it.close() }
        model.close()
    }

    /** Konstante modela. */
    companion object {
        /** Putanja modela unutar mape assets. */
        const val PUTANJA_MODELA = "model/drvo_model.tflite"
        /** Putanja popisa oznaka (ključeva vrsta) unutar mape assets. */
        const val PUTANJA_OZNAKA = "model/labels.txt"
        /** Broj vrijednosti na ulazu modela (500 × 500 piksela). */
        const val VELICINA_ULAZA = 500 * 500
    }
}
