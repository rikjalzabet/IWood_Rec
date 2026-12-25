package hr.foi.smartwoodrecognition.ui.dozvole

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import hr.foi.smartwoodrecognition.slika.IzvorSlike_strgy_strgy
import hr.foi.smartwoodrecognition.ui.ekrani.DozvolaOdbijenaEkran

/**
 * Stanje dozvole izvora:
 * - PROVJERA – čeka se odgovor na sistemski upit;
 * - ODOBRENO – izvor se smije koristiti;
 * - ODBIJENO – korisnik je odbio, ali Android još smije prikazati upit;
 * - TRAJNO_ODBIJENO – Android više ne prikazuje upit (odbijeno dvaput / „Ne pitaj ponovno”), ostaju
 *   samo postavke.
 */
private enum class StanjeDozvole { PROVJERA, ODOBRENO, ODBIJENO, TRAJNO_ODBIJENO }

/**
 * Uloga u uzorku STRATEGY: Context – dobije izvor (strategiju) i radi s njim samo preko sučelja
 * [IzvorSlike_strgy_strgy] (dozvole, imaPristup, Sadrzaj). Literatura: Gamma, Helm, Johnson,
 * Vlissides: Design Patterns (GoF), 1994; refactoring.guru.
 *
 * Prikazuje [sadrzaj] tek kad korisnik da dozvole koje [izvor] traži.
 *
 * - Dozvola se provjerava SVAKI put kad se izvor otvori. Ako je korisnik prije odabrao „Samo ovaj
 *   put”, Android je sam povuče otprilike minutu nakon izlaska iz aplikacije, pa se upit opet pojavi.
 *   Vrati li se korisnik ranije, dozvola još vrijedi (ponašanje Androida). Ako je odabrao „Dok se
 *   aplikacija koristi”, upita više nema.
 * - Odbije li dozvolu, prikaže se [DozvolaOdbijenaEkran]: objašnjenje i gumb „Otvori postavke” (bez
 *   dozvole se izvor ne može koristiti). Kad se korisnik vrati iz postavki s danom dozvolom, izvor se
 *   sam otvori.
 * - Ako je u postavkama odabrao „Pitaj svaki put”, dozvola nije dana, ali se smije ponovno tražiti:
 *   pri povratku se upit pokrene opet. Ako je ostala „Ne dopusti”, Android odmah vrati odbijanje bez
 *   prozora i ostaje ekran s postavkama.
 *
 * @param izvor izvor slike čije se dozvole provjeravaju
 * @param onOdustani poziva se kad korisnik odustane na ekranu odbijene dozvole
 * @param sadrzaj sadržaj koji se prikaže kad su dozvole dane; dobije funkciju za ponovni upit
 */
@Composable
fun ProvjeraDozvoleAplikacije_strgy_context(
    izvor: IzvorSlike_strgy_strgy,
    onOdustani: () -> Unit,
    sadrzaj: @Composable (ponovnoTraziDozvolu: () -> Unit) -> Unit,
) {
    /** Trenutni Android context. */
    val context = LocalContext.current
    /** Trenutno stanje dozvole; čuva se i kod rotacije. */
    var stanje by rememberSaveable(izvor.id) {
        mutableStateOf(if (izvor.imaPristup(context)) StanjeDozvole.ODOBRENO else StanjeDozvole.PROVJERA)
    }

    /**
     * Pokreće sistemski upit i iz odgovora odredi novo stanje: odobreno, odbijeno (može se pitati
     * ponovno) ili trajno odbijeno (samo postavke).
     */
    val pokretac = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        stanje = when {
            izvor.imaPristup(context) -> StanjeDozvole.ODOBRENO
            izvor.dozvole.any { context.trebaObjasnjenje(it) } -> StanjeDozvole.ODBIJENO
            else -> StanjeDozvole.TRAJNO_ODBIJENO
        }
    }
    /** Prikaže sistemski upit za sve dozvole izvora. */
    val traziDozvolu = { pokretac.launch(izvor.dozvole.toTypedArray()) }

    LaunchedEffect(izvor.id) {
        if (stanje == StanjeDozvole.PROVJERA) traziDozvolu()
    }

    /** Životni ciklus po kojem se prepoznaje povratak u aplikaciju (iz postavki ili druge aplikacije). */
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, izvor.id) {
        /**
         * true kad je aplikacija stvarno otišla iz vidokruga (ON_STOP). Sistemski upit za dozvolu
         * izaziva samo ON_PAUSE/ON_RESUME, pa ponovni upit ne može napraviti petlju (upit → tiho
         * odbijanje → resume → upit …).
         */
        var bioVani = false
        /**
         * Pri povratku u aplikaciju ponovno provjeri dozvolu.
         *
         * Upit se pokreće tek na ON_RESUME: na ON_START ga Android odbaci jer se aktivnost još vraća u
         * prvi plan. Nakon trajnog odbijanja pokuša se ponovno jer je u postavkama možda odabrano
         * „Pitaj svaki put”; ako je i dalje „Ne dopusti”, Android odmah vrati odbijanje bez prozora.
         */
        val promatrac = LifecycleEventObserver { _, dogadjaj ->
            when (dogadjaj) {
                Lifecycle.Event.ON_STOP -> bioVani = true
                Lifecycle.Event.ON_RESUME -> {
                    /** Vraća li se korisnik nakon stvarnog izlaska iz aplikacije. */
                    val povratak = bioVani
                    bioVani = false
                    when {
                        stanje == StanjeDozvole.ODOBRENO -> {}
                        izvor.imaPristup(context) -> stanje = StanjeDozvole.ODOBRENO
                        povratak && stanje == StanjeDozvole.TRAJNO_ODBIJENO -> traziDozvolu()
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(promatrac)
        onDispose { lifecycleOwner.lifecycle.removeObserver(promatrac) }
    }

    when (stanje) {
        StanjeDozvole.ODOBRENO -> sadrzaj(traziDozvolu)
        StanjeDozvole.PROVJERA -> Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }
        StanjeDozvole.ODBIJENO, StanjeDozvole.TRAJNO_ODBIJENO -> DozvolaOdbijenaEkran(
            ikona = izvor.ikona,
            objasnjenje = izvor.objasnjenjeDozvole,
            moziPitatiPonovno = stanje == StanjeDozvole.ODBIJENO,
            onPostavke = { context.otvoriPostavkeAplikacije() },
            onPonovno = traziDozvolu,
            onOdustani = onOdustani,
        )
    }
}

/**
 * Smije li Android još prikazati upit za dozvolu nakon odbijanja.
 *
 * @param dozvola naziv Android dozvole
 * @return true ako se dozvola može ponovno tražiti
 */
private fun Context.trebaObjasnjenje(dozvola: String): Boolean =
    nadjiActivity()?.shouldShowRequestPermissionRationale(dozvola) ?: false

/**
 * Pronađe aktivnost u kojoj se context nalazi.
 *
 * @return aktivnost ili null ako je nema
 */
private fun Context.nadjiActivity(): Activity? {
    /** Context koji se trenutno provjerava. */
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Otvori sistemske postavke ove aplikacije. */
private fun Context.otvoriPostavkeAplikacije() {
    /** Zahtjev za otvaranje postavki aplikacije. */
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData(Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent)
}
