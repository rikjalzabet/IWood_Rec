"""Zajednički kod za ImageNet pokuse u folderu ImageNetNeovisan/: podaci, podjela, učitavanje
isječaka, petlja treninga, lr raspored i evaluacija.

Ovu datoteku se NE pokreće izravno. Koristi je trening_imagenet.py (isti folder).

NEOVISNA KOPIJA: prepisano iz model_i_mobile_app/model/zajednicko_imagenet.py (koji je prepisan iz
Treniranje_Od_0/trening_od0.py). Ovaj folder ne uvozi ništa izvan sebe (osim ../putanje.py za .env) – ni trening_od0.py,
ni datoteke iz model/, ni početnu ImageNet skriptu. Vrijednosti su iste (KLASE, SEED, UDIO_TRAIN/VAL, md5
podjela, evaluacija, pragovi), pa je podjela train/val/test ista kao u svim ostalim pokusima
i rezultati su usporedivi.

Dvije razlike prema model_i_mobile_app/model/zajednicko_imagenet.py (ponašanje v1, v2 i v3 je isto):
  1) IsjecciDataset je ovdje OSNOVNA klasa BEZ augmentacije (samo učita i provjeri isječak).
     Početna augmentacija ovdje ne postoji – v1, v2 i v3 skripte nasljeđivanjem dodaju svoju.
  2) napravi_loader dobiva klasu skupa podataka kao argument (klasa=...), pa NEMA zamjene
     klase u tuđem modulu za vrijeme izvođenja (monkey patching).
Putanje su u cijeli_python_kod/.env (čita ih putanje.py): izlaz treninga je IZLAZ_TRENINGA_DIR,
a isječci REZANJE_SLIKA_BOJA_DIR / REZANJE_SLIKA_SIVO_DIR (ključ zadaje POKUS['isjecci_env']).

Što je ovdje:
    nadji_isjecke, skup_za_sliku, popis_isjecaka, spremi_podjelu, ispisi_brojeve   – podaci i podjela
    IsjecciDataset (bez augmentacije), napravi_loader                             – učitavanje
    predvidi, treniraj_epohu, lr_raspored                                         – trening
    evaluiraj                                                                     – točnost, matrica zabune, pragovi
    sljedeca_verzija, _spremi_json                                                – pomoćno
"""
from __future__ import annotations

import csv
import hashlib
import json
import math
import os
import re
import sys
import time
from collections import Counter, defaultdict

import numpy as np
import torch
import torch.nn.functional as F
from PIL import Image

#: Vrste drva abecedno (= labels.txt); indeks u listi je oznaka klase. Konstante su iste kao u
#: trening_od0.py i model_i_mobile_app/model/zajednicko_imagenet.py.
KLASE = ["aris", "bijeli_hrast_americki", "bukva", "eu_orah", "jasen", "jela"]
#: Sjeme slučajnosti za podjelu i trening.
SEED = 42
#: Udio slika u train i val skupu; ostatak (0,15) je test.
UDIO_TRAIN, UDIO_VAL = 0.70, 0.15
#: Sufiks foldera koji se koristi: samo isječci s barem 50 % drva.
SUFIKS_DOBRA = "_dobraSlika"
#: Pragovi za tablicu prag sigurnosti -> točnost / odbijeno.
PRAGOVI = [0.4, 0.5, 0.6, 0.7, 0.8, 0.9]
#: Ispis napretka svakih N koraka.
ISPIS_SVAKIH = 50

#: Dodaje cijeli_python_kod/, gdje je putanje.py.
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from putanje import putanja  # noqa: E402

#: Folder izlaza treninga (<pokus>/<vN>/) – iz .env.
IZLAZ = putanja("IZLAZ_TRENINGA_DIR")

#: ImageNet sredina i standardna devijacija za normalizaciju piksela (unutar modela, pa model prima
#: obične piksele 0–255).
SREDINA_RGB, STD_RGB = [0.485, 0.456, 0.406], [0.229, 0.224, 0.225]


def _verzija_kljuc(v):
    """Ključ za prirodno sortiranje verzija (v10 > v9).

    :param v: ime verzije, npr. "v2"
    :return: ključ za sortiranje; imena koja nisu verzije dolaze prva
    """
    #: Rezultat usporedbe imena s oblikom vN.
    m = re.fullmatch(r"v(\d+)", v)
    return (1, int(m.group(1))) if m else (0, 0)


def isjecci_env_za_pokus(pk):
    """Ključ u .env s folderom isječaka za pokus iz postavke.json. Stariji modeli (istrenirani prije
    .env) u postavkama nemaju isjecci_env, pa se ključ odredi po broju kanala.

    :param pk: podaci pokusa iz postavke.json
    :return: naziv ključa u .env
    """
    return pk.get("isjecci_env") or ("REZANJE_SLIKA_BOJA_DIR" if pk["kanali"] == 3 else "REZANJE_SLIKA_SIVO_DIR")


def nadji_isjecke(isjecci_env, verzija=None):
    """Pronađe foldere isječaka. Bez zadane verzije uzme najvišu u kojoj je svih 6 drva gotovo
    (gotovo.json); ako takve nema, program stane s porukom.

    :param isjecci_env: ključ u .env (npr. REZANJE_SLIKA_SIVO_DIR)
    :param verzija: verzija rezanja, npr. "v1" (None = najviša gotova)
    :return: (verzija, {drvo: folder s isječcima})
    """
    #: Naziv izvora isječaka za poruke o grešci.
    faza = isjecci_env
    #: Folder sa svim verzijama isječaka.
    d = putanja(isjecci_env)
    if not os.path.isdir(d):
        raise SystemExit(f"Nema isječaka: {d}\nPrvo pokreni RezanjeSlika/RezanjeSlike500x500_*.py "
                         f"za svih 6 drva (ili ispravi {isjecci_env} u .env).")
    #: Verzije koje se provjeravaju, od najviše.
    kandidati = [verzija] if verzija else sorted(os.listdir(d), key=_verzija_kljuc, reverse=True)
    for v in kandidati:
        #: Folder dobrih isječaka za svaku vrstu.
        folderi = {k: os.path.join(d, v, k, k + SUFIKS_DOBRA) for k in KLASE}
        #: Vrste koje u ovoj verziji nisu gotove.
        nedostaje = [k for k in KLASE if not os.path.exists(os.path.join(d, v, k, "gotovo.json"))
                     or not os.path.isdir(folderi[k])]
        if not nedostaje:
            return v, folderi
        if verzija:
            raise SystemExit(f"{faza}/{v}: nisu gotova drva {nedostaje}")
    raise SystemExit(f"{faza}: nijedna verzija nema gotovih svih 6 drva ({', '.join(KLASE)})")


def skup_za_sliku(drvo, slika):
    """Odredi skup za ORIGINALNU sliku. md5 imena -> broj u [0, 1): ne ovisi o redoslijedu datoteka ni
    o veličini isječaka, pa svi pokusi dobiju istu podjelu.

    :param drvo: vrsta drva
    :param slika: ime izvorne slike
    :return: "train", "val" ili "test"
    """
    #: md5 sažetak sjemena, vrste i imena slike.
    h = hashlib.md5(f"{SEED}|{drvo}|{slika}".encode()).hexdigest()
    #: Sažetak pretvoren u broj u [0, 1).
    u = int(h[:13], 16) / 16 ** 13
    return "train" if u < UDIO_TRAIN else "val" if u < UDIO_TRAIN + UDIO_VAL else "test"


#: Uzorak imena isječka: <ime slike>_r<red>_c<stupac>.jpg.
ISJECAK_RE = re.compile(r"^(.*)_r\d+_c\d+\.jpe?g$", re.IGNORECASE)


def popis_isjecaka(folderi, max_po_slici=None):
    """Popiše sve isječke i odredi im skup.

    :param folderi: folder isječaka za svaku vrstu
    :param max_po_slici: deterministički uzme najviše toliko isječaka po slici (samo za brže probe;
        None = svi)
    :return: lista rječnika (putanja, klasa, drvo, slika, skup)
    """
    #: Zapisi o svim isječcima.
    redovi = []
    for k_idx, drvo in enumerate(KLASE):
        #: Isječci trenutne vrste grupirani po izvornoj slici.
        po_slici = defaultdict(list)
        for f in sorted(os.listdir(folderi[drvo])):
            #: Rezultat usporedbe imena datoteke s uzorkom isječka.
            m = ISJECAK_RE.match(f)
            if m and not f.startswith("."):
                po_slici[m.group(1)].append(f)
        for slika, fs in sorted(po_slici.items()):
            if max_po_slici and len(fs) > max_po_slici:
                #: Generator čije sjeme ovisi o imenu slike (uvijek isti odabir).
                rng = np.random.default_rng(int(hashlib.md5(slika.encode()).hexdigest()[:8], 16))
                fs = sorted(rng.choice(fs, max_po_slici, replace=False).tolist())
            #: Skup kojem pripada slika.
            skup = skup_za_sliku(drvo, slika)
            for f in fs:
                redovi.append(dict(putanja=os.path.join(folderi[drvo], f), klasa=k_idx,
                                   drvo=drvo, slika=slika, skup=skup))
    return redovi


def spremi_podjelu(redovi, out):
    """Spremi podjelu slika u podjela.csv (drvo, slika, skup, broj isječaka).

    :param redovi: zapisi o isječcima
    :param out: izlazni folder
    """
    #: Broj isječaka za svaku sliku.
    po_slici = Counter((r["drvo"], r["slika"], r["skup"]) for r in redovi)
    with open(os.path.join(out, "podjela.csv"), "w", newline="") as fh:
        #: Pisač CSV datoteke.
        wr = csv.writer(fh)
        wr.writerow(["drvo", "slika", "skup", "isjecaka"])
        for (drvo, slika, skup), n in sorted(po_slici.items()):
            wr.writerow([drvo, slika, skup, n])


def ispisi_brojeve(redovi):
    """Ispiše broj slika i isječaka po vrsti i skupu.

    :param redovi: zapisi o isječcima
    """
    print(f"{'drvo':24s} {'train sl/isj':>14s} {'val sl/isj':>12s} {'test sl/isj':>12s}")
    for drvo in KLASE:
        #: Tekstovi „slika/isječaka” za train, val i test.
        dijelovi = []
        for skup in ("train", "val", "test"):
            #: Isječci trenutne vrste i skupa.
            rr = [r for r in redovi if r["drvo"] == drvo and r["skup"] == skup]
            dijelovi.append(f"{len({r['slika'] for r in rr})}/{len(rr)}")
        print(f"{drvo:24s} {dijelovi[0]:>14s} {dijelovi[1]:>12s} {dijelovi[2]:>12s}")


class IsjecciDataset(torch.utils.data.Dataset):
    """OSNOVNA klasa skupa podataka, BEZ augmentacije – tako se učitavaju val i test isječci.

    Vraća (isječak uint8 [kanali, vel, vel] s pikselima 0–255, oznaka klase). Slike se čitaju s
    diska u hodu (ne sve u RAM), u više procesa. v1 i v3 skripte iz nje izvode svoju klasu
    (nasljeđivanjem) i u njoj dodaju augmentaciju train isječaka.
    """

    def __init__(self, redovi, vel, kanali, trening):
        """Zapamti popis isječaka i način učitavanja.

        :param redovi: zapisi o isječcima
        :param vel: stranica isječka u pikselima
        :param kanali: 3 = boja, 1 = sivo
        :param trening: True za train skup (izvedene klase tada rade augmentaciju)
        """
        #: Putanje isječaka.
        self.putanje = [r["putanja"] for r in redovi]
        #: Oznake klasa istim redoslijedom.
        self.oznake = [r["klasa"] for r in redovi]
        #: Stranica isječka, broj kanala i je li ovo train skup.
        self.vel, self.kanali, self.trening = vel, kanali, trening

    def __len__(self):
        """Broj isječaka.

        :return: broj isječaka u skupu
        """
        return len(self.putanje)

    def ucitaj(self, i):
        """Učita isječak i provjeri veličinu. Bez ikakve promjene piksela.

        :param i: redni broj isječka
        :return: (tensor uint8 [C, H, W], oznaka klase)
        """
        with Image.open(self.putanje[i]) as im:
            #: Pikseli isječka u boji ili sivi.
            arr = np.asarray(im.convert("RGB" if self.kanali == 3 else "L"))
        #: Isječak kao tensor, presložen u [C, H, W].
        x = torch.from_numpy(arr.copy())
        x = x.unsqueeze(0) if x.ndim == 2 else x.permute(2, 0, 1)
        if x.shape[1:] != (self.vel, self.vel):
            raise ValueError(f"{self.putanje[i]}: {tuple(x.shape[1:])}, očekivano {self.vel}x{self.vel}")
        return x, self.oznake[i]

    def __getitem__(self, i):
        """Isječak na zadanom mjestu, bez augmentacije.

        :param i: redni broj isječka
        :return: (tensor uint8 [C, H, W], oznaka klase)
        """
        return self.ucitaj(i)


def napravi_loader(redovi, vel, kanali, batch, trening, radnika, klasa=IsjecciDataset):
    """Napravi učitavač koji isječke slaže u grupe (batch).

    :param redovi: zapisi o isječcima
    :param vel: stranica isječka u pikselima
    :param kanali: 3 = boja, 1 = sivo
    :param batch: broj isječaka u grupi
    :param trening: True = miješaj redoslijed i odbaci nepotpunu zadnju grupu
    :param radnika: broj procesa za učitavanje
    :param klasa: klasa skupa podataka (npr. IsjecciDatasetV1 / IsjecciDatasetV3); zadana osnovna
        klasa (bez augmentacije) dovoljna je za val/test
    :return: DataLoader
    """
    #: Skup podataka.
    ds = klasa(redovi, vel, kanali, trening)
    #: Generator za miješanje sa stalnim sjemenom.
    g = torch.Generator().manual_seed(SEED)
    return torch.utils.data.DataLoader(
        ds, batch_size=batch, shuffle=trening, drop_last=trening, generator=g,
        num_workers=radnika, persistent_workers=radnika > 0)


@torch.no_grad()
def predvidi(model, loader, device, max_koraka=None):
    """Izračuna predviđanja za cijeli učitavač; redoslijed je kao u učitavaču (bez miješanja).

    :param model: model koji predviđa
    :param loader: učitavač isječaka
    :param device: uređaj na kojem se računa
    :param max_koraka: najveći broj grupa (None = sve)
    :return: (logiti [N, 6], oznake [N])
    """
    model.eval()
    #: Skupljeni izlazi modela i stvarne oznake po grupama.
    logiti, oznake = [], []
    for i, (x, y) in enumerate(loader):
        if max_koraka and i >= max_koraka:
            break
        logiti.append(model(x.to(device)).float().cpu())
        oznake.append(y)
    return torch.cat(logiti), torch.cat(oznake)


def treniraj_epohu(model, loader, opt, sched, loss_fn, device, epoha, epoha_ukupno, max_koraka=None):
    """Istrenira model kroz jednu epohu i povremeno ispiše napredak. Ako loss postane NaN ili
    beskonačan, trening se prekida.

    :param model: model koji se uči
    :param loader: učitavač train isječaka
    :param opt: optimizator
    :param sched: raspored learning ratea (pomiče se svaki korak)
    :param loss_fn: funkcija gubitka
    :param device: uređaj na kojem se računa
    :param epoha: redni broj epohe (za ispis)
    :param epoha_ukupno: ukupan broj epoha (za ispis)
    :param max_koraka: najveći broj koraka (None = cijela epoha)
    :return: (prosječni loss, točnost 0–1)
    """
    model.train()
    #: Broj koraka u epohi.
    koraka = min(len(loader), max_koraka or len(loader))
    #: Zbroj lossa po isječcima (na uređaju, da se ne čeka GPU).
    suma_loss = torch.zeros((), device=device)
    #: Broj točno predviđenih isječaka (na uređaju).
    tocnih = torch.zeros((), device=device)
    #: Broj obrađenih isječaka.
    n = 0
    #: Vrijeme početka epohe.
    t0 = time.time()
    for i, (x, y) in enumerate(loader):
        if i >= koraka:
            break
        x, y = x.to(device), y.to(device)
        #: Logiti modela za trenutnu grupu.
        izlaz = model(x)
        #: Gubitak trenutne grupe.
        loss = loss_fn(izlaz, y)
        opt.zero_grad(set_to_none=True)
        loss.backward()
        opt.step()
        sched.step()
        suma_loss += loss.detach() * y.shape[0]
        tocnih += (izlaz.detach().argmax(1) == y).sum()
        n += y.shape[0]
        if (i + 1) % ISPIS_SVAKIH == 0 or i + 1 == koraka:
            #: Prosječni loss do sada; .item() čeka GPU, zato se računa samo povremeno.
            sl = suma_loss.item() / n
            if not math.isfinite(sl):
                raise SystemExit("loss je NaN/beskonačan – trening se prekida (probaj manji --lr)")
            #: Prosječno trajanje koraka u sekundama.
            s_korak = (time.time() - t0) / (i + 1)
            print(f"  epoha {epoha}/{epoha_ukupno}  korak {i + 1}/{koraka}  loss {sl:.4f}  "
                  f"točnost {tocnih.item() / n:.3f}  {s_korak:.2f} s/korak  "
                  f"još ~{s_korak * (koraka - i - 1) / 60:.0f} min", flush=True)
    return suma_loss.item() / max(n, 1), tocnih.item() / max(n, 1)


def lr_raspored(zagrij, ukupno, alpha=0.01):
    """Faktor learning ratea po koraku: linearno 0 -> 1 kroz `zagrij` koraka, pa kosinus do alpha.

    :param zagrij: broj koraka zagrijavanja
    :param ukupno: ukupan broj koraka
    :param alpha: najmanji faktor na kraju
    :return: funkcija korak -> faktor
    """
    def f(korak):
        """Faktor za jedan korak.

        :param korak: redni broj koraka od 0
        :return: faktor kojim se množi learning rate
        """
        if korak < zagrij:
            return (korak + 1) / zagrij
        #: Napredak nakon zagrijavanja (0–1).
        t = min(1.0, (korak - zagrij) / max(1, ukupno - zagrij))
        return alpha + (1 - alpha) * 0.5 * (1 + math.cos(math.pi * t))
    return f


def evaluiraj(model, redovi, pokus, skup, out, device, radnika):
    """Izmjeri točnost modela na skupu, ispiše je i spremi metrike, matricu zabune i predikcije.

    Rezultat po slici je prosjek vjerojatnosti svih isječaka slike (tako radi i aplikacija).

    :param model: istrenirani model
    :param redovi: zapisi o svim isječcima
    :param pokus: podaci pokusa (ime, velicina, kanali, batch)
    :param skup: "val" ili "test"
    :param out: izlazni folder
    :param device: uređaj na kojem se računa
    :param radnika: broj procesa za učitavanje
    :return: rječnik s metrikama ili None ako skup nema isječaka
    """
    #: Isječci traženog skupa.
    rr = [r for r in redovi if r["skup"] == skup]
    if not rr:
        print(f"{skup}: nema isječaka")
        return None
    #: Učitavač bez miješanja i augmentacije.
    loader = napravi_loader(rr, pokus["velicina"], pokus["kanali"], pokus["batch"], False, radnika)
    print(f"\nevaluacija {skup}: {len(rr)} isječaka …", flush=True)
    #: Vrijeme početka evaluacije.
    t0 = time.time()
    #: Izlazi modela za sve isječke.
    logiti, _ = predvidi(model, loader, device)
    #: Prosječno trajanje po isječku u sekundama.
    t_isj = (time.time() - t0) / len(rr)
    #: Vjerojatnosti po isječku; redoslijed je kao u rr.
    p = F.softmax(logiti, dim=1).numpy()
    #: Stvarne klase isječaka.
    y = np.array([r["klasa"] for r in rr])
    #: Predviđene klase isječaka.
    pred = p.argmax(1)

    #: Redni brojevi isječaka svake slike.
    grupe = defaultdict(list)
    for i, r in enumerate(rr):
        grupe[(r["drvo"], r["slika"])].append(i)
    #: Slike kao parovi (drvo, slika), sortirane.
    kljucevi = sorted(grupe)
    #: Vjerojatnosti po slici (prosjek isječaka).
    p_sl = np.stack([p[grupe[k]].mean(0) for k in kljucevi])
    #: Stvarne klase slika.
    y_sl = np.array([KLASE.index(k[0]) for k in kljucevi])
    #: Predviđene klase slika.
    pred_sl = p_sl.argmax(1)

    #: Broj vrsta.
    n = len(KLASE)
    #: Matrica zabune po slici: red = stvarno, stupac = predviđeno.
    mz = np.zeros((n, n), int)
    for a, b in zip(y_sl, pred_sl):
        mz[a, b] += 1

    #: Udio odbijenih slika i točnost prihvaćenih za svaki prag.
    pragovi = []
    #: Najveća vjerojatnost svake slike.
    top1 = p_sl.max(1)
    for t in PRAGOVI:
        #: Slike čija je sigurnost barem jednaka pragu.
        prihv = top1 >= t
        pragovi.append(dict(prag=t, odbijeno_posto=round(100 * float(1 - prihv.mean()), 2),
                            tocnost_prihvacenih_posto=round(100 * float((pred_sl[prihv] == y_sl[prihv]).mean()), 2)
                            if prihv.any() else None))

    #: Sve metrike koje se spremaju u metrike_<skup>.json.
    metrike = dict(
        skup=skup, isjecaka=len(rr), slika=len(kljucevi),
        tocnost_po_isjecku_posto=round(100 * float((pred == y).mean()), 2),
        tocnost_po_slici_posto=round(100 * float((pred_sl == y_sl).mean()), 2),
        tocnost_po_vrsti_po_slici_posto={
            KLASE[k]: round(100 * float((pred_sl[y_sl == k] == k).mean()), 2) if (y_sl == k).any() else None
            for k in range(n)},
        prag_sigurnosti=pragovi,
        #: Trajanje po isječku; uključuje čitanje s diska.
        ms_po_isjecku_na_racunalu=round(1000 * t_isj, 2),
    )
    with open(os.path.join(out, f"metrike_{skup}.json"), "w") as fh:
        json.dump(metrike, fh, ensure_ascii=False, indent=1)
    with open(os.path.join(out, f"matrica_zabune_{skup}.csv"), "w", newline="") as fh:
        #: Pisač CSV datoteke.
        wr = csv.writer(fh)
        wr.writerow(["stvarno \\ predvidjeno"] + KLASE)
        for k in range(n):
            wr.writerow([KLASE[k]] + mz[k].tolist())
    with open(os.path.join(out, f"predikcije_{skup}.csv"), "w", newline="") as fh:
        wr = csv.writer(fh)
        wr.writerow(["drvo", "slika", "isjecaka", "predvidjeno", "sigurnost", "tocno"] + KLASE)
        for k, ps, pr in zip(kljucevi, p_sl, pred_sl):
            wr.writerow([k[0], k[1], len(grupe[k]), KLASE[pr], round(float(ps.max()), 4),
                         int(KLASE[pr] == k[0])] + [round(float(v), 4) for v in ps])

    print(f"\n=== {pokus['ime']} – {skup} ===")
    print(f"točnost po isječku {metrike['tocnost_po_isjecku_posto']} %, "
          f"po slici {metrike['tocnost_po_slici_posto']} %  ({len(kljucevi)} slika, {len(rr)} isječaka)")
    print("matrica zabune po slici (red = stvarno, stupac = predviđeno):")
    print(" " * 24 + " ".join(f"{k[:6]:>6s}" for k in KLASE))
    for k in range(n):
        print(f"{KLASE[k]:24s}" + " ".join(f"{v:6d}" for v in mz[k]))
    for t in pragovi:
        print(f"prag {t['prag']:.1f}: odbijeno {t['odbijeno_posto']:5.1f} %, "
              f"točnost prihvaćenih {t['tocnost_prihvacenih_posto']} %")
    return metrike


def sljedeca_verzija(d):
    """Odredi sljedeću slobodnu verziju u folderu; folder stvori ako ne postoji.

    :param d: folder s verzijama v1, v2, …
    :return: ime nove verzije, npr. "v3"
    """
    os.makedirs(d, exist_ok=True)
    #: Brojevi postojećih verzija.
    postojece = [int(m.group(1)) for v in os.listdir(d) if (m := re.fullmatch(r"v(\d+)", v))]
    return f"v{max(postojece, default=0) + 1}"


def _spremi_json(putanja, d):
    """Spremi rječnik u čitljivu JSON datoteku.

    :param putanja: izlazna datoteka
    :param d: podaci koji se spremaju
    """
    with open(putanja, "w") as fh:
        json.dump(d, fh, ensure_ascii=False, indent=1)


if __name__ == "__main__":
    raise SystemExit("Pokreni jednu od skripti EfficientNetB0_*.py iz foldera ImageNetNeovisan, ne ovu datoteku.")
