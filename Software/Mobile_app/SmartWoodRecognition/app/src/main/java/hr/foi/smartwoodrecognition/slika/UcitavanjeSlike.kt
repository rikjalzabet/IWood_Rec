package hr.foi.smartwoodrecognition.slika

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * Učita sliku za PRIKAZ, smanjenu da dulja strana bude <= [najvecaStrana]. ImageDecoder sam uzme u
 * obzir EXIF rotaciju (slike s kamere su često spremljene „položeno”). Za model se slika kasnije čita
 * posebno, u punoj rezoluciji.
 *
 * @param context context za pristup slici
 * @param uri slika koja se učitava
 * @param najvecaStrana najveća duljina dulje strane u pikselima
 * @return slika ili null ako se ne može učitati
 */
fun ucitajZaPrikaz(context: Context, uri: Uri, najvecaStrana: Int = 1600): ImageBitmap? =
    runCatching {
        /** Izvor iz kojeg ImageDecoder čita sliku. */
        val izvor = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(izvor) { dekoder, info, _ ->
            /** Dulja strana izvorne slike u pikselima. */
            val dulja = maxOf(info.size.width, info.size.height)
            if (dulja > najvecaStrana) {
                /** Omjer smanjenja (manji od 1). */
                val omjer = najvecaStrana.toFloat() / dulja
                dekoder.setTargetSize(
                    (info.size.width * omjer).toInt().coerceAtLeast(1),
                    (info.size.height * omjer).toInt().coerceAtLeast(1),
                )
            }
        }.asImageBitmap()
    }.getOrNull()
