package hr.foi.smartwoodrecognition.ml

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import java.io.InputStream

/**
 * Uloga u uzorku FACADE: Subsystem (obrada slike, skrivena iza Facadea). Literatura: Gamma, Helm,
 * Johnson, Vlissides: Design Patterns (GoF), 1994; refactoring.guru.
 *
 * Predobrada slike za model – mora biti ISTA kao u Pythonu (faza 5 + trening):
 *
 * 1. isječci 500 × 500 iz fotografije u PUNOJ rezoluciji (fotka se NE smanjuje); `BitmapRegionDecoder`
 *   dekodira samo isječak, pa cijela fotka nije u memoriji;
 * 2. mreža do 3 × 3 isječka oko središta fotke (manja fotka → manje isječaka);
 * 3. rotacija svakog isječka prema EXIF-u (kako fotka stvarno izgleda);
 * 4. sivo kao `cv2.COLOR_BGR2GRAY`: Y = 0.299 R + 0.587 G + 0.114 B, zaokruženo na cijeli broj;
 * 5. vrijednosti 0–255 kao float, bez dijeljenja s 255 (normalizacija je u modelu).
 */
object ObradaSlike_facd_subsys {
    /** Duljina stranice isječka u pikselima. */
    const val VELICINA = 500
    /** Najveći broj isječaka po retku i po stupcu mreže. */
    const val MREZA = 3

    /**
     * Iznimka: iz slike se ne može izrezati nijedan isječak.
     *
     * @property sirina širina slike u pikselima
     * @property visina visina slike u pikselima
     */
    class SlikaPremalaException(val sirina: Int, val visina: Int) :
        Exception("Slika je premala ($sirina × $visina), potrebno je barem $VELICINA × $VELICINA piksela")

    /**
     * Izreže sive isječke iz sredine slike.
     *
     * @param resolver pristup sadržaju na koji pokazuje [uri]
     * @param uri slika koja se obrađuje
     * @param mreza najveći broj isječaka po retku i po stupcu
     * @return sivi isječci, svaki s 500 × 500 vrijednosti 0–255
     * @throws SlikaPremalaException ako je slika uža ili niža od [VELICINA]
     */
    fun izrezIsjecke(resolver: ContentResolver, uri: Uri, mreza: Int = MREZA): List<FloatArray> {
        /** EXIF orijentacija slike; ako se ne može pročitati, uzima se normalna. */
        val orijentacija = runCatching {
            otvori(resolver, uri).use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        /** Dekoder koji iz slike čita samo zadano područje. */
        val dekoder = otvori(resolver, uri).use { noviDekoder(it) }
        try {
            /** Širina slike u pikselima. */
            val sirina = dekoder.width
            /** Visina slike u pikselima. */
            val visina = dekoder.height
            /** Broj stupaca mreže koji stane u sliku. */
            val stupaca = minOf(mreza, sirina / VELICINA)
            /** Broj redaka mreže koji stane u sliku. */
            val redaka = minOf(mreza, visina / VELICINA)
            if (stupaca < 1 || redaka < 1) throw SlikaPremalaException(sirina, visina)

            /**
             * Lijevi rub mreže. Mreža je centrirana, pa je ista bez obzira na rotaciju – rotira se
             * samo sadržaj isječka.
             */
            val x0 = (sirina - stupaca * VELICINA) / 2
            /** Gornji rub centrirane mreže. */
            val y0 = (visina - redaka * VELICINA) / 2
            /** Postavke dekodiranja: 8 bita po kanalu (ARGB_8888). */
            val opcije = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }

            return buildList {
                for (r in 0 until redaka) for (s in 0 until stupaca) {
                    /** Područje slike koje pokriva trenutni isječak. */
                    val podrucje = Rect(
                        x0 + s * VELICINA, y0 + r * VELICINA,
                        x0 + (s + 1) * VELICINA, y0 + (r + 1) * VELICINA,
                    )
                    /** Dekodirani isječak u boji, prije rotacije. */
                    val isjecak = dekoder.decodeRegion(podrucje, opcije)
                        ?: error("Isječak $podrucje nije moguće dekodirati")
                    /** Isječak okrenut prema EXIF orijentaciji. */
                    val okrenut = primijeniOrijentaciju(isjecak, orijentacija)
                    add(uSivo(okrenut))
                    if (okrenut !== isjecak) okrenut.recycle()
                    isjecak.recycle()
                }
            }
        } finally {
            dekoder.recycle()
        }
    }

    /**
     * Pretvori sliku u sivo kao OpenCV (cv2.COLOR_BGR2GRAY): cjelobrojno, koeficijenti × 2^14,
     * zaokruživanje.
     *
     * @param bitmap slika u boji
     * @return sive vrijednosti 0–255, red po red
     */
    fun uSivo(bitmap: Bitmap): FloatArray {
        /** Širina slike u pikselima. */
        val w = bitmap.width
        /** Visina slike u pikselima. */
        val h = bitmap.height
        /** Svi pikseli slike u zapisu ARGB, red po red. */
        val pikseli = IntArray(w * h)
        bitmap.getPixels(pikseli, 0, w, 0, 0, w, h)
        return FloatArray(pikseli.size) { i ->
            /** Trenutni piksel (ARGB). */
            val p = pikseli[i]
            /** Crveni kanal (0–255). */
            val r = (p shr 16) and 0xFF
            /** Zeleni kanal (0–255). */
            val g = (p shr 8) and 0xFF
            /** Plavi kanal (0–255). */
            val b = p and 0xFF
            ((r * 4899 + g * 9617 + b * 1868 + 8192) shr 14).toFloat()
        }
    }

    /**
     * Otvori sliku za čitanje.
     *
     * @param resolver pristup sadržaju
     * @param uri slika koja se otvara
     * @return ulazni tok slike (zatvara ga pozivatelj)
     */
    private fun otvori(resolver: ContentResolver, uri: Uri): InputStream =
        resolver.openInputStream(uri) ?: error("Sliku nije moguće otvoriti")

    /**
     * Stvori dekoder područja, pozivom koji odgovara verziji Androida.
     *
     * @param ulaz ulazni tok slike
     * @return dekoder za čitanje dijelova slike
     */
    private fun noviDekoder(ulaz: InputStream): BitmapRegionDecoder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(ulaz)
        } else {
            @Suppress("DEPRECATION")
            BitmapRegionDecoder.newInstance(ulaz, false)
        } ?: error("Format slike nije podržan")

    /**
     * Okrene ili zrcali isječak prema EXIF orijentaciji.
     *
     * @param bitmap isječak koji se okreće
     * @param orijentacija vrijednost EXIF oznake TAG_ORIENTATION
     * @return nova okrenuta slika ili isti [bitmap] ako promjena nije potrebna
     */
    private fun primijeniOrijentaciju(bitmap: Bitmap, orijentacija: Int): Bitmap {
        /** Matrica rotacije i zrcaljenja. */
        val m = Matrix()
        when (orijentacija) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }
}
