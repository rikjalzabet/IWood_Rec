"""EfficientNet-B0 + ImageNet – isječci 500 x 500, u boji – v1 boja: JAČA AUGMENTACIJA (svi kutovi + perspektiva).

Isto kao EfficientNetB0_modelZa500x500ImageNet.py (isti podaci, ista podjela train/val/test,
isti koraci A i B, iste epohe), a razlikuje se SAMO augmentacija train isječaka:

                            početna verzija (model_i_mobile_app/model/         v1 boja (ova datoteka)
                            EfficientNetB0_modelZa500x500ImageNet.py,
                            NIJE u ovom folderu – samo za usporedbu)
    okret                   0/90/180/270° + mala rotacija ±10°             BILO KOJI KUT 0–360°
    perspektiva             nema                                            u 50 % isječaka, kao da je
                                                                            mobitel nagnut prema dasci
    zrcaljeni rub (pad)     ¼ isječka (125 px) → platno 750 x 750          PAD_V1 (vidi dolje) → veće platno
    zrcaljenje, zoom,       isto                                            isto
    svjetlina/kontrast

Cilj: model uči i fotografije snimljene nakrivljeno i ukoso (iz više kutova), ne samo ravno odozgo.
Objašnjenje augmentacije: model_i_mobile_app/model/README_augmentacija.md (pogl. 7; ondje se još zove v2).

NEOVISNA KOPIJA model_i_mobile_app/model/EfficientNetB0_modelZa500x500ImageNet_v2.py (ondje se još zove v2; ista augmentacija, isti podaci,
ista podjela) – uvozi samo datoteke iz foldera ImageNetNeovisan/.

Kako radi: klasa IsjecciDatasetV1 nasljeđuje osnovnu zajednicko_imagenet.IsjecciDataset (učitavanje
bez augmentacije) i dodaje v1 augmentaciju train isječaka. Klasa se izravno preda funkciji
main(POKUS, IsjecciDatasetV1) – nema zamjene klase u tuđem modulu (monkey patching).
Val i test isječci se NE augmentiraju.

Ulaz: isječci 500 x 500 u boji
      iz REZANJE_SLIKA_BOJA_DIR (iz .env)/<verzija>/<drvo>/<drvo>_dobraSlika/
Izlaz: IZLAZ_TRENINGA_DIR (iz .env)/EfficientNetB0_ImageNet_v1_boja/<vN>/

Pokretanje (iz foldera cijeli_python_kod/, u .venv s torch + torchvision):
    python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v1_boja.py --probni          # par minuta: radi li sve
    caffeinate -i python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v1_boja.py     # pravi trening (A 3 + B do 10 epoha)
    python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v1_boja.py --verzija v1      # nastavak prekinutog treninga
    python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v1_boja.py --verzija v1 --samo-evaluacija
Ostale opcije: --help.
"""
import torch
from torchvision.transforms import InterpolationMode, v2

import zajednicko_imagenet
from trening_imagenet import main

#: Zrcaljeni rub = 0,6 x veličina isječka sa svake strane (500 → 300 px, platno 1100 x 1100).
PAD_V1 = 0.6
#: Jačina perspektive (0 = nema; 0,2 = kutovi platna pomaknu se do 20 % prema unutra).
PERSPEKTIVA = 0.2
#: U koliko isječaka se primijeni perspektiva (50 %).
PERSPEKTIVA_P = 0.5
#: Raspon uvećanja/umanjenja (isto kao u početnoj verziji; rub od 0,6 je dovoljan i uz 0,8).
ZOOM_V1 = (0.8, 1.25)


class IsjecciDatasetV1(zajednicko_imagenet.IsjecciDataset):
    """Osnovna zajednicko_imagenet.IsjecciDataset + v1 augmentacija train isječaka (svi kutovi +
    perspektiva).

    Učitavanje, provjera veličine i val/test (bez augmentacije) su iz osnovne klase.
    """

    def __init__(self, redovi, vel, kanali, trening):
        """Pripremi skup podataka i v1 augmentaciju.

        :param redovi: zapisi o isječcima
        :param vel: stranica isječka u pikselima
        :param kanali: 3 = boja, 1 = sivo
        :param trening: True = primijeni augmentaciju
        """
        super().__init__(redovi, vel, kanali, trening)
        #: Širina zrcaljenog ruba u pikselima.
        pad = int(vel * PAD_V1)
        #: v1 augmentacija, ovim redoslijedom:
        #: 1) zrcaljenje vodoravno/okomito
        #: 2) ZRCALJENI rub (reflect) – veće platno; rubovi su zrcalna slika drva, ne crna boja
        #: 3) perspektiva – kao da je mobitel nagnut prema dasci (pola isječaka)
        #: 4) rotacija pod BILO KOJIM kutom (±180°) + zoom
        #: 5) izrez sredine natrag na vel x vel – prazni kutovi iz koraka 3–4 ostaju u odbačenom
        #:   rubu
        #: 6) svjetlina i kontrast (BEZ hue – boja je važna)
        self.aug = v2.Compose([
            v2.RandomHorizontalFlip(),
            v2.RandomVerticalFlip(),
            v2.Pad(pad, padding_mode="reflect"),
            v2.RandomPerspective(distortion_scale=PERSPEKTIVA, p=PERSPEKTIVA_P,
                                 interpolation=InterpolationMode.BILINEAR),
            v2.RandomAffine(degrees=180, scale=ZOOM_V1, interpolation=InterpolationMode.BILINEAR),
            v2.CenterCrop(vel),
            v2.ColorJitter(brightness=0.2, contrast=0.2),
        ])

    def __getitem__(self, i):
        """Isječak na zadanom mjestu; train isječci su augmentirani, a val/test nisu.

        :param i: redni broj isječka
        :return: (tensor uint8 [C, vel, vel], oznaka klase)
        """
        #: Isječak uint8 [C, vel, vel] provjerene veličine i njegova klasa.
        x, oznaka = self.ucitaj(i)
        if not self.trening:
            return x, oznaka
        x = x.float() / 255.0
        x = self.aug(x)
        x = (x.clamp(0, 1) * 255).round().to(torch.uint8)
        return x, oznaka


#: Podaci pokusa koji se predaju funkciji main.
POKUS = dict(
    #: Izlazni folder (u IZLAZ_TRENINGA_DIR).
    ime="EfficientNetB0_ImageNet_v1_boja",
    #: Ključ u .env: folder isječaka u boji (RezanjeSlika).
    isjecci_env="REZANJE_SLIKA_BOJA_DIR",
    #: Isječak je 500 x 500 px.
    velicina=500,
    #: RGB.
    kanali=3,
    #: Isto kao ostali 500 x 500 pokusi (pošten pokus).
    batch=8,
)

if __name__ == "__main__":
    main(POKUS, IsjecciDatasetV1)
