package hr.foi.smartwoodrecognition.podaci

/**
 * Svi podaci o jednoj vrsti drva (jedan zapis iz assets/drva/drva.json).
 *
 * `data class` u Kotlinu = `record` u Javi: nepromjenjiv objekt koji samo nosi podatke
 * (equals/hashCode/toString/copy dobije automatski).
 *
 * Dogovor: prazan tekst "" (ili polje koje u JSON-u ne postoji) znači da se taj dio ne prikazuje.
 */
data class InfoDrva(
    /** Ključ vrste – isti kao redak u assets/model/labels.txt (npr. "bukva"). */
    val kljuc: String,
    /** Ime datoteke referentne (hardkodirane) slike u assets/drva/slike. */
    val slika: String,
    /** Glavno ime, može imati više riječi (npr. "Američki bijeli hrast"). */
    val ime: String,
    /** Druga imena: narodna, latinska, strana … */
    val drugaImena: List<String>,
    /** Područje rasprostranjenosti (opis). */
    val rasprostranjenost: String,
    /** Opis stabla. */
    val stablo: String,
    /** Odjeljak „DRVO”. */
    val drvo: SvojstvaDrva,
    /** Odjeljak „Tehnološka svojstva”. */
    val tehnoloskaSvojstva: TehnoloskaSvojstva,
    /** Literatura iz koje su preuzeti tekstovi. */
    val izvor: String = "",
    /** Autori teksta (npr. "Jelena Trajković, Radovan Despot"). */
    val autori: String = "",
)

/** Odjeljak „DRVO”. Prazan tekst znači da se taj dio ne prikazuje. */
data class SvojstvaDrva(
    /** Obilježja vidljiva golim okom. */
    val makroskopskaObiljezja: String,
    /** Obilježja vidljiva pod mikroskopom. */
    val mikroskopskaObiljezja: String,
    /** Fizička svojstva (npr. gustoća). */
    val fizickaSvojstva: String,
    /** Mehanička svojstva. */
    val mehanickaSvojstva: String,
)

/** Odjeljak „Tehnološka svojstva”. Prazan tekst znači da se taj dio ne prikazuje. */
data class TehnoloskaSvojstva(
    /** Koliko se dobro drvo obrađuje. */
    val obradivost: String,
    /** Ponašanje drva pri sušenju. */
    val susenje: String,
    /** Trajnost drva. */
    val trajnost: String,
    /** Za što se drvo koristi. */
    val uporaba: String,
    /** Podaci o sirovini. */
    val sirovina: String,
    /** Dodatna napomena. */
    val napomena: String,
)
