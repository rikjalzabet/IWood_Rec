"""EfficientNet-B0 + ImageNet – v3 sivo: CRNO-BIJELI isječci 500 x 500 + v1 augmentacija + LOŠI UVJETI
SNIMANJA (zamućenje, svjetlina, kontrast, sjena, šum, JPEG).

Isto kao EfficientNetB0_ImageNet_v2_sivo.py (UVIJEK sivi isječci iz
REZANJE_SLIKA_SIVO_DIR, ista podjela train/val/test, isti koraci A i B, iste epohe),
a razlikuje se SAMO augmentacija train isječaka. Promjene su u 4 NEOVISNE skupine; svaka se za
svaki isječak (u svakoj epohi iznova) uključi s vjerojatnošću 0,5, neovisno o ostalima:

    skupina      što radi                                                   uz p = 0,5
    1 stupnjevi  kut 0–360°, perspektiva (pola), zoom 0,8–1,25 (kao v1)     50 % isječaka
    2 blur       Gauss σ 0,5–3 px ili pokret (trešnja ruke) 5–21 px         50 %
    3 svjetlina  × 0,45–1,6 (+ ponekad kontrast, gama, sjena)               50 %
    4 šum        σ 0,01–0,05 (+ ponekad JPEG kvalitete 30–90)               50 %
    zrcaljenje   vodoravno / okomito, svako 50 % (ne kvari sliku)           uvijek nasumično

Koliko promjena dobije isječak: 0 → 6,25 % (čisto siva, „dobra” slika), 1 → 25 %, 2 → 37,5 %,
3 → 25 %, sve 4 → 6,25 %. Model tako vidi sve kombinacije. Vjerojatnosti i jačine su u
degradacije.V3_POSTAVKE.

Cilj: model uči prepoznati drvo i na LOŠOJ fotografiji mobitelom (mutno, pretamno, presvijetlo,
sjena, šum), ne samo na dobroj. Val i test isječci se i dalje NE augmentiraju – ocjena je
usporediva s v1 i v2. Koliko je model stvarno otporniji mjeri ../NakonTreniranja_dodatno_pregled/robusnost_pregled.py (isti val isječci
s namjerno pokvarenom kvalitetom, za v1 boja / v2 sivo / v3 sivo).
Sve degradacije su u degradacije.py (tamo je i objašnjenje „miješanja dijelova”).
Objašnjenje augmentacije: model_i_mobile_app/model/README_augmentacija.md (pogl. 8 – v3).

NEOVISNA KOPIJA model_i_mobile_app/model/EfficientNetB0_ImageNet_v3_sivo_blur_svjetlina.py (ista augmentacija, isti
podaci, ista podjela) – uvozi samo datoteke iz foldera ImageNetNeovisan/. Klasa IsjecciDatasetV3
izravno se preda funkciji main(POKUS, IsjecciDatasetV3) – nema zamjene klase (monkey patching).

Ulaz: sivi isječci iz REZANJE_SLIKA_SIVO_DIR (iz .env)/<verzija>/
      (isti kao v2 sivo – ništa se ne reže ponovno)
Izlaz: IZLAZ_TRENINGA_DIR (iz .env)/EfficientNetB0_ImageNet_v3_sivo_blur_svjetlina/<vN>/

Pokretanje (iz foldera cijeli_python_kod/, u .venv s torch + torchvision):
    python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v3_sivo_blur_svjetlina.py --probni          # par minuta: radi li sve
    caffeinate -i python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v3_sivo_blur_svjetlina.py     # pravi trening (A 3 + B do 10 epoha)
    python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v3_sivo_blur_svjetlina.py --verzija v1      # nastavak prekinutog treninga
    python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v3_sivo_blur_svjetlina.py --verzija v1 --samo-evaluacija
    python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v3_sivo_blur_svjetlina.py --primjeri      # samo HTML s primjerima augmentacije, bez treninga
Ostale opcije: --help (iste kao kod v2).
"""
import base64
import html
import io
import os
import sys

import torch
from PIL import Image
from torchvision.transforms import InterpolationMode, v2

import EfficientNetB0_ImageNet_v1_boja as v1mod
import degradacije
import zajednicko_imagenet
from trening_imagenet import main


class IsjecciDatasetV3(v1mod.IsjecciDatasetV1):
    """v1 geometrija (kut 0–360°, perspektiva, zrcaljenje, zoom) + v3 fotometrija
    (degradacije.nasumicne_degradacije).

    Val/test: bez augmentacije, kao v1. Postavke geometrije (PAD_V1, PERSPEKTIVA, ZOOM_V1) su iz v1
    datoteke.
    """

    def __init__(self, redovi, vel, kanali, trening):
        """Pripremi skup podataka i geometrijski dio v3 augmentacije.

        :param redovi: zapisi o isječcima
        :param vel: stranica isječka u pikselima
        :param kanali: 3 = boja, 1 = sivo
        :param trening: True = primijeni augmentaciju
        """
        super().__init__(redovi, vel, kanali, trening)
        #: Širina zrcaljenog ruba u pikselima.
        pad = int(vel * v1mod.PAD_V1)
        #: Nasumično vodoravno i okomito zrcaljenje.
        self.zrcaljenje = v2.Compose([v2.RandomHorizontalFlip(), v2.RandomVerticalFlip()])
        #: Skupina 1 „stupnjevi” = v1 geometrija BEZ zrcaljenja i BEZ v1 ColorJitter-a.
        self.stupnjevi = v2.Compose([
            v2.Pad(pad, padding_mode="reflect"),
            v2.RandomPerspective(distortion_scale=v1mod.PERSPEKTIVA, p=v1mod.PERSPEKTIVA_P,
                                 interpolation=InterpolationMode.BILINEAR),
            v2.RandomAffine(degrees=180, scale=v1mod.ZOOM_V1, interpolation=InterpolationMode.BILINEAR),
            v2.CenterCrop(vel),
        ])

    def augmentiraj(self, x, popis=None):
        """Primijeni zrcaljenje, skupinu 1 (kut, perspektiva, zoom) i skupine 2–4 (blur, svjetlina,
        šum).

        :param x: isječak float [C, H, W] 0–1
        :param popis: lista u koju se upiše što je primijenjeno (None = nova lista)
        :return: (augmentirani isječak, popis primijenjenih skupina)
        """
        popis = [] if popis is None else popis
        x = self.zrcaljenje(x)
        if float(torch.rand(())) < degradacije.V3_POSTAVKE["p_stupnjevi"]:
            x = self.stupnjevi(x)
            popis.append("stupnjevi")
        return degradacije.nasumicne_degradacije(x, popis=popis), popis

    def __getitem__(self, i):
        """Isječak na zadanom mjestu; train isječci su augmentirani, a val/test nisu (kao v1).

        :param i: redni broj isječka
        :return: (tensor uint8 [C, vel, vel], oznaka klase)
        """
        #: Isječak uint8 [1, vel, vel] (sivo) provjerene veličine i njegova klasa.
        x, oznaka = self.ucitaj(i)
        if not self.trening:
            return x, oznaka
        #: Augmentirani isječak (float 0–1).
        x, _ = self.augmentiraj(x.float() / 255.0)
        x = (x.clamp(0, 1) * 255).round().to(torch.uint8)
        return x, oznaka


#: Podaci pokusa koji se predaju funkciji main.
POKUS = dict(
    #: Vlastiti izlazni folder.
    ime="EfficientNetB0_ImageNet_v3_sivo_blur_svjetlina",
    #: Ključ u .env: isti sivi isječci kao v2 sivo.
    isjecci_env="REZANJE_SLIKA_SIVO_DIR",
    #: Isječak je 500 x 500 px.
    velicina=500,
    #: Sivi tonovi (1 kanal); model ga sam proširi na 3 kanala.
    kanali=1,
    #: Isto kao ostali 500 x 500 pokusi (pošten pokus).
    batch=8,
)


def primjeri(broj_isjecaka=6, inacica=10):
    """Spremi HTML s nekoliko train isječaka (po jedan svake vrste) i njihovim v3 inačicama, bez
    treninga.

    :param broj_isjecaka: najveći broj isječaka
    :param inacica: broj nasumičnih inačica po isječku
    """
    #: Folder isječaka za svaku vrstu.
    _, folderi = zajednicko_imagenet.nadji_isjecke(POKUS["isjecci_env"])
    #: Train isječci, najviše jedan po slici.
    redovi = [r for r in zajednicko_imagenet.popis_isjecaka(folderi, 1) if r["skup"] == "train"]
    #: Generator za odabir isječaka sa stalnim sjemenom.
    g = torch.Generator().manual_seed(zajednicko_imagenet.SEED)
    #: Odabrani isječci, po jedan svake vrste.
    odabir = []
    for drvo in zajednicko_imagenet.KLASE:
        #: Train isječci trenutne vrste.
        rr = [r for r in redovi if r["drvo"] == drvo]
        odabir.append(rr[int(torch.randint(len(rr), (), generator=g))])
    odabir = odabir[:broj_isjecaka]
    #: Skup podataka s v3 augmentacijom.
    ds = IsjecciDatasetV3(odabir, POKUS["velicina"], POKUS["kanali"], trening=True)
    torch.manual_seed(zajednicko_imagenet.SEED)

    def b64(x):
        """Pretvori isječak u smanjeni JPEG (200 x 200) zapisan kao base64, za umetanje u HTML.

        :param x: isječak uint8 [C, H, W]
        :return: base64 tekst slike
        """
        #: Pikseli u obliku koji prima PIL.
        a = x[0].numpy() if x.shape[0] == 1 else x.permute(1, 2, 0).numpy()
        #: Međuspremnik za JPEG.
        buf = io.BytesIO()
        Image.fromarray(a).resize((200, 200), Image.BILINEAR).save(buf, "JPEG", quality=85)
        return base64.b64encode(buf.getvalue()).decode()

    #: HTML dijelovi, po jedan za svaki isječak.
    redci = []
    for i, r in enumerate(odabir):
        #: Isječak bez augmentacije.
        orig, _ = ds.ucitaj(i)
        #: HTML oznake slika: original i inačice.
        slike = [f"<figure><img src='data:image/jpeg;base64,{b64(orig)}'><figcaption>original</figcaption></figure>"]
        for j in range(inacica):
            #: Nasumična inačica i popis primijenjenih promjena.
            x, popis = ds.augmentiraj(orig.float() / 255.0)
            x = (x.clamp(0, 1) * 255).round().to(torch.uint8)
            #: Tekst ispod slike.
            opis = html.escape(", ".join(popis) if popis else "bez promjene (samo sivo)")
            slike.append(f"<figure><img src='data:image/jpeg;base64,{b64(x)}'><figcaption>{opis}</figcaption></figure>")
        redci.append(f"<h3>{html.escape(r['drvo'])} – <code>{html.escape(os.path.basename(r['putanja']))}</code></h3>"
                     f"<div class='red'>{''.join(slike)}</div>")
    os.makedirs(zajednicko_imagenet.IZLAZ, exist_ok=True)
    #: Putanja izlazne HTML datoteke.
    put = os.path.join(zajednicko_imagenet.IZLAZ, "augmentacija_v3_primjeri.html")
    with open(put, "w", encoding="utf-8") as fh:
        fh.write("<!DOCTYPE html><html lang='hr'><head><meta charset='utf-8'><title>v3 augmentacija</title>"
                 "<style>body{font-family:-apple-system,Helvetica,Arial,sans-serif;margin:24px;background:#f4f4f2}"
                 ".red{display:flex;flex-wrap:wrap;gap:8px}figure{margin:0}figcaption{font-size:11px;color:#555}"
                 "img{width:200px;height:200px;border-radius:4px}figcaption{max-width:200px}</style></head><body>"
                 "<h1>v3 augmentacija – primjeri train isječaka</h1>"
                 "<p>Svaka inačica je nasumična. 4 neovisne skupine (stupnjevi, blur, svjetlina, šum), svaka s vjerojatnošću 0,5, "
                 "plus nasumično zrcaljenje. Ispod slike piše što je primijenjeno. Model u svakoj epohi vidi drugu inačicu.</p>"
                 + "".join(redci) + "</body></html>")
    print(f"primjeri: {put}")


if __name__ == "__main__":
    if "--primjeri" in sys.argv:
        primjeri()
    else:
        main(POKUS, IsjecciDatasetV3)
