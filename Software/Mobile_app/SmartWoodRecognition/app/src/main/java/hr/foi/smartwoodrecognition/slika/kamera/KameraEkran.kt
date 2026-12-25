package hr.foi.smartwoodrecognition.slika.kamera

import android.app.Activity
import android.net.Uri
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraState
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ZoomState
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import hr.foi.smartwoodrecognition.R
import kotlinx.coroutines.delay
import java.io.File

/** Zadani zoom kad se kamera otvori (drvo izbliza, bez primicanja mobitela preblizu). */
private const val ZADANI_ZOOM = 2f

/**
 * Kamera preko cijelog ekrana: pregled, okvir za skeniranje s uputama i okidač. Fotografija se sprema
 * u PUNOJ rezoluciji (model kasnije reže isječke 500 × 500 iz nje).
 *
 * Raspored odozgo prema dolje: gumb za zatvaranje i savjeti, poruka o grešci, oznaka zooma (dodir
 * vraća na 2×) i okidač.
 *
 * Zoom je na početku 2× (ili najbliži koji kamera podržava), a poslije kako korisnik želi (dva prsta).
 * Može se postaviti tek kad je kamera stvarno otvorena, pa se na to čeka najviše ~10 s.
 *
 * Dok je kamera otvorena, ikone statusne trake su svijetle; nakon izlaska vrate se kako je bilo.
 *
 * @param onSlika poziva se s URI-jem spremljene fotografije
 * @param onOdustani poziva se kad korisnik zatvori kameru
 */
@Composable
fun KameraEkran(onSlika: (Uri) -> Unit, onOdustani: () -> Unit) {
    /** Trenutni Android context. */
    val context = LocalContext.current
    /** Životni ciklus na koji je vezana kamera. */
    val lifecycleOwner = LocalLifecycleOwner.current

    /**
     * Upravlja kamerom: slikanje u najvećoj kvaliteti, zumiranje s dva prsta i bljeskalica koja se
     * sama uključi pri slikanju ako je premračno.
     */
    val kontroler = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            isPinchToZoomEnabled = true
            imageCaptureFlashMode = ImageCapture.FLASH_MODE_AUTO
        }
    }
    DisposableEffect(lifecycleOwner) {
        kontroler.bindToLifecycle(lifecycleOwner)
        onDispose { kontroler.unbind() }
    }

    /** Trenutni zoom za oznaku na ekranu; prati stvarni zoom kamere (i pinch). */
    var zoom by remember { mutableFloatStateOf(1f) }
    /** Podaci o otvorenoj kameri (null dok se kamera ne otvori). */
    var infoKamere by remember { mutableStateOf<CameraInfo?>(null) }
    LaunchedEffect(kontroler) {
        repeat(100) {
            /** Podaci o kameri u ovom pokušaju. */
            val info = kontroler.cameraInfo
            if (info != null && info.cameraState.value?.type == CameraState.Type.OPEN) {
                infoKamere = info
                /** Raspon zooma koji kamera podržava. */
                val raspon = info.zoomState.value
                /** Zadani zoom ograničen na podržani raspon. */
                val cilj = if (raspon != null) ZADANI_ZOOM.coerceIn(raspon.minZoomRatio, raspon.maxZoomRatio) else ZADANI_ZOOM
                kontroler.setZoomRatio(cilj)
                delay(300)
                if ((info.zoomState.value?.zoomRatio ?: 0f) >= cilj - 0.01f) return@LaunchedEffect
            }
            delay(100)
        }
    }
    DisposableEffect(infoKamere, lifecycleOwner) {
        /** Kamera čiji se zoom prati. */
        val info = infoKamere
        /** Prenosi promjene zooma kamere u [zoom]. */
        val promatrac = Observer<ZoomState> { zoom = it.zoomRatio }
        info?.zoomState?.observe(lifecycleOwner, promatrac)
        onDispose { info?.zoomState?.removeObserver(promatrac) }
    }

    /** Pogled u kojem je ekran prikazan. */
    val pogled = LocalView.current
    DisposableEffect(pogled) {
        /** Prozor aktivnosti (null ako nije dostupan). */
        val prozor = (pogled.context as? Activity)?.window
        /** Upravlja izgledom statusne trake. */
        val kontrolerTrake = prozor?.let { WindowCompat.getInsetsController(it, pogled) }
        /** Izgled statusne trake prije otvaranja kamere. */
        val prije = kontrolerTrake?.isAppearanceLightStatusBars
        kontrolerTrake?.isAppearanceLightStatusBars = false
        onDispose { if (prije != null) kontrolerTrake.isAppearanceLightStatusBars = prije }
    }

    /** Je li slikanje u tijeku (okidač je tada onemogućen). */
    var slikanjeUTijeku by remember { mutableStateOf(false) }
    /** Poruka o neuspjelom slikanju (null = nema greške). */
    var greska by remember { mutableStateOf<String?>(null) }

    /**
     * Uslika fotografiju i spremi je u privremenu datoteku; dok slikanje traje, novi pozivi se
     * zanemaruju.
     */
    fun slikaj() {
        if (slikanjeUTijeku) return
        slikanjeUTijeku = true
        greska = null
        /** Privremena datoteka za novu fotografiju. */
        val datoteka = File(KameraIzvor_strgy_concstrat.mapaSlika(context), "drvo_${System.currentTimeMillis()}.jpg")
        kontroler.takePicture(
            ImageCapture.OutputFileOptions.Builder(datoteka).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                /**
                 * Fotografija je spremljena: preda je dalje.
                 *
                 * @param rezultat podaci o spremljenoj datoteci
                 */
                override fun onImageSaved(rezultat: ImageCapture.OutputFileResults) {
                    slikanjeUTijeku = false
                    onSlika(Uri.fromFile(datoteka))
                }

                /**
                 * Slikanje nije uspjelo: prikaže poruku.
                 *
                 * @param iznimka uzrok greške
                 */
                override fun onError(iznimka: ImageCaptureException) {
                    slikanjeUTijeku = false
                    greska = "Slikanje nije uspjelo: ${iznimka.message}"
                }
            },
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    controller = kontroler
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        OkvirZaSkeniranje(
            uputa = "Približite kameru drvu (10–20 cm).\nIspunite cijeli okvir drvom.",
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                IconButton(
                    onClick = onOdustani,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.4f)),
                ) {
                    Icon(painterResource(R.drawable.ic_zatvori), "Zatvori kameru", tint = Color.White)
                }
                Text(
                    text = "Držite mobitel mirno i paralelno s daskom.\nDobro svjetlo, bez sjene. U mraku se bljeskalica uključi sama.",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.4f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            Box(Modifier.weight(1f))

            greska?.let {
                Text(
                    text = it,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.error)
                        .padding(8.dp),
                )
            }

            Text(
                text = "%.1f×".format(zoom),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 12.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f))
                    .clickable(onClickLabel = "Vrati zoom na 2×") { kontroler.setZoomRatio(ZADANI_ZOOM) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(76.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(8.dp)
                        .clip(CircleShape)
                        .background(if (slikanjeUTijeku) Color.Gray else Color.White)
                        .clickable(enabled = !slikanjeUTijeku, onClickLabel = "Slikaj") { slikaj() },
                ) {
                    if (slikanjeUTijeku) CircularProgressIndicator(Modifier.size(32.dp), color = Color.White)
                }
            }
        }
    }
}
