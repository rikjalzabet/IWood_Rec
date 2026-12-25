"""IZVOZ konačnog modela (PyTorch .pt) u LiteRT (.tflite) za Android + PROVJERA da daje iste brojeve.

Što radi:
  1. učita najbolji_model.pt (EfficientNet-B0 ImageNet v3 sivo, 500 x 500) iz KONACNI_MODEL_DIR (.env);
  2. zamota ga za mobitel (ModelZaMobitel):
        ulaz  [1, 500, 500, 1] float32, sivi pikseli 0–255 (NHWC – kao slika na Androidu)
        izlaz [1, 6] vjerojatnosti (softmax je u modelu), redoslijed kao labels.txt
     Normalizacija (ImageNet sredina/std) i sivo -> 3 kanala su U modelu – aplikacija šalje
     samo sive piksele 0–255;
  3. pretvori ga s litert_torch u litert/drvo_model.tflite (float32, ~16 MB);
  4. PROVJERA: isti ulazi kroz PyTorch i kroz .tflite (LiteRT interpreter) -> razlika
     vjerojatnosti mora biti < 0,01, a predviđena vrsta ista. Ulazi su nasumični šum i, ako
     postoje, stvarni val/test isječci iz RezanjeSlika;
  5. spremi referentne isječke (litert/referenca/*.png + referenca.json) – isti isječci u
     Android testu moraju dati iste vjerojatnosti.

Izlaz: LITERT_IZLAZ_DIR (iz .env; zadano konacni_model/litert/)
    drvo_model.tflite    ← ide u Android projekt: app/src/main/assets/
    labels.txt           ← ide u Android projekt: app/src/main/assets/
    model_info.json      ← ulaz/izlaz/prag (ugovor između Pythona i aplikacije)
    provjera.json        ← rezultat provjere
    referenca/           ← 6 isječaka (PNG, bez gubitka) + referenca.json s vjerojatnostima

Potrebno (u ZASEBNOM env-u, da se ne pokvari env za trening):
    python3 -m venv .venv_izvoz
    source .venv_izvoz/bin/activate
    pip install litert-torch torchvision ai-edge-litert pillow numpy

Pokretanje (iz foldera cijeli_python_kod/; .venv_izvoz je u claude_ai_dipl/):
    python3 konacni_model/izvezi_litert.py                  # izvoz + provjera
    python3 konacni_model/izvezi_litert.py --samo-provjera  # samo provjera postojećeg .tflite
    python3 konacni_model/izvezi_litert.py --isjecci <folder>   # drugi folder s isječcima

U Google Colabu: uploadati ovu skriptu, putanje.py, najbolji_model.pt, labels.txt, model_info.json
i podjela.csv u isti folder, napraviti .env s KONACNI_MODEL_DIR=. i LITERT_IZLAZ_DIR=litert
pa `!python izvezi_litert.py`. Isječaka tamo nema, pa se provjera
radi samo na nasumičnim ulazima (to je dovoljno za potvrdu izvoza; referentni isječci se onda
naprave kasnije na Macu sa --samo-provjera).

Paket se do 2026. zvao ai-edge-torch (import ai_edge_torch); sada je litert-torch (import litert_torch).
"""
from __future__ import annotations

import argparse
import csv
import json
import os
import re
import shutil
import sys
import time

import numpy as np
import torch
import torch.nn as nn
import torchvision

#: Apsolutna putanja foldera u kojem je ova skripta.
OVDJE = os.path.dirname(os.path.abspath(__file__))
#: putanje.py je u cijeli_python_kod/, a u Colabu uz ovu skriptu – zato se dodaju oba foldera.
sys.path.insert(0, os.path.dirname(OVDJE))
sys.path.insert(0, OVDJE)
from putanje import putanja  # noqa: E402

#: Folder konačnog modela (najbolji_model.pt, labels.txt, …).
MODEL_DIR = putanja("KONACNI_MODEL_DIR")
#: Sivi isječci iz RezanjeSlika koji se koriste za provjeru.
ZADANI_ISJECCI = os.path.join(putanja("REZANJE_SLIKA_SIVO_DIR"), "v1")
#: Folder izvoza (drvo_model.tflite, provjera.json, referenca/).
IZLAZ = putanja("LITERT_IZLAZ_DIR")
#: Stranica isječka u pikselima.
VEL = 500
#: ImageNet sredina i standardna devijacija po kanalu (isto kao u treningu).
SREDINA_RGB, STD_RGB = [0.485, 0.456, 0.406], [0.229, 0.224, 0.225]
#: Najveća dopuštena razlika vjerojatnosti između PyTorch i .tflite modela.
TOLERANCIJA = 0.01
#: Uzorak imena isječka: <ime slike>_r<red>_c<stupac>.jpg.
ISJECAK_RE = re.compile(r"^(.*)_r(\d+)_c(\d+)\.jpe?g$", re.IGNORECASE)


class EfficientNetB0ImageNet(nn.Module):
    """Ista arhitektura kao trening_imagenet.EfficientNetB0ImageNet (samo predviđanje).

    Ulaz [N, 1 ili 3, H, W] pikseli 0–255; izlaz logiti [N, 6]. Isti ključevi težina kao u treningu.
    """

    def __init__(self, broj_klasa, dropout):
        """Složi mrežu bez početnih težina, s novom glavom za zadani broj vrsta.

        :param broj_klasa: broj vrsta drva (izlaza)
        :param dropout: udio isključenih veza ispred zadnjeg sloja
        """
        super().__init__()
        #: EfficientNet-B0 mreža.
        self.mreza = torchvision.models.efficientnet_b0(weights=None)
        #: Nova glava mreže: dropout i zadnji sloj s jednim izlazom po vrsti.
        self.mreza.classifier = nn.Sequential(nn.Dropout(dropout, inplace=True),
                                              nn.Linear(self.mreza.classifier[1].in_features, broj_klasa))
        self.register_buffer("sredina", torch.tensor(SREDINA_RGB).view(1, 3, 1, 1) * 255)
        self.register_buffer("std", torch.tensor(STD_RGB).view(1, 3, 1, 1) * 255)

    def forward(self, x):
        """Normalizira piksele i izračuna logite. Crno-bijeli ulaz se ponovi u 3 kanala (R = G = B).

        :param x: pikseli 0–255 oblika [N, 1 ili 3, H, W]
        :return: logiti oblika [N, broj klasa]
        """
        if x.shape[1] == 1:
            x = x.expand(-1, 3, -1, -1)
        return self.mreza((x.float() - self.sredina) / self.std)


class ModelZaMobitel(nn.Module):
    """Omot modela za aplikaciju. Ulaz [1, 500, 500, 1] float32 sivo 0–255 (NHWC). Izlaz [1, 6]
    vjerojatnosti.
    """

    def __init__(self, model):
        """Preuzme model i prebaci ga u način predviđanja.

        :param model: istrenirani PyTorch model
        """
        super().__init__()
        #: Istrenirani model u načinu predviđanja (eval).
        self.model = model.eval()

    def forward(self, x):
        """Presloži ulaz iz NHWC (Android) u NCHW (PyTorch) i izračuna vjerojatnosti.

        :param x: sivi pikseli 0–255 oblika [1, 500, 500, 1]
        :return: vjerojatnosti oblika [1, 6]
        """
        x = x.permute(0, 3, 1, 2)
        return torch.softmax(self.model(x), dim=1)


def ucitaj_omot():
    """Učita najbolji_model.pt i labels.txt, provjeri da se slažu i zamota model za mobitel.

    :return: (omotani model, popis oznaka vrsta)
    """
    #: Spremljeni model: težine, klase, broj kanala, veličina i dropout.
    d = torch.load(os.path.join(MODEL_DIR, "najbolji_model.pt"), map_location="cpu", weights_only=True)
    with open(os.path.join(MODEL_DIR, "labels.txt")) as fh:
        #: Oznake vrsta iz labels.txt.
        labels = [l.strip() for l in fh if l.strip()]
    if list(d["klase"]) != labels:
        raise SystemExit(f"labels.txt {labels} != klase u modelu {d['klase']}")
    if d["kanali"] != 1 or d["velicina"] != VEL:
        raise SystemExit(f"očekivan sivi model 500 x 500, a model ima kanali={d['kanali']}, velicina={d['velicina']}")
    #: Model s učitanim istreniranim težinama.
    model = EfficientNetB0ImageNet(len(labels), d["dropout"])
    model.load_state_dict(d["model"])
    return ModelZaMobitel(model).eval(), labels


def izvezi(omot, put_tflite):
    """Pretvori model u .tflite i spremi ga (može potrajati par minuta).

    :param omot: model omotan za mobitel
    :param put_tflite: putanja izlazne datoteke
    """
    try:
        import litert_torch
    except ImportError:
        raise SystemExit("Nema paketa litert-torch. U .venv_izvoz: pip install litert-torch torchvision ai-edge-litert")
    print(f"litert_torch {getattr(litert_torch, '__version__', '?')}, torch {torch.__version__}")
    print("pretvaranje u .tflite (može potrajati par minuta) …", flush=True)
    #: Vrijeme početka pretvaranja.
    t0 = time.time()
    #: Primjer ulaza kojim se određuje oblik ulaza modela.
    uzorak = (torch.zeros(1, VEL, VEL, 1),)
    #: Pretvoreni LiteRT model.
    edge_model = litert_torch.convert(omot, uzorak)
    edge_model.export(put_tflite)
    print(f"spremljeno: {put_tflite}  ({os.path.getsize(put_tflite) / 1e6:.1f} MB, {time.time() - t0:.0f} s)")


class TfliteModel:
    """Izvodi .tflite model na računalu preko LiteRT interpretera."""
    def __init__(self, put):
        """Učita .tflite model i pripremi interpreter.

        :param put: putanja .tflite datoteke
        """
        try:
            from ai_edge_litert.interpreter import Interpreter
        except ImportError:
            raise SystemExit("Nema paketa ai-edge-litert. U .venv_izvoz: pip install ai-edge-litert")
        #: LiteRT interpreter.
        self.it = Interpreter(model_path=put)
        self.it.allocate_tensors()
        #: Opis ulaznog tenzora (indeks, oblik, tip).
        self.ulaz = self.it.get_input_details()[0]
        #: Opis izlaznog tenzora (indeks, oblik, tip).
        self.izlaz = self.it.get_output_details()[0]

    def __call__(self, x):
        """Pokrene model na jednom isječku.

        :param x: np.float32 oblika [1, 500, 500, 1]
        :return: vjerojatnosti vrsta kao np.float64
        """
        self.it.set_tensor(self.ulaz["index"], x.astype(self.ulaz["dtype"]))
        self.it.invoke()
        return self.it.get_tensor(self.izlaz["index"])[0].astype(np.float64)


def odaberi_isjecke(folder, labels, po_vrsti):
    """Odabere isječke za provjeru iz podjela.csv: po vrsti `po_vrsti` val/test slika, 2 isječka po
    slici (prvi i srednji).

    :param folder: folder s isječcima (podfolderi po vrsti)
    :param labels: oznake vrsta
    :param po_vrsti: broj slika po vrsti
    :return: lista rječnika (drvo, slika, putanja); prazna ako isječaka ili podjele nema
    """
    #: Putanja datoteke s podjelom slika na train/val/test.
    put_podjele = os.path.join(MODEL_DIR, "podjela.csv")
    if not os.path.isdir(folder) or not os.path.exists(put_podjele):
        return []
    with open(put_podjele, newline="") as fh:
        #: Redci podjele koji pripadaju val ili test skupu.
        redovi = [r for r in csv.DictReader(fh) if r["skup"] in ("val", "test")]
    #: Odabrani isječci.
    odabir = []
    for drvo in labels:
        #: Folder dobrih isječaka trenutne vrste.
        d = os.path.join(folder, drvo, drvo + "_dobraSlika")
        if not os.path.isdir(d):
            continue
        #: Isječci grupirani po izvornoj slici.
        po_slici = {}
        for f in sorted(os.listdir(d)):
            #: Rezultat usporedbe imena datoteke s uzorkom isječka.
            m = ISJECAK_RE.match(f)
            if m and not f.startswith("."):
                po_slici.setdefault(m.group(1), []).append(f)
        #: Val/test slike trenutne vrste koje imaju isječke.
        slike = sorted(r["slika"] for r in redovi if r["drvo"] == drvo and r["slika"] in po_slici)
        #: Razmak kojim se slike ravnomjerno biraju s popisa.
        korak = max(1, len(slike) // po_vrsti)
        for slika in slike[::korak][:po_vrsti]:
            #: Isječci trenutne slike.
            fs = po_slici[slika]
            for f in dict.fromkeys([fs[0], fs[len(fs) // 2]]):
                odabir.append(dict(drvo=drvo, slika=slika, putanja=os.path.join(d, f)))
    return odabir


def ucitaj_isjecak(put):
    """Učita isječak kao sive piksele, isto kao u treningu (PIL "L").

    :param put: putanja isječka
    :return: np.float32 polje 500 x 500 s vrijednostima 0–255
    """
    from PIL import Image
    with Image.open(put) as im:
        #: Sivi pikseli isječka.
        a = np.asarray(im.convert("L"), dtype=np.float32)
    if a.shape != (VEL, VEL):
        raise ValueError(f"{put}: {a.shape}, očekivano {VEL}x{VEL}")
    return a


def provjeri(omot, labels, put_tflite, folder_isjecaka, po_vrsti):
    """Usporedi PyTorch i .tflite model na istim ulazima, ispiše rezultat i spremi provjera.json. Ulazi
    su šum, crna i bijela slika te stvarni isječci ako postoje.

    :param omot: PyTorch model omotan za mobitel
    :param labels: oznake vrsta
    :param put_tflite: putanja .tflite modela
    :param folder_isjecaka: folder sa stvarnim isječcima
    :param po_vrsti: broj val/test slika po vrsti
    :return: True ako su razlike unutar tolerancije i sve predviđene vrste iste
    """
    #: Model .tflite koji se provjerava.
    tfl = TfliteModel(put_tflite)
    print(f"\nprovjera: ulaz .tflite {list(tfl.ulaz['shape'])} {tfl.ulaz['dtype'].__name__}, "
          f"izlaz {list(tfl.izlaz['shape'])}")
    if list(tfl.ulaz["shape"]) != [1, VEL, VEL, 1] or list(tfl.izlaz["shape"]) != [1, len(labels)]:
        raise SystemExit("NEISPRAVNO: oblik ulaza/izlaza nije [1, 500, 500, 1] -> [1, 6]")

    #: Generator slučajnih brojeva sa stalnim sjemenom (ponovljiva provjera).
    rng = np.random.default_rng(42)
    #: Ulazi za provjeru: (oznaka, podaci o isječku ili None, pikseli).
    ulazi = [("šum", None, rng.uniform(0, 255, (VEL, VEL)).astype(np.float32)) for _ in range(3)]
    ulazi.append(("crno", None, np.zeros((VEL, VEL), np.float32)))
    ulazi.append(("bijelo", None, np.full((VEL, VEL), 255, np.float32)))
    #: Stvarni isječci odabrani za provjeru.
    isj = odaberi_isjecke(folder_isjecaka, labels, po_vrsti)
    if isj:
        print(f"stvarni isječci: {len(isj)} iz {folder_isjecaka}")
    else:
        print(f"UPOZORENJE: nema isječaka u {folder_isjecaka} – provjera samo na nasumičnim ulazima")
    for r in isj:
        ulazi.append((r["drvo"], r, ucitaj_isjecak(r["putanja"])))

    #: Redom: najveća razlika, broj istih predviđanja, točni PyTorch, točni .tflite, broj stvarnih
    #: isječaka i detalji po ulazu.
    max_razlika, iste, tocno_pt, tocno_tfl, n_stv, redovi = 0.0, 0, 0, 0, 0, []
    for oznaka, r, a in ulazi:
        #: Isječak u obliku koji model prima: [1, 500, 500, 1].
        x = a[None, :, :, None]
        with torch.no_grad():
            #: Vjerojatnosti PyTorch modela.
            p_pt = omot(torch.from_numpy(x)).numpy()[0].astype(np.float64)
        #: Vjerojatnosti .tflite modela.
        p_tfl = tfl(x)
        #: Najveća razlika vjerojatnosti za ovaj ulaz.
        raz = float(np.abs(p_pt - p_tfl).max())
        max_razlika = max(max_razlika, raz)
        iste += int(p_pt.argmax() == p_tfl.argmax())
        if r:
            n_stv += 1
            #: Indeks stvarne vrste.
            k = labels.index(r["drvo"])
            tocno_pt += int(p_pt.argmax() == k)
            tocno_tfl += int(p_tfl.argmax() == k)
        redovi.append(dict(ulaz=oznaka, datoteka=os.path.basename(r["putanja"]) if r else None,
                           razlika=round(raz, 6), pytorch=labels[int(p_pt.argmax())], tflite=labels[int(p_tfl.argmax())]))

    #: Je li provjera uspjela.
    prolazi = max_razlika < TOLERANCIJA and iste == len(ulazi)
    #: Sažetak provjere koji se sprema u provjera.json.
    rez = dict(tflite=os.path.basename(put_tflite), ulaza=len(ulazi), stvarnih_isjecaka=n_stv,
               najveca_razlika_vjerojatnosti=round(max_razlika, 6), tolerancija=TOLERANCIJA,
               ista_vrsta=f"{iste}/{len(ulazi)}",
               tocnost_isjecaka_pytorch_posto=round(100 * tocno_pt / n_stv, 2) if n_stv else None,
               tocnost_isjecaka_tflite_posto=round(100 * tocno_tfl / n_stv, 2) if n_stv else None,
               prolazi=prolazi, vrijeme=time.strftime("%Y-%m-%d %H:%M:%S"), detalji=redovi)
    with open(os.path.join(IZLAZ, "provjera.json"), "w", encoding="utf-8") as fh:
        json.dump(rez, fh, ensure_ascii=False, indent=1)

    print(f"najveća razlika vjerojatnosti PyTorch vs .tflite: {max_razlika:.6f} (dopušteno < {TOLERANCIJA})")
    print(f"ista predviđena vrsta: {iste}/{len(ulazi)}")
    if n_stv:
        print(f"točnost na {n_stv} stvarnih isječaka: PyTorch {rez['tocnost_isjecaka_pytorch_posto']} %, "
              f".tflite {rez['tocnost_isjecaka_tflite_posto']} %")
    print("PROVJERA PROŠLA – model je spreman za aplikaciju." if prolazi else
          "PROVJERA NIJE PROŠLA – .tflite se razlikuje od PyTorch modela, NE koristiti ga! (vidi provjera.json)")

    if isj:
        spremi_referencu(tfl, labels, isj)
    return prolazi


def spremi_referencu(tfl, labels, isj):
    """Spremi po 1 isječak svake vrste kao PNG (bez gubitka, točno isti pikseli) + očekivane
    vjerojatnosti.

    :param tfl: .tflite model
    :param labels: oznake vrsta
    :param isj: isječci odabrani za provjeru
    """
    from PIL import Image
    #: Folder referentnih isječaka.
    d = os.path.join(IZLAZ, "referenca")
    os.makedirs(d, exist_ok=True)
    #: Zapisi o referentnim isječcima.
    ref = []
    for drvo in labels:
        #: Prvi odabrani isječak trenutne vrste (None ako ga nema).
        r = next((x for x in isj if x["drvo"] == drvo), None)
        if not r:
            continue
        #: Sivi pikseli isječka.
        a = ucitaj_isjecak(r["putanja"])
        #: Ime PNG datoteke.
        ime = f"{drvo}.png"
        Image.fromarray(a.astype(np.uint8), "L").save(os.path.join(d, ime))
        #: Vjerojatnosti .tflite modela za isječak.
        p = tfl(a[None, :, :, None])
        ref.append(dict(datoteka=ime, izvor=os.path.basename(r["putanja"]), stvarno=drvo,
                        vjerojatnosti={k: round(float(v), 6) for k, v in zip(labels, p)}))
    with open(os.path.join(d, "referenca.json"), "w", encoding="utf-8") as fh:
        json.dump(dict(opis="PNG je sivi isječak 500x500; u aplikaciji: piksel 0–255 kao float, ulaz [1,500,500,1]. "
                            "Vjerojatnosti iz aplikacije moraju se poklapati (razlika < 0,01).",
                       isjecci=ref), fh, ensure_ascii=False, indent=1)
    print(f"referentni isječci: {d} ({len(ref)} kom.)")


def main():
    """Pročita argumente, po potrebi izveze model i pokrene provjeru. Izlazni kod je 0 ako je provjera
    prošla, inače 1.
    """
    #: Čitač argumenata naredbenog retka.
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--samo-provjera", action="store_true", help="ne pretvara; provjeri postojeći litert/drvo_model.tflite")
    ap.add_argument("--isjecci", default=ZADANI_ISJECCI, help="folder s isječcima iz RezanjeSlika (sivo 500x500)")
    ap.add_argument("--po-vrsti", type=int, default=5, help="val/test slika po vrsti za provjeru (2 isječka po slici)")
    #: Pročitani argumenti.
    a = ap.parse_args()

    os.makedirs(IZLAZ, exist_ok=True)
    #: Model omotan za mobitel i oznake vrsta.
    omot, labels = ucitaj_omot()
    print(f"model: {os.path.join(MODEL_DIR, 'najbolji_model.pt')}\nvrste: {labels}")
    #: Putanja .tflite modela.
    put_tflite = os.path.join(IZLAZ, "drvo_model.tflite")

    if not a.samo_provjera:
        izvezi(omot, put_tflite)
    elif not os.path.exists(put_tflite):
        raise SystemExit(f"Nema {put_tflite} – prvo pokreni bez --samo-provjera.")

    for f in ("labels.txt", "model_info.json"):
        if os.path.exists(os.path.join(MODEL_DIR, f)):
            shutil.copy(os.path.join(MODEL_DIR, f), os.path.join(IZLAZ, f))

    #: Je li provjera prošla.
    ok = provjeri(omot, labels, put_tflite, a.isjecci, a.po_vrsti)
    print(f"\nrezultati: {IZLAZ}")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
