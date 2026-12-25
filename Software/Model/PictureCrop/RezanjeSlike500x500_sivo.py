"""RezanjeSlika – rezanje na isječke 500 x 500 + pretvaranje u CRNO-BIJELO (sive tonove).

Kopija RezanjeSlike500x500_boja.py. Rezanje i razvrstavanje su POTPUNO ISTI kao kod 500 x 500 u boji
(udio bijele se računa na isječku u boji), pa u crno-bijelom skupu završe točno isti isječci
u istim folderima. Jedina razlika: isječak se prije spremanja pretvori u sive tonove
(cv2.COLOR_BGR2GRAY, Y = 0,299 R + 0,587 G + 0,114 B) i sprema kao jednokanalni JPEG.
Pokus: koliko točnosti model izgubi kad ne vidi boju drva (samo teksturu: godove, pore, zrake).


Svaku obrađenu sliku reže na isječke VELICINA x VELICINA px BEZ preklapanja, od gornjeg
lijevog kuta s korakom VELICINA. Nepotpun zadnji isječak u retku/stupcu se popuni bijelom
bojom do pune veličine (npr. širina 800 -> isječak 1: px 0–499, isječak 2: px 500–799 +
200 px bijele). Isječci s VIŠE od 50 % bijelih piksela idu u <drvo>_manjeOd50Posto/,
ostali u <drvo>_dobraSlika/. Ulazne slike se samo čitaju, nikad ne mijenjaju.

Samostalno pokretanje (iz foldera cijeli_python_kod/, slika po slika, bez paralelizma):
    python3 RezanjeSlika/RezanjeSlike500x500_sivo.py harder_img
    python3 RezanjeSlika/RezanjeSlike500x500_sivo.py harder_img --ulazna-faza faza3_trake/v1
    python3 RezanjeSlika/RezanjeSlike500x500_sivo.py eu_orah --preskoci-postojece

Argument je ime foldera drva (ulaz = slike/ zadnje gotove faze: 4 -> 3 -> 2 -> 1) ili
putanja do foldera sa slikama.

Funkcije za glavnu skriptu obrade (obrada_slika/obradi_full_obradu_slika.py; ona koristi original):
    obradi_folder(ulaz, izlaz) -> sažetak (dict)
    je_gotovo(izlaz, ulaz)     -> True ako je folder u potpunosti obrađen

Izlaz: REZANJE_SLIKA_SIVO_DIR (iz .env)/<verzija>/<drvo>/
    <drvo>_dobraSlika/      – isječci s najviše 50 % bijele
    <drvo>_manjeOd50Posto/  – isječci s više od 50 % bijele
    pregled/                – umanjena slika s mrežom isječaka (zeleno = dobra, crveno = manje od 50 %)
    izvjestaj.csv, izvjestaj.json – po slici: dimenzije, broj isječaka, udio bijele po isječku
    gotovo.json             – oznaka da je folder u potpunosti obrađen
Ime isječka: <ime slike>_r<red>_c<stupac>.jpg (red 0 = gore, stupac 0 = lijevo).
Sve je deterministički.
"""
from __future__ import annotations

import argparse
import csv
import gc
import json
import os
import re
import sys
import time
import traceback

import cv2
import numpy as np

#: Oznaka u sažetku; folder rezultata je REZANJE_SLIKA_SIVO_DIR.
FAZA = "RezanjeSlika_sivo"
#: Zadana verzija izlaza.
VERSION = "v1"

#: Stranica isječka (px).
VELICINA = 500
#: Piksel je bijel ako su sva tri kanala >= ovoga (JPEG nije uvijek 255).
PRAG_BIJELE_PX = 240
#: Više od ovoga bijelo -> <drvo>_manjeOd50Posto.
MAX_UDIO_BIJELE = 0.50
#: Sufiks foldera isječaka s dovoljno drva.
SUFIKS_DOBRA = "_dobraSlika"
#: Sufiks foldera isječaka s previše bijele.
SUFIKS_BIJELA = "_manjeOd50Posto"
#: Kvaliteta spremljenih isječaka (kao i u ostalim fazama).
JPEG_KVALITETA = 95
#: Najveća stranica pregledne slike (px).
PREGLED_MAX = 1400

#: Prethodne faze, od zadnje prema prvoj (faza 4 se za sada preskače – nema rezultata).
PRETHODNE_FAZE = ["faza4_tekst", "faza3_trake", "faza2_naljepnice", "faza1_pozadina"]

#: Dodaje cijeli_python_kod/, gdje je putanje.py.
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from putanje import putanja  # noqa: E402

#: Rezultati ranijih koraka obrade (ulazne slike).
REZULTATI = putanja("REZULTATI_OBRADE_DIR")
#: Kamo se spremaju isječci: <verzija>/<drvo>/.
IZLAZ_ISJECAKA = putanja("REZANJE_SLIKA_SIVO_DIR")
#: Podržani nastavci slika.
EXTS = (".jpg", ".jpeg", ".png", ".tif", ".tiff", ".bmp")
#: Stupci datoteke izvjestaj.csv.
REPORT_KEYS = ["slika", "status", "sirina", "visina", "redova", "stupaca", "isjecaka",
               "dobrih", "manje_od_50", "udio_bijele_slika", "vrijeme_s", "biljeske"]


def _verzija_kljuc(v):
    """Ključ za prirodno sortiranje verzija: 'v10' > 'v9' > 'v2'.

    :param v: ime verzije
    :return: ključ za sortiranje; imena koja nisu verzije dolaze prva
    """
    #: Rezultat usporedbe imena s oblikom vN.
    m = re.fullmatch(r"v(\d+)", v)
    return (1, int(m.group(1)), v) if m else (0, 0, v)


def nadji_ulaz(drvo):
    """Za ime drva pronađe slike/ zadnje gotove faze (najviša verzija s gotovo.json).

    :param drvo: ime foldera drva
    :return: putanja foldera sa slikama ili None
    """
    for faza in PRETHODNE_FAZE:
        #: Folder rezultata trenutne faze.
        d = os.path.join(REZULTATI, faza)
        if not os.path.isdir(d):
            continue
        for v in sorted(os.listdir(d), key=_verzija_kljuc, reverse=True):
            #: Folder drva u trenutnoj verziji.
            p = os.path.join(d, v, drvo)
            if os.path.exists(os.path.join(p, "gotovo.json")) and os.path.isdir(os.path.join(p, "slike")):
                return os.path.join(p, "slike")
    return None


def resolve_input(path, ulazna_faza=None):
    """Odredi ulazni folder: ime drva (npr. 'harder_img') -> slike/ zadane ili zadnje gotove faze;
    inače se argument uzima kao putanja do foldera sa slikama.

    :param path: ime drva ili apsolutna/relativna putanja
    :param ulazna_faza: npr. "faza3_trake/v1" (None = zadnja gotova faza)
    :return: putanja foldera sa slikama
    """
    if os.sep not in path.strip(os.sep):
        if ulazna_faza:
            #: Folder sa slikama za zadano ime drva.
            p = os.path.join(REZULTATI, ulazna_faza, path, "slike")
            if not os.path.isdir(p):
                raise SystemExit(f"Ne postoji ulaz {p}")
            return p
        p = nadji_ulaz(path)
        if p:
            return p
    return os.path.abspath(path)


def ime_drva(ulaz):
    """Ime drva iz putanje: .../<faza>/<verzija>/<drvo>/slike -> <drvo>; inače ime foldera.

    :param ulaz: putanja ulaznog foldera
    :return: ime drva
    """
    #: Normalizirana putanja, bez završnog foldera slike/.
    p = os.path.normpath(ulaz)
    if os.path.basename(p) == "slike":
        p = os.path.dirname(p)
    return os.path.basename(p)


def default_output(ulaz, verzija=VERSION):
    """Zadani izlazni folder za ulaz: IZLAZ_ISJECAKA/<verzija>/<drvo>.

    :param ulaz: putanja ulaznog foldera
    :param verzija: verzija izlaza
    :return: putanja izlaznog foldera
    """
    return os.path.join(IZLAZ_ISJECAKA, verzija, ime_drva(ulaz))


def folderi_isjecaka(out):
    """Folderi za dobre i za previše bijele isječke; ime je <ime izlaznog foldera = drvo> + sufiks.

    :param out: izlazni folder drva
    :return: (folder dobrih, folder bijelih)
    """
    #: Ime drva (ime izlaznog foldera).
    drvo = os.path.basename(os.path.normpath(out))
    return (os.path.join(out, drvo + SUFIKS_DOBRA), os.path.join(out, drvo + SUFIKS_BIJELA))


def list_images(folder):
    """Popis slika u folderu, sortiran po imenu, bez skrivenih datoteka.

    :param folder: folder sa slikama
    :return: lista imena datoteka
    """
    return sorted(f for f in os.listdir(folder)
                  if f.lower().endswith(EXTS) and not f.startswith("."))


def izrezi(img, vel=VELICINA):
    """Generator isječaka bez preklapanja; nepotpuni isječak na desnom/donjem rubu popunjen je bijelom.

    Svaki element je (red, stupac, y, x, isječak vel x vel, broj originalnih piksela).

    :param img: slika u boji (BGR)
    :param vel: stranica isječka u pikselima
    """
    #: Visina i širina slike.
    h, w = img.shape[:2]
    for r, y in enumerate(range(0, h, vel)):
        for c, x in enumerate(range(0, w, vel)):
            #: Dio slike koji pokriva isječak (na rubu može biti manji).
            dio = img[y:y + vel, x:x + vel]
            if dio.shape[0] == vel and dio.shape[1] == vel:
                #: Isječak pune veličine.
                isj = dio.copy()
            else:
                isj = np.full((vel, vel, 3), 255, np.uint8)
                isj[:dio.shape[0], :dio.shape[1]] = dio
            yield r, c, y, x, isj, dio.shape[0] * dio.shape[1]


def udio_bijele(isj):
    """Udio piksela kojima su sva tri kanala >= PRAG_BIJELE_PX (popuna se računa kao bijela).

    :param isj: isječak u boji
    :return: udio bijelih piksela (0–1)
    """
    return float((isj.min(axis=2) >= PRAG_BIJELE_PX).mean())


def obrisi_stare_isjecke(stem, folderi):
    """Ponovna obrada slike: makni njezine stare isječke iz oba foldera (isječak je mogao promijeniti
    folder ako se promijenio prag).

    :param stem: ime slike bez nastavka
    :param folderi: folderi s isječcima
    """
    #: Uzorak imena isječaka ove slike.
    pat = re.compile(re.escape(stem) + r"_r\d+_c\d+\.[A-Za-z]+$")
    for d in folderi:
        for f in os.listdir(d):
            if pat.match(f):
                _obrisi(os.path.join(d, f))


def _obrisi(path):
    """Obriše datoteku ako postoji.

    :param path: putanja datoteke
    """
    try:
        os.remove(path)
    except FileNotFoundError:
        pass


def make_preview(img, isjecci):
    """Umanjena slika s mrežom: zeleno = dobraSlika, crveno = manjeOd50Posto (+ blagi tint).

    :param img: slika na kojoj se crta mreža
    :param isjecci: popis isječaka iz obradi_sliku
    :return: pregledna slika s mrežom i postotkom bijele
    """
    #: Visina i širina slike.
    h, w = img.shape[:2]
    #: Omjer smanjenja (najviše 1).
    sc = min(1.0, PREGLED_MAX / max(h, w))
    #: Pregledna slika.
    pv = cv2.resize(img, None, fx=sc, fy=sc, interpolation=cv2.INTER_AREA) if sc < 1 else img.copy()
    #: Kopija s obojenim isječcima za blagi tint.
    tint = pv.copy()
    for t in isjecci:
        #: Gornji lijevi kut isječka na preglednoj slici.
        x0, y0 = int(round(t["x"] * sc)), int(round(t["y"] * sc))
        #: Desni rub isječka na preglednoj slici.
        x1 = int(round(min(t["x"] + VELICINA, w) * sc)) - 1
        #: Donji rub isječka na preglednoj slici.
        y1 = int(round(min(t["y"] + VELICINA, h) * sc)) - 1
        #: Boja isječka (BGR): zelena za dobar, crvena za previše bijele.
        boja = (60, 190, 60) if t["folder"] == "dobra" else (50, 50, 230)
        cv2.rectangle(tint, (x0, y0), (x1, y1), boja, -1)
    pv = cv2.addWeighted(pv, 0.75, tint, 0.25, 0)
    for t in isjecci:
        x0, y0 = int(round(t["x"] * sc)), int(round(t["y"] * sc))
        x1 = int(round(min(t["x"] + VELICINA, w) * sc)) - 1
        y1 = int(round(min(t["y"] + VELICINA, h) * sc)) - 1
        boja = (40, 160, 40) if t["folder"] == "dobra" else (40, 40, 220)
        cv2.rectangle(pv, (x0, y0), (x1, y1), boja, 2)
        if x1 - x0 > 40 and y1 - y0 > 18:
            cv2.putText(pv, f"{round(100 * t['bijelo'])}%", (x0 + 4, y0 + 16),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.45, boja, 1, cv2.LINE_AA)
    return pv


def obradi_sliku(img, stem, folderi):
    """Izreže sliku i spremi isječke u odgovarajuće foldere. Udio bijele računa se na isječku u boji, a
    sprema se isječak u sivim tonovima.

    :param img: slika u boji (BGR)
    :param stem: ime slike bez nastavka
    :param folderi: (folder dobrih, folder bijelih)
    :return: popis isječaka (dict)
    """
    #: Folder dobrih i folder previše bijelih isječaka.
    dobra_dir, bijela_dir = folderi
    #: Podaci o izrezanim isječcima.
    isjecci = []
    for r, c, y, x, isj, orig_px in izrezi(img):
        #: Udio bijele u isječku.
        b = udio_bijele(isj)
        #: Oznaka foldera u koji isječak ide.
        folder = "manje_od_50" if b > MAX_UDIO_BIJELE else "dobra"
        #: Ime datoteke isječka.
        ime = f"{stem}_r{r:02d}_c{c:02d}.jpg"
        #: Isječak u sivim tonovima – jedini dodatak u odnosu na verziju u boji (3 kanala -> 1
        #: kanal).
        sivo = cv2.cvtColor(isj, cv2.COLOR_BGR2GRAY)
        cv2.imwrite(os.path.join(bijela_dir if folder == "manje_od_50" else dobra_dir, ime),
                    sivo, [cv2.IMWRITE_JPEG_QUALITY, JPEG_KVALITETA])
        isjecci.append(dict(ime=ime, red=r, stupac=c, x=x, y=y, folder=folder,
                            bijelo=round(b, 4),
                            popuna=round(1 - orig_px / (VELICINA * VELICINA), 4)))
    return isjecci


def _write_reports(out, rows):
    """Zapiše izvještaj o slikama u izvjestaj.json i izvjestaj.csv.

    :param out: izlazni folder
    :param rows: podaci po slici (ime slike -> red izvještaja)
    """
    #: Redovi izvještaja sortirani po imenu slike.
    allrows = [rows[k] for k in sorted(rows)]
    with open(os.path.join(out, "izvjestaj.json"), "w") as fh:
        json.dump(allrows, fh, ensure_ascii=False, indent=1)
    with open(os.path.join(out, "izvjestaj.csv"), "w", newline="") as fh:
        #: Pisač CSV datoteke.
        wr = csv.DictWriter(fh, REPORT_KEYS, extrasaction="ignore")
        wr.writeheader()
        for r in allrows:
            wr.writerow(r)


def je_gotovo(izlaz, ulaz):
    """Folder je gotov ako postoji gotovo.json i u izvještaju je svaka ulazna slika obrađena.

    :param izlaz: izlazni folder
    :param ulaz: folder s ulaznim slikama
    :return: True ako je folder u potpunosti obrađen
    """
    if not os.path.exists(os.path.join(izlaz, "gotovo.json")):
        return False
    #: Putanja datoteke izvjestaj.json.
    rep = os.path.join(izlaz, "izvjestaj.json")
    if not os.path.exists(rep) or not os.path.isdir(ulaz):
        return False
    #: Imena uspješno izrezanih slika.
    ok = {r["slika"] for r in json.load(open(rep)) if r.get("status") == "izrezano"}
    return all(f in ok for f in list_images(ulaz))


def obradi_folder(ulaz, izlaz=None, verzija=VERSION, samo=None, preskoci_postojece=False,
                  ispis=True, ulazna_faza=None):
    """Izreže sve slike iz foldera `ulaz` jednu po jednu i spremi isječke u `izlaz`. Na kraju zapiše
    `gotovo.json` ako su obrađene sve slike.

    Puna ponovna obrada (bez `samo` i `preskoci_postojece`) počinje od praznih foldera, da ne ostanu
    stari isječci. Skrivene datoteke se pritom ne brišu; ._* (macOS na vanjskom disku) nestanu same.

    :param ulaz: ime drva ili putanja do foldera sa slikama
    :param izlaz: izlazni folder (None = zadani)
    :param verzija: verzija izlaza
    :param samo: obradi samo ove datoteke (None = sve)
    :param preskoci_postojece: True = preskoči već izrezane slike
    :param ispis: True = ispisuj napredak
    :param ulazna_faza: npr. "faza3_trake/v1" (None = zadnja gotova faza)
    :return: sažetak obrade (dict)
    """
    ulaz = resolve_input(ulaz, ulazna_faza)
    if not os.path.isdir(ulaz):
        raise SystemExit(f"Ulazni folder ne postoji: {ulaz}")
    #: Izlazni folder.
    out = izlaz or default_output(ulaz, verzija)
    #: Folder dobrih i folder previše bijelih isječaka.
    folderi = folderi_isjecaka(out)
    for d in (*folderi, os.path.join(out, "pregled")):
        os.makedirs(d, exist_ok=True)
    #: Datoteka koja označava da je folder gotov.
    done_marker = os.path.join(out, "gotovo.json")
    if os.path.exists(done_marker):
        os.remove(done_marker)

    #: Slike koje se obrađuju.
    files = list_images(ulaz)
    if samo:
        files = [f for f in files if f in samo or os.path.splitext(f)[0] in samo]
    #: Putanja datoteke izvjestaj.json.
    rep_path = os.path.join(out, "izvjestaj.json")
    #: Podaci po slici (ime slike -> red izvještaja).
    rows = {}
    if os.path.exists(rep_path):
        rows = {r["slika"]: r for r in json.load(open(rep_path))}
    if not preskoci_postojece and not samo:
        for d in folderi:
            for f in os.listdir(d):
                if not f.startswith("."):
                    _obrisi(os.path.join(d, f))
        rows = {}

    #: Vrijeme početka cijele obrade.
    t_all = time.time()
    for i, f in enumerate(files):
        #: Ime slike bez nastavka.
        stem = os.path.splitext(f)[0]
        if preskoci_postojece and rows.get(f, {}).get("status") == "izrezano":
            continue
        #: Vrijeme početka obrade slike.
        t0 = time.time()
        #: Red izvještaja za trenutnu sliku.
        row = {"slika": f}
        #: Učitana slika (None dok se ne učita).
        img = None
        try:
            obrisi_stare_isjecke(stem, folderi)
            img = cv2.imread(os.path.join(ulaz, f), cv2.IMREAD_COLOR)
            if img is None:
                raise RuntimeError("slika se ne može učitati")
            #: Visina i širina slike.
            h, w = img.shape[:2]
            #: Isječci izrezani iz slike.
            isjecci = obradi_sliku(img, stem, folderi)
            #: Siva slika u 3 kanala, da se na njoj može crtati mreža u boji.
            siva3 = cv2.cvtColor(cv2.cvtColor(img, cv2.COLOR_BGR2GRAY), cv2.COLOR_GRAY2BGR)
            cv2.imwrite(os.path.join(out, "pregled", stem + ".jpg"), make_preview(siva3, isjecci),
                        [cv2.IMWRITE_JPEG_QUALITY, 88])
            #: Broj dobrih isječaka.
            dobrih = sum(t["folder"] == "dobra" for t in isjecci)
            row.update(status="izrezano", sirina=w, visina=h,
                       redova=-(-h // VELICINA), stupaca=-(-w // VELICINA),
                       isjecaka=len(isjecci), dobrih=dobrih, manje_od_50=len(isjecci) - dobrih,
                       udio_bijele_slika=round(float((img.min(axis=2) >= PRAG_BIJELE_PX).mean()), 4),
                       biljeske="" if dobrih else "nijedan isječak nema barem 50 % drva",
                       isjecci=isjecci)
        except Exception as e:
            traceback.print_exc()
            row.update(status="fail", isjecaka=0, dobrih=0, manje_od_50=0, biljeske=f"greška: {e}")
        row["vrijeme_s"] = round(time.time() - t0, 2)
        rows[f] = row
        if ispis:
            print(f"[{i + 1}/{len(files)}] {f}: {row['status']} {row.get('isjecaka', 0)} isječaka "
                  f"(dobrih {row.get('dobrih', 0)}, manje od 50 % {row.get('manje_od_50', 0)}) "
                  f"{row['vrijeme_s']}s {row.get('biljeske', '')}", flush=True)
        if (i + 1) % 25 == 0:
            _write_reports(out, rows)
        del img
        gc.collect()

    _write_reports(out, rows)
    #: Sve slike u ulaznom folderu.
    all_files = list_images(ulaz)
    #: Slike koje nisu uspješno izrezane.
    missing = [f for f in all_files if rows.get(f, {}).get("status") != "izrezano"]
    #: Sažetak obrade (sprema se u gotovo.json).
    summary = dict(faza=FAZA, verzija=verzija, ulaz=ulaz, izlaz=out, slika=len(all_files),
                   obradjeno=len(all_files) - len(missing), nedostaje=missing[:50],
                   neuspjelo=sum(r.get("status") == "fail" for r in rows.values()),
                   sumnjivo=sum(r.get("status") == "izrezano" and not r.get("dobrih")
                                for r in rows.values()),
                   isjecaka=sum(r.get("isjecaka", 0) for r in rows.values()),
                   dobrih=sum(r.get("dobrih", 0) for r in rows.values()),
                   manje_od_50=sum(r.get("manje_od_50", 0) for r in rows.values()),
                   folder_dobrih=folderi[0], folder_manje_od_50=folderi[1],
                   vrijeme_s=round(time.time() - t_all, 1),
                   zavrseno=time.strftime("%Y-%m-%d %H:%M:%S"))
    if not missing and not samo:
        with open(done_marker, "w") as fh:
            json.dump(summary, fh, ensure_ascii=False, indent=1)
    if ispis:
        print(f"gotovo: {summary['obradjeno']}/{summary['slika']} slika, {summary['isjecaka']} isječaka "
              f"(dobrih {summary['dobrih']}, manje od 50 % {summary['manje_od_50']}) "
              f"u {summary['vrijeme_s']:.0f}s -> {out}")
    return summary


def main():
    """Pročita argumente naredbenog retka i obradi zadane foldere jedan po jedan."""
    #: Čitač argumenata naredbenog retka.
    ap = argparse.ArgumentParser(description="RezanjeSlika – rezanje na isječke 500 x 500 i pretvaranje u crno-bijelo")
    ap.add_argument("folderi", nargs="+", help="ime foldera drva ili putanja do slika")
    ap.add_argument("--verzija", default=VERSION)
    ap.add_argument("--ulazna-faza", help="npr. faza3_trake/v1 (zadano: zadnja gotova faza)")
    ap.add_argument("--izlaz", help="izlazni folder (samo kad je zadan jedan ulazni folder)")
    ap.add_argument("--samo", nargs="*", help="obradi samo ove datoteke")
    ap.add_argument("--preskoci-postojece", action="store_true", help="nastavi prekinutu obradu")
    #: Pročitani argumenti.
    a = ap.parse_args()
    if a.izlaz and len(a.folderi) > 1:
        ap.error("--izlaz se može zadati samo uz jedan folder")
    for fol in a.folderi:
        obradi_folder(fol, a.izlaz, a.verzija, a.samo, a.preskoci_postojece, ulazna_faza=a.ulazna_faza)


if __name__ == "__main__":
    main()
