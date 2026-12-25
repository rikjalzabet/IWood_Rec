"""Zajednički kod za trening EfficientNet-B0 S IMAGENET TEŽINAMA (transfer learning), PyTorch.

NEOVISNA KOPIJA model_i_mobile_app/model/trening_imagenet.py za folder ImageNetNeovisan/ (isti postupak, iste
vrijednosti). Ovaj folder ne uvozi ništa izvan sebe.

Ovu datoteku se NE pokreće izravno. Pokreće se jedna od skripti pokusa (isti folder):

    EfficientNetB0_ImageNet_v1_boja.py                 isječci 500 x 500, boja, v1
    EfficientNetB0_ImageNet_v2_sivo.py                 isječci 500 x 500, sivo, v2
    EfficientNetB0_ImageNet_v3_sivo_blur_svjetlina.py  isječci 500 x 500, sivo, v3

Svaka skripta pozove main(POKUS, klasa_dataseta): POKUS su podaci pokusa (ime, isječci, veličina,
kanali, batch), a klasa_dataseta je njezina klasa s augmentacijom (IsjecciDatasetV1 / V3).
Podaci, podjela 70 / 15 / 15 % po slici, petlja treninga i evaluacija uzimaju se iz
zajednicko_imagenet.py (isti folder) – iste funkcije i vrijednosti kao u trening_od0.py, pa je
pokus i dalje pošten.

Početne težine: torchvision EfficientNet_B0_Weights.IMAGENET1K_V1 (službene PyTorch težine,
~21 MB, skinu se same pri prvom pokretanju u ~/.cache/torch; prvi put treba internet).

Trening u dva koraka (README, poglavlje 6.4):
  A) baza (sve konvolucije) ZAMRZNUTA, uči se samo nova glava za 6 vrsta; lr 1e-3.
     Brzo, jer se gradijent ne računa kroz mrežu.
  B) fino podešavanje: odmrznu se gornji blokovi (features[5:] = zadnja 3 MBConv stupnja +
     zadnja 1x1 konvolucija), BatchNorm slojevi ostaju zamrznuti; mali lr 1e-4; rano
     zaustavljanje (patience 4).
Crno-bijeli isječak (1 kanal) model sam ponovi u 3 kanala (R = G = B), jer ImageNet težine
prvog sloja traže 3 kanala.

Izlaz: IZLAZ_TRENINGA_DIR (iz .env)/<ime pokusa>/<vN>/ – iste datoteke kao kod ostalih pokusa
    (najbolji_model.pt, labels.txt, podjela.csv, postavke.json, povijest.csv sa stupcem
    'korak' A/B, metrike_val.json, matrica_zabune_val.csv, predikcije_val.csv, nastavak.pt).
"""
from __future__ import annotations

import argparse
import csv
import json
import os
import random
import time
from collections import Counter

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F
import torchvision

from zajednicko_imagenet import (IZLAZ, KLASE, SEED, SREDINA_RGB, STD_RGB, _spremi_json,
                                 evaluiraj, ispisi_brojeve, lr_raspored, nadji_isjecke, napravi_loader,
                                 popis_isjecaka, predvidi, sljedeca_verzija, spremi_podjelu, treniraj_epohu)

#: Zadane postavke treninga u dva koraka.
POSTAVKE_IMAGENET = dict(
    #: Korak A: broj epoha u kojima se uči samo glava (baza zamrznuta).
    epohe_a=3,
    #: Learning rate koraka A.
    lr_a=1e-3,
    #: Korak B: fino podešavanje gornjih blokova (najviše epoha; rano zaustavljanje).
    epohe_b=10,
    #: Learning rate koraka B.
    lr_b=1e-4,
    #: U koraku B se odmrzavaju features[od_bloka:] (od 0 do 8).
    od_bloka=5,
    #: Manji nego kod treninga od nule – težine su već dobre.
    weight_decay=0.01,
    #: Stani ako val_loss nije bolji 4 epohe zaredom (samo korak B).
    patience_b=4,
    #: Isto kao kod treninga od nule (trening_od0.ZADANE_POSTAVKE).
    label_smoothing=0.1,
    #: Isto kao kod treninga od nule (trening_od0.ZADANE_POSTAVKE).
    dropout=0.3,
)


class EfficientNetB0ImageNet(nn.Module):
    """torchvision EfficientNet-B0 s ImageNet težinama; zadnji sloj zamijenjen s 6 izlaza.

    Ulaz: pikseli 0–255 [N, 1 ili 3, H, W]; normalizacija (ImageNet sredina/std) je u modelu. Izlaz:
    logiti.
    """

    def __init__(self, dropout, imagenet=True):
        """Složi mrežu i zamijeni glavu za 1000 ImageNet klasa novom glavom za 6 vrsta.

        :param dropout: udio isključenih veza ispred zadnjeg sloja
        :param imagenet: True = učitaj ImageNet težine, False = bez početnih težina
        """
        super().__init__()
        #: Početne težine (None = nasumične).
        tezine = torchvision.models.EfficientNet_B0_Weights.IMAGENET1K_V1 if imagenet else None
        #: EfficientNet-B0 mreža.
        self.mreza = torchvision.models.efficientnet_b0(weights=tezine)
        #: Nova glava mreže: dropout i zadnji sloj s jednim izlazom po vrsti.
        self.mreza.classifier = nn.Sequential(
            nn.Dropout(dropout, inplace=True),
            nn.Linear(self.mreza.classifier[1].in_features, len(KLASE)))
        self.register_buffer("sredina", torch.tensor(SREDINA_RGB).view(1, 3, 1, 1) * 255)
        self.register_buffer("std", torch.tensor(STD_RGB).view(1, 3, 1, 1) * 255)

    def forward(self, x):
        """Normalizira piksele i izračuna logite. Crno-bijeli ulaz se ponovi u 3 kanala (R = G = B).

        :param x: pikseli 0–255 oblika [N, 1 ili 3, H, W]
        :return: logiti oblika [N, 6]
        """
        if x.shape[1] == 1:
            x = x.expand(-1, 3, -1, -1)
        return self.mreza((x.float() - self.sredina) / self.std)

    def train(self, mode=True):
        """Zamrznuti dijelovi uvijek rade kao kod predviđanja (eval): BatchNorm koristi naučene
        ImageNet statistike, a stochastic depth ne izbacuje blokove.

        :param mode: True = način treninga, False = način predviđanja
        :return: ovaj model
        """
        super().train(mode)
        if mode:
            for blok in self.mreza.features:
                if not any(p.requires_grad for p in blok.parameters()):
                    blok.eval()
            for m in self.mreza.modules():
                if isinstance(m, nn.BatchNorm2d) and not m.weight.requires_grad:
                    m.eval()
        return self


def postavi_korak(model, korak, od_bloka):
    """Odredi koji se dijelovi uče. A: samo glava. B: glava + features[od_bloka:], BatchNorm ostaje
    zamrznut.

    :param model: model koji se uči
    :param korak: "A" ili "B"
    :param od_bloka: prvi blok koji se odmrzava u koraku B
    :return: broj parametara koji se uče
    """
    for p in model.mreza.features.parameters():
        p.requires_grad = False
    if korak == "B":
        for blok in model.mreza.features[od_bloka:]:
            for m in blok.modules():
                if not isinstance(m, nn.BatchNorm2d):
                    for p in m.parameters(recurse=False):
                        p.requires_grad = True
    for p in model.mreza.classifier.parameters():
        p.requires_grad = True
    return sum(p.numel() for p in model.parameters() if p.requires_grad)


def spremi_model(model, putanja, pokus):
    """Spremi model s podacima potrebnim za učitavanje. Prvo se piše privremena datoteka, pa prekid ne
    može pokvariti postojeću.

    :param model: model koji se sprema
    :param putanja: izlazna datoteka
    :param pokus: podaci pokusa (kanali, velicina)
    """
    #: Putanja privremene datoteke.
    tmp = putanja + ".tmp"
    torch.save(dict(model=model.state_dict(), kanali=pokus["kanali"], velicina=pokus["velicina"],
                    dropout=POSTAVKE_IMAGENET["dropout"], klase=KLASE,
                    arhitektura="torchvision efficientnet_b0, ImageNet IMAGENET1K_V1 + 6 izlaza"), tmp)
    os.replace(tmp, putanja)


def ucitaj_model(putanja, device):
    """Učita model spremljen funkcijom spremi_model.

    :param putanja: datoteka modela
    :param device: uređaj na koji se model prebaci
    :return: učitani model
    """
    #: Spremljene težine i podaci o modelu.
    d = torch.load(putanja, map_location="cpu", weights_only=False)
    #: Model s učitanim težinama.
    model = EfficientNetB0ImageNet(d["dropout"], imagenet=False)
    model.load_state_dict(d["model"])
    return model.to(device)


def main(pokus, klasa_dataseta):
    """Cijeli trening jednog pokusa: podaci, koraci A i B, spremanje i evaluacija.

    Prekinuti trening se nastavlja iz nastavak.pt: ako je korak A već gotov, preskače se, a
    spremljeno stanje optimizatora vrijedi samo za korak u kojem je trening prekinut.

    :param pokus: dict (ime, isjecci_env = ključ u .env s folderom isječaka, velicina, kanali,
        batch)
    :param klasa_dataseta: klasa skupa podataka s augmentacijom train isječaka (IsjecciDatasetV1 /
        V3)
    """
    #: Zadane postavke treninga.
    P = POSTAVKE_IMAGENET
    #: Čitač argumenata naredbenog retka.
    ap = argparse.ArgumentParser(description=f"Trening {pokus['ime']} (EfficientNet-B0 + ImageNet, PyTorch)")
    ap.add_argument("--verzija", help="izlazna verzija (zadano: nova vN). Postojeća verzija s "
                                      "nastavak.pt = NASTAVAK prekinutog treninga")
    ap.add_argument("--verzija-isjecaka", help="verzija rezanja, npr. v1 (zadano: najnovija gotova)")
    ap.add_argument("--epohe-a", type=int, default=P["epohe_a"], help="epohe koraka A (samo glava)")
    ap.add_argument("--epohe-b", type=int, default=P["epohe_b"], help="epohe koraka B (fino podešavanje)")
    ap.add_argument("--lr-a", type=float, default=P["lr_a"])
    ap.add_argument("--lr-b", type=float, default=P["lr_b"])
    ap.add_argument("--od-bloka", type=int, default=P["od_bloka"],
                    help="u koraku B odmrzni features[N:] (manji N = više slojeva se uči)")
    ap.add_argument("--batch", type=int, default=pokus["batch"])
    ap.add_argument("--radnika", type=int, default=4)
    ap.add_argument("--max-isjecaka-po-slici", type=int,
                    help="najviše toliko isječaka po slici (brže probe; zadano: svi)")
    ap.add_argument("--probni", action="store_true",
                    help="samo provjera: po 1 epoha A i B, 20 koraka")
    ap.add_argument("--cpu", action="store_true", help="bez GPU-a (MPS)")
    ap.add_argument("--samo-evaluacija", action="store_true",
                    help="ne trenira; učita najbolji_model.pt iz --verzija i evaluira")
    ap.add_argument("--evaluiraj-test", action="store_true",
                    help="evaluiraj i TEST skup (samo jednom, na kraju, za pobjednika pokusa!)")
    #: Pročitani argumenti.
    a = ap.parse_args()
    pokus = dict(pokus, batch=a.batch)

    random.seed(SEED)
    np.random.seed(SEED)
    torch.manual_seed(SEED)
    if not a.cpu and torch.backends.mps.is_available():
        #: Uređaj za računanje: GPU na Macu (MPS) ako je dostupan, inače procesor.
        device = torch.device("mps")
    else:
        device = torch.device("cpu")
        if not a.cpu:
            print("UPOZORENJE: MPS (GPU na Macu) nije dostupan – trening ide na procesoru i bit će spor!")
    print(f"PyTorch {torch.__version__}, torchvision {torchvision.__version__}, "
          f"uređaj: {device}  ('mps' = GPU na Macu)")

    #: Verzija isječaka i folder isječaka za svaku vrstu.
    v_isj, folderi = nadji_isjecke(pokus["isjecci_env"], a.verzija_isjecaka)
    #: Zapisi o svim isječcima.
    redovi = popis_isjecaka(folderi, a.max_isjecaka_po_slici)
    print(f"isječci: {pokus['isjecci_env']}/{v_isj}, ukupno {len(redovi)}")
    ispisi_brojeve(redovi)

    #: Folder pokusa sa svim verzijama.
    d_pokusa = os.path.join(IZLAZ, pokus["ime"] + ("_probni" if a.probni else ""))
    #: Verzija ovog treninga (zadana ili sljedeća slobodna).
    verzija = a.verzija or sljedeca_verzija(d_pokusa)
    #: Izlazni folder ovog treninga.
    out = os.path.join(d_pokusa, verzija)
    #: Datoteka najboljeg modela.
    putanja_modela = os.path.join(out, "najbolji_model.pt")
    #: Datoteka sa stanjem za nastavak prekinutog treninga.
    putanja_nastavka = os.path.join(out, "nastavak.pt")

    if a.samo_evaluacija:
        if not os.path.exists(putanja_modela):
            raise SystemExit(f"Nema modela: {putanja_modela}")
        #: Model koji se evaluira ili trenira.
        model = ucitaj_model(putanja_modela, device)
    else:
        if os.path.exists(putanja_modela) and not os.path.exists(putanja_nastavka):
            raise SystemExit(f"{out} je već istreniran. Za novi trening izostavi --verzija, "
                             f"za evaluaciju dodaj --samo-evaluacija.")
        #: Stanje prekinutog treninga (None = novi trening).
        st = (torch.load(putanja_nastavka, map_location="cpu", weights_only=False)
              if os.path.exists(putanja_nastavka) else None)
        os.makedirs(out, exist_ok=True)
        print(f"izlaz: {out}" + ("  (NASTAVAK prekinutog treninga)" if st else ""))
        with open(os.path.join(out, "labels.txt"), "w") as fh:
            fh.write("\n".join(KLASE) + "\n")
        spremi_podjelu(redovi, out)

        #: Isječci za učenje.
        train = [r for r in redovi if r["skup"] == "train"]
        #: Isječci za provjeru; kod --probni mali uzorak iz SVIH vrsta (val je poredan po vrstama).
        val = [r for r in redovi if r["skup"] == "val"]
        if a.probni:
            val = val[::max(1, len(val) // (5 * a.batch))]
        #: Učitavač train isječaka (s augmentacijom).
        ld_train = napravi_loader(train, pokus["velicina"], pokus["kanali"], a.batch, True, a.radnika, klasa_dataseta)
        #: Učitavač val isječaka (bez augmentacije).
        ld_val = napravi_loader(val, pokus["velicina"], pokus["kanali"], a.batch, False, a.radnika, klasa_dataseta)
        #: Ograničenje broja koraka po epohi (samo kod --probni).
        max_koraka = 20 if a.probni else None
        #: Broj koraka po epohi.
        koraka = min(len(ld_train), max_koraka or len(ld_train))
        #: Za svaki korak: (broj epoha, learning rate, patience). Korak A nema rano zaustavljanje.
        plan = {"A": (1 if a.probni else a.epohe_a, a.lr_a, float("inf")),
                "B": (1 if a.probni else a.epohe_b, a.lr_b, P["patience_b"])}

        #: Broj train isječaka po klasi.
        broj = Counter(r["klasa"] for r in train)
        #: Težine klasa: rjeđe vrste imaju veću težinu.
        tezine = [len(train) / (len(KLASE) * broj[k]) for k in range(len(KLASE))]
        #: Funkcija gubitka s težinama klasa.
        loss_train = nn.CrossEntropyLoss(weight=torch.tensor(tezine, dtype=torch.float32, device=device),
                                         label_smoothing=P["label_smoothing"])

        if not st:
            print("učitavam ImageNet težine (prvi put se skinu, ~21 MB) …", flush=True)
        model = EfficientNetB0ImageNet(P["dropout"], imagenet=not st).to(device)
        if st:
            model.load_state_dict(st["model"])
        #: Najmanji val_loss do sada.
        najbolji_val_loss = st["najbolji_val_loss"] if st else float("inf")

        if not st:
            _spremi_json(os.path.join(out, "postavke.json"), dict(
                pokus=pokus, **P, epohe_a_zadano=plan["A"][0], epohe_b_zadano=plan["B"][0],
                lr_a_zadano=a.lr_a, lr_b_zadano=a.lr_b, od_bloka_zadano=a.od_bloka,
                pocetne_tezine="torchvision EfficientNet_B0_Weights.IMAGENET1K_V1",
                seed=SEED, isjecci=f"{pokus['isjecci_env']}/{v_isj}",
                max_isjecaka_po_slici=a.max_isjecaka_po_slici, probni=a.probni,
                tezine_klasa={KLASE[k]: round(v, 3) for k, v in enumerate(tezine)},
                torch=torch.__version__, torchvision=torchvision.__version__, uredjaj=str(device),
                parametara=sum(p.numel() for p in model.parameters()), klase=KLASE))
        #: Datoteka s poviješću treninga po epohama.
        put_povijesti = os.path.join(out, "povijest.csv")
        if not os.path.exists(put_povijesti):
            with open(put_povijesti, "w", newline="") as fh:
                csv.writer(fh).writerow(["korak", "epoha", "loss", "tocnost", "val_loss", "val_tocnost",
                                         "lr", "trajanje_s"])

        #: Vrijeme početka treninga.
        t_start = time.time()
        for korak in ("A", "B"):
            if st and st["korak"] == "B" and korak == "A":
                continue
            #: Postavke trenutnog koraka.
            epohe, lr, patience = plan[korak]
            #: Broj parametara koji se uče u ovom koraku.
            uci_se = postavi_korak(model, korak, a.od_bloka)
            #: Parametri na koje se primjenjuje weight decay (matrice i konvolucije).
            s_decay = [p for p in model.parameters() if p.requires_grad and p.ndim > 1]
            #: Parametri bez weight decaya (npr. pomaci).
            bez_decay = [p for p in model.parameters() if p.requires_grad and p.ndim <= 1]
            #: Optimizator AdamW.
            opt = torch.optim.AdamW([dict(params=s_decay, weight_decay=P["weight_decay"]),
                                     dict(params=bez_decay, weight_decay=0.0)], lr=lr)
            #: Broj koraka zagrijavanja learning ratea.
            zagrij = min(koraka, max(1, epohe * koraka // 4))
            #: Raspored learning ratea.
            sched = torch.optim.lr_scheduler.LambdaLR(opt, lr_raspored(zagrij, epohe * koraka))
            #: Prva epoha i broj epoha zaredom bez boljeg val_lossa. Kod nastavka se čitaju iz
            #: spremljenog stanja (opt = None znači: A gotov, B počinje).
            pocetna_epoha, bez_poboljsanja = 1, 0
            if st and st["korak"] == korak and st["opt"] is not None:
                opt.load_state_dict(st["opt"])
                sched.load_state_dict(st["sched"])
                pocetna_epoha, bez_poboljsanja = st["epoha"] + 1, st["bez_poboljsanja"]
                print(f"nastavljam korak {korak} od epohe {pocetna_epoha}")
            print(f"\n=== KORAK {korak}: {'samo glava (baza zamrznuta)' if korak == 'A' else f'fino podešavanje features[{a.od_bloka}:]'}"
                  f" – {uci_se:,} parametara se uči, lr {lr:g}, do {epohe} epoha, {koraka} koraka po epohi ===",
                  flush=True)

            for epoha in range(pocetna_epoha, epohe + 1):
                #: Vrijeme početka epohe.
                t0 = time.time()
                #: Prosječni loss i točnost na train isječcima.
                loss, tocnost = treniraj_epohu(model, ld_train, opt, sched, loss_train, device,
                                               epoha, epohe, max_koraka)
                #: Izlazi modela i stvarne oznake na val isječcima.
                logiti, y = predvidi(model, ld_val, device)
                #: Loss na val isječcima (bez težina klasa).
                val_loss = F.cross_entropy(logiti, y, label_smoothing=P["label_smoothing"]).item()
                #: Točnost na val isječcima (0–1).
                val_tocnost = (logiti.argmax(1) == y).float().mean().item()
                #: Trajanje epohe, a poslije petlje cijelog treninga (sekunde).
                trajanje = time.time() - t0
                with open(put_povijesti, "a", newline="") as fh:
                    csv.writer(fh).writerow([korak, epoha, round(loss, 5), round(tocnost, 5),
                                             round(val_loss, 5), round(val_tocnost, 5),
                                             f"{opt.param_groups[0]['lr']:.3g}", round(trajanje)])
                if val_loss < najbolji_val_loss:
                    najbolji_val_loss, bez_poboljsanja = val_loss, 0
                    spremi_model(model, putanja_modela, pokus)
                    #: Dodatak ispisu: je li epoha najbolja do sada.
                    oznaka = "  * najbolji do sada, spremljen"
                else:
                    bez_poboljsanja += 1
                    oznaka = (f"  (bez poboljšanja {bez_poboljsanja}/{patience})" if korak == "B"
                              else "  (bez poboljšanja)")
                print(f"KORAK {korak} EPOHA {epoha}/{epohe}: loss {loss:.4f}  točnost {tocnost:.3f}  |  "
                      f"val_loss {val_loss:.4f}  val_točnost {val_tocnost:.3f}  |  {trajanje / 60:.1f} min{oznaka}",
                      flush=True)

                #: Privremena datoteka stanja, da prekid ne pokvari postojeću.
                tmp = putanja_nastavka + ".tmp"
                #: Je li ovo zadnja epoha koraka A; nastavak tada kreće od koraka B.
                gotov_a = korak == "A" and epoha == epohe
                torch.save(dict(model=model.state_dict(),
                                korak="B" if gotov_a else korak,
                                epoha=0 if gotov_a else epoha,
                                opt=None if gotov_a else opt.state_dict(),
                                sched=None if gotov_a else sched.state_dict(),
                                bez_poboljsanja=0 if gotov_a else bez_poboljsanja,
                                najbolji_val_loss=najbolji_val_loss), tmp)
                os.replace(tmp, putanja_nastavka)

                if bez_poboljsanja >= patience:
                    print(f"rano zaustavljanje: val_loss nije bolji {bez_poboljsanja} epoha zaredom")
                    break
            #: Spremljeno stanje vrijedi samo za prvi korak nakon nastavka.
            st = None

        trajanje = time.time() - t_start
        os.remove(putanja_nastavka)
        #: Postavke treninga dopunjene trajanjem i najboljim val_lossom.
        postavke = json.load(open(os.path.join(out, "postavke.json")))
        postavke["trajanje_treninga_min"] = round(postavke.get("trajanje_treninga_min", 0) + trajanje / 60, 1)
        postavke["najbolji_val_loss"] = round(najbolji_val_loss, 5)
        postavke["zavrseno"] = time.strftime("%Y-%m-%d %H:%M:%S")
        _spremi_json(os.path.join(out, "postavke.json"), postavke)
        print(f"trening gotov za {trajanje / 60:.1f} min")
        model = ucitaj_model(putanja_modela, device)

    if a.probni:
        print("probni trening gotov – kod radi. Za pravi trening pokreni bez --probni.")
        return
    evaluiraj(model, redovi, pokus, "val", out, device, a.radnika)
    if a.evaluiraj_test:
        evaluiraj(model, redovi, pokus, "test", out, device, a.radnika)
    print(f"\nrezultati: {out}")


if __name__ == "__main__":
    raise SystemExit("Pokreni jednu od skripti EfficientNetB0_*.py iz foldera ImageNetNeovisan, ne ovu datoteku.")
