package hr.foi.smartwoodrecognition.ml

import android.content.Context

/**
 * Uzorak: SINGLETON (lijena, thread-safe inicijalizacija). Literatura: Gamma, Helm, Johnson,
 * Vlissides: Design Patterns (GoF), 1994.
 *
 * Model se učitava JEDNOM za cijelu aplikaciju (16 MB) i dijeli – singleton.
 */
object ModelDrvaSingl {
    /** Jedina instanca klasifikatora (null dok se model prvi put ne zatraži). */
    @Volatile
    private var klasifikator: KlasifikatorDrva? = null

    /**
     * Vrati zajednički klasifikator, a pri prvom pozivu ga stvori.
     *
     * @param context bilo koji context; koristi se samo applicationContext
     * @return zajednička instanca klasifikatora
     */
    fun dohvati(context: Context): KlasifikatorDrva =
        klasifikator ?: synchronized(this) {
            klasifikator ?: KlasifikatorDrva(context.applicationContext.assets).also { klasifikator = it }
        }
}
