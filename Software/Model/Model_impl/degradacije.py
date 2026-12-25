"""Degradacije slike – „loši uvjeti snimanja” mobitelom.

Zajednički kod za:
  • v3 trening (EfficientNetB0_ImageNet_v3_sivo_blur_svjetlina.py) – NASUMIČNE degradacije
    train isječaka (augmentacija), da model nauči prepoznati drvo i na lošoj fotografiji;
  • test robusnosti (../NakonTreniranja_dodatno_pregled/robusnost_pregled.py) – ZADANE degradacije val isječaka iste jačine za
    sve modele, da se izmjeri koliko točnost padne.

Sve funkcije primaju i vraćaju tensor float [C, H, W] s vrijednostima 0–1 (C = 1 ili 3).

| Funkcija            | Što simulira                                                       |
|---------------------|--------------------------------------------------------------------|
| gauss_blur          | mutna slika (mobitel nije izoštrio, preblizu dasci)                |
| blur_pokreta        | trešnja ruke – zamućenje u jednom smjeru                           |
| svjetlina           | pretamna (x · f) / presvijetla, isprana (1 − (1 − x) / f) slika     |
| pregoreno           | preeksponirano: svijetli dijelovi postanu čisto bijeli             |
| kontrast            | „ispran” ili pretvrd kontrast                                      |
| gama                | nelinearna svjetlina (sjene tamnije ili svjetlije, svijetlo isto)  |
| sjena               | neravnomjerno svjetlo – jedna strana isječka tamnija               |
| dodaj_sum           | šum senzora (slabo svjetlo, visok ISO)                             |
| jpeg                | jaka JPEG kompresija (slika poslana porukom, mala kvaliteta)       |
| rotacija            | zakrenut mobitel (samo za test robusnosti; v1/v2/v3 ga ionako uče) |
| mijesanje_dijelova  | DIJAGNOSTIKA, ne augmentacija – vidi dolje                         |

mijesanje_dijelova (eng. patch shuffle): isječak se razreže na mrežu k × k pločica (npr. 4 × 4 =
16 pločica od 125 × 125 px) i pločice se nasumično ispremiješaju. Sitna struktura (pore, kratke
crtice drvnih traka) ostaje unutar svake pločice, ali VELIKA struktura (dugi godovi koji se
protežu preko cijelog isječka, njihov razmak i zakrivljenost) se raspadne.
Koristi se SAMO u testu robusnosti, kao pitanje modelu: „trebaš li cijeli uzorak godova ili ti
je dovoljna sitna tekstura?”. Ako točnost malo padne → model se oslanja na sitnu teksturu;
ako jako padne → treba mu raspored godova. U trening se NE stavlja, jer bi model naučio
ignorirati godove, a oni su za vrste drva važni.
"""
from __future__ import annotations

import math

import torch
import torch.nn.functional as F
from torchvision.transforms import InterpolationMode
from torchvision.transforms.v2 import functional as TF


def gauss_blur(x, sigma):
    """Gaussovo zamućenje.

    :param x: isječak float [C, H, W] 0–1
    :param sigma: jačina u pikselima isječka (500 px): 1 = blago, 3 = jako mutno
    :return: zamućeni isječak
    """
    if sigma <= 0:
        return x
    #: Veličina jezgre: neparna, pokriva 3 sigme na svaku stranu.
    k = 2 * math.ceil(3 * sigma) + 1
    return TF.gaussian_blur(x, kernel_size=[k, k], sigma=[sigma, sigma])


def blur_pokreta(x, duljina, kut_stupnjeva):
    """Zamućenje pokretom: prosjek piksela duž crte.

    :param x: isječak float [C, H, W] 0–1
    :param duljina: duljina crte u pikselima
    :param kut_stupnjeva: kut crte u stupnjevima
    :return: zamućeni isječak
    """
    duljina = int(duljina)
    if duljina < 2:
        return x
    #: Sredina jezgre.
    c = (duljina - 1) / 2
    #: Točke duž crte, gušće od piksela da crta nema rupa.
    t = torch.linspace(-c, c, 4 * duljina)
    #: Kut crte u radijanima.
    kut = math.radians(kut_stupnjeva)
    #: Vodoravne koordinate piksela na crti.
    xs = (c + t * math.cos(kut)).round().long().clamp(0, duljina - 1)
    #: Okomite koordinate piksela na crti.
    ys = (c + t * math.sin(kut)).round().long().clamp(0, duljina - 1)
    #: Jezgra zamućenja: pikseli na crti, zbroj 1.
    jezgra = torch.zeros(duljina, duljina)
    jezgra[ys, xs] = 1.0
    jezgra /= jezgra.sum()
    #: Broj kanala isječka.
    kanali = x.shape[0]
    #: Ista jezgra za svaki kanal.
    w = jezgra.to(x.dtype).to(x.device).expand(kanali, 1, duljina, duljina)
    #: Širina dopune ruba.
    p = duljina // 2
    #: Isječak dopunjen zrcaljenim rubom.
    y = F.pad(x[None], (p, duljina - 1 - p, p, duljina - 1 - p), mode="reflect")
    return F.conv2d(y, w, groups=kanali)[0]


def svjetlina(x, faktor):
    """Potamni ili posvijetli isječak.

    Faktor < 1 je tamnije (x · faktor); faktor > 1 je svjetlije, ali bez potpunog „pregaranja”: 1 −
    (1 − x) / faktor – sve ide prema bijelom, a struktura ostaje vidljiva (isprano, kao jako svjetlo
    ili preeksponirana fotografija). Svijetlo drvo (jasen, jela) se tako ne pretvori u praznu bijelu
    plohu, koju ni čovjek ne bi prepoznao. Pravo „pregaranje” je pregoreno().

    :param x: isječak float [C, H, W] 0–1
    :param faktor: faktor svjetline (1 = bez promjene)
    :return: isječak promijenjene svjetline
    """
    if faktor <= 1:
        return (x * faktor).clamp(0, 1)
    return (1 - (1 - x) / faktor).clamp(0, 1)


def pregoreno(x, faktor):
    """Preeksponirano s rezanjem: x · faktor, sve iznad 1 postane čisto bijelo (gubi se detalj).

    :param x: isječak float [C, H, W] 0–1
    :param faktor: faktor svjetline
    :return: preeksponirani isječak
    """
    return (x * faktor).clamp(0, 1)


def kontrast(x, faktor):
    """Promijeni kontrast oko prosječne svjetline isječka.

    :param x: isječak float [C, H, W] 0–1
    :param faktor: < 1 isprano (sve sivo), > 1 tvrđi kontrast
    :return: isječak promijenjenog kontrasta
    """
    #: Prosječna svjetlina isječka.
    sredina = x.mean()
    return (sredina + (x - sredina) * faktor).clamp(0, 1)


def gama(x, g):
    """Nelinearna promjena svjetline (bijelo i crno ostaju).

    :param x: isječak float [C, H, W] 0–1
    :param g: < 1 posvijetli sjene, > 1 potamni sjene
    :return: isječak promijenjene game
    """
    return x.clamp(1e-6, 1) ** g


def sjena(x, najtamnije, kut_stupnjeva):
    """Linearni prijelaz svjetline preko isječka: s jedne strane 1, s druge `najtamnije`.

    :param x: isječak float [C, H, W] 0–1
    :param najtamnije: svjetlina najtamnije strane (0–1)
    :param kut_stupnjeva: smjer prijelaza u stupnjevima
    :return: isječak sa sjenom
    """
    #: Visina i širina isječka.
    _, h, w = x.shape
    #: Smjer prijelaza u radijanima.
    kut = math.radians(kut_stupnjeva)
    #: Koordinate piksela od -1 do 1.
    yy, xx = torch.meshgrid(torch.linspace(-1, 1, h, device=x.device),
                            torch.linspace(-1, 1, w, device=x.device), indexing="ij")
    #: Položaj piksela duž smjera prijelaza (-√2 … √2).
    smjer = xx * math.cos(kut) + yy * math.sin(kut)
    #: Položaj duž prijelaza sveden na 0 … 1.
    t = ((smjer - smjer.min()) / (smjer.max() - smjer.min())).to(x.dtype)
    return (x * (1 - (1 - najtamnije) * t)).clamp(0, 1)


def dodaj_sum(x, sigma, generator=None):
    """Doda Gaussov šum.

    :param x: isječak float [C, H, W] 0–1
    :param sigma: jačina u jedinicama 0–1 (0.02 = blago, 0.06 = jako zrnato)
    :param generator: generator slučajnih brojeva (None = zadani)
    :return: isječak sa šumom
    """
    if sigma <= 0:
        return x
    #: Standardni normalni šum veličine isječka.
    n = torch.randn(x.shape, generator=generator, dtype=x.dtype).to(x.device)
    return (x + n * sigma).clamp(0, 1)


def jpeg(x, kvaliteta):
    """Primijeni JPEG kompresiju zadane kvalitete.

    :param x: isječak float [C, H, W] 0–1
    :param kvaliteta: 1–100; 30 = vidljivi „kockasti” artefakti
    :return: isječak nakon kompresije
    """
    #: Isječak kao cijeli brojevi 0–255.
    u8 = (x.clamp(0, 1) * 255).round().to(torch.uint8)
    return TF.jpeg(u8.cpu(), quality=int(kvaliteta)).to(x.device).float() / 255.0


def rotacija(x, kut_stupnjeva):
    """Zakretanje uz zrcaljeni rub (bez crnih kutova), isto kao kod v1 augmentacije.

    :param x: isječak float [C, H, W] 0–1
    :param kut_stupnjeva: kut zakretanja u stupnjevima
    :return: zakrenuti isječak iste veličine
    """
    #: Visina i širina isječka.
    _, h, w = x.shape
    #: Širina zrcaljenog ruba.
    pad = int(0.6 * max(h, w))
    #: Isječak na većem platnu, koji se zakrene i izreže.
    y = TF.pad(x, [pad, pad, pad, pad], padding_mode="reflect")
    y = TF.rotate(y, kut_stupnjeva, interpolation=InterpolationMode.BILINEAR)
    return TF.center_crop(y, [h, w])


def mijesanje_dijelova(x, k, generator=None):
    """Razreže isječak na k × k pločica i ispremiješa ih (DIJAGNOSTIKA, ne augmentacija). Ako se
    veličina ne može podijeliti s k, rezultat se rastegne na izvornu veličinu.

    :param x: isječak float [C, H, W] 0–1
    :param k: broj pločica po stranici
    :param generator: generator slučajnih brojeva (None = zadani)
    :return: isječak s ispremiješanim pločicama
    """
    #: Broj kanala, visina i širina isječka.
    c, h, w = x.shape
    #: Visina i širina pločice.
    ph, pw = h // k, w // k
    x = x[:, :ph * k, :pw * k]
    #: Isječak razrezan na pločice oblika [k · k, C, ph, pw].
    plocice = x.reshape(c, k, ph, k, pw).permute(1, 3, 0, 2, 4).reshape(k * k, c, ph, pw)
    plocice = plocice[torch.randperm(k * k, generator=generator)]
    #: Isječak ponovno složen iz ispremiješanih pločica.
    y = plocice.reshape(k, k, c, ph, pw).permute(2, 0, 3, 1, 4).reshape(c, ph * k, pw * k)
    if (ph * k, pw * k) != (h, w):
        y = TF.resize(y, [h, w], antialias=True)
    return y


#: Nasumične degradacije za v3 trening: 4 NEOVISNE skupine promjena.
#:
#: Svaka skupina se za svaki isječak (u svakoj epohi iznova) uključi s vjerojatnošću p, neovisno o
#: ostalima, pa model vidi SVE kombinacije: ništa, samo jednu, bilo koje dvije, tri ili sve četiri.
#: 1) stupnjevi – kut 0–360°, perspektiva, zoom (radi se u v3 skripti, p_stupnjevi)
#: 2) blur – Gauss ili pokret (trešnja ruke)
#: 3) svjetlina – svjetlina (+ ponekad kontrast, gama, sjena)
#: 4) šum – šum senzora (+ ponekad JPEG kompresija)
#:
#: Uz p = 0,5 za svaku skupinu: 0 promjena 6,25 %, 1 promjena 25 %, 2 promjene 37,5 %, 3 promjene 25
#: %, sve 4 promjene 6,25 % isječaka. Zrcaljenje (vodoravno/okomito) je uvijek nasumično 50 % – ne
#: kvari sliku, samo je okrene. Raspon jačina je „loša, ali još upotrebljiva fotografija”; jače
#: mjeri test robusnosti.
V3_POSTAVKE = dict(
    #: Vjerojatnost skupine 1 – koristi je v3 skripta (geometrija).
    p_stupnjevi=0.5,
    #: Vjerojatnost skupine 2.
    p_blur=0.5,
    #: Vjerojatnost skupine 3.
    p_svjetlina=0.5,
    #: Vjerojatnost skupine 4.
    p_sum=0.5,
    #: Unutar blura: koliko je zamućenje pokretom (ostalo Gauss).
    blur_pokreta_udio=0.25,
    #: Raspon Gaussove sigme (px).
    blur_sigma=(0.5, 3.0),
    #: Raspon duljine crte pokreta (px).
    blur_pokreta_duljina=(5, 21),
    #: Raspon faktora svjetline (log-jednoliko, 1 je u sredini).
    svjetlina=(0.45, 1.6),
    #: Unutar skupine svjetlina: vjerojatnost i raspon kontrasta.
    kontrast_p=0.5, kontrast=(0.6, 1.4),
    #: Unutar skupine svjetlina: vjerojatnost i raspon game.
    gama_p=0.3, gama=(0.7, 1.5),
    #: Unutar skupine svjetlina: vjerojatnost sjene i raspon svjetline najtamnije strane isječka.
    sjena_p=0.3, sjena=(0.5, 0.9),
    #: Unutar skupine šum: raspon jačine šuma.
    sum_sigma=(0.01, 0.05),
    #: Unutar skupine šum: vjerojatnost i raspon kvalitete JPEG kompresije.
    jpeg_p=0.3, jpeg_kvaliteta=(30, 90),
)


def _u(a, b):
    """Nasumičan broj, jednoliko raspoređen između a i b.

    :param a: donja granica
    :param b: gornja granica
    :return: nasumičan broj
    """
    return a + (b - a) * float(torch.rand(()))


def _p(p):
    """Nasumična odluka sa zadanom vjerojatnošću.

    :param p: vjerojatnost (0–1)
    :return: True s vjerojatnošću p
    """
    return float(torch.rand(())) < p


def nasumicne_degradacije(x, P=V3_POSTAVKE, popis=None):
    """Skupine 2–4 (blur, svjetlina, šum) za jedan train isječak; svaka neovisno s vjerojatnošću p.

    Redoslijed prati nastanak fotografije: zamućenje (leća/ruka) → svjetlo (ekspozicija, sjena) →
    šum senzora → JPEG kompresija pri spremanju.

    :param x: isječak float [C, H, W] 0–1
    :param P: vjerojatnosti i rasponi jačina (kao V3_POSTAVKE)
    :param popis: lista u koju se upišu imena primijenjenih skupina (za prikaz primjera) ili None
    :return: isječak s primijenjenim degradacijama
    """
    popis = [] if popis is None else popis
    if _p(P["p_blur"]):
        if _p(P["blur_pokreta_udio"]):
            x = blur_pokreta(x, round(_u(*P["blur_pokreta_duljina"])), _u(0, 180))
            popis.append("blur pokreta")
        else:
            x = gauss_blur(x, _u(*P["blur_sigma"]))
            popis.append("blur")
    if _p(P["p_svjetlina"]):
        #: Donja i gornja granica faktora svjetline.
        lo, hi = P["svjetlina"]
        #: Nasumični faktor svjetline (log-jednoliko).
        f = math.exp(_u(math.log(lo), math.log(hi)))
        x = svjetlina(x, f)
        #: Opis promjena unutar skupine svjetlina.
        dio = [f"svjetlina ×{f:.2f}"]
        if _p(P["kontrast_p"]):
            x = kontrast(x, _u(*P["kontrast"]))
            dio.append("kontrast")
        if _p(P["gama_p"]):
            x = gama(x, _u(*P["gama"]))
            dio.append("gama")
        if _p(P["sjena_p"]):
            x = sjena(x, _u(*P["sjena"]), _u(0, 360))
            dio.append("sjena")
        popis.append(" + ".join(dio))
    if _p(P["p_sum"]):
        x = dodaj_sum(x, _u(*P["sum_sigma"]))
        popis.append("šum")
        if _p(P["jpeg_p"]):
            x = jpeg(x, round(_u(*P["jpeg_kvaliteta"])))
            popis.append("JPEG")
    return x.clamp(0, 1)


def uvjeti_robusnosti():
    """Zadani uvjeti za test robusnosti. Jačine idu i IZVAN raspona v3 treninga, da se vidi gdje model
    „puca”.

    :return: lista (ime, opis, funkcija(x, generator) -> x)
    """
    #: Svi uvjeti, od slike bez promjene do kombinacije više degradacija.
    U = [
        ("original", "bez promjene", lambda x, g: x),
        ("blur_s1", "Gauss blur σ = 1 px (blago mutno)", lambda x, g: gauss_blur(x, 1.0)),
        ("blur_s2", "Gauss blur σ = 2 px (mutno)", lambda x, g: gauss_blur(x, 2.0)),
        ("blur_s4", "Gauss blur σ = 4 px (jako mutno, izvan v3 treninga)", lambda x, g: gauss_blur(x, 4.0)),
        ("blur_s8", "Gauss blur σ = 8 px (ekstremno mutno)", lambda x, g: gauss_blur(x, 8.0)),
        ("pokret_15", "zamućenje pokretom 15 px, 30°", lambda x, g: blur_pokreta(x, 15, 30)),
        ("tamno_05", "svjetlina × 0.5 (tamno)", lambda x, g: svjetlina(x, 0.5)),
        ("tamno_03", "svjetlina × 0.3 (jako tamno, izvan v3 treninga)", lambda x, g: svjetlina(x, 0.3)),
        ("svijetlo_15", "svjetlina × 1.5 (svijetlo)", lambda x, g: svjetlina(x, 1.5)),
        ("svijetlo_20", "svjetlina × 2.0 (presvijetlo, izvan v3 treninga)", lambda x, g: svjetlina(x, 2.0)),
        ("pregoreno_13", "pregoreno: × 1.3 s rezanjem na bijelo (gubi se detalj)", lambda x, g: pregoreno(x, 1.3)),
        ("kontrast_05", "kontrast × 0.5 (isprano)", lambda x, g: kontrast(x, 0.5)),
        ("sjena_05", "sjena: jedna strana 50 % svjetline", lambda x, g: sjena(x, 0.5, 45)),
        ("sum_003", "šum σ = 0.03", lambda x, g: dodaj_sum(x, 0.03, g)),
        ("sum_008", "šum σ = 0.08 (izvan v3 treninga)", lambda x, g: dodaj_sum(x, 0.08, g)),
        ("jpeg_20", "JPEG kvaliteta 20", lambda x, g: jpeg(x, 20)),
        ("rot_45", "rotacija 45°", lambda x, g: rotacija(x, 45)),
        ("mijesano_2", "pomiješani dijelovi 2 × 2 (dijagnostika)", lambda x, g: mijesanje_dijelova(x, 2, g)),
        ("mijesano_4", "pomiješani dijelovi 4 × 4 (dijagnostika)", lambda x, g: mijesanje_dijelova(x, 4, g)),
        ("mutno_tamno", "kombinacija: blur σ 2 + svjetlina × 0.5 + šum 0.03",
         lambda x, g: dodaj_sum(svjetlina(gauss_blur(x, 2.0), 0.5), 0.03, g)),
    ]
    return U
