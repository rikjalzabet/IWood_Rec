"""EfficientNet-B0 + ImageNet – v2 sivo: v1 augmentacija – CRNO-BIJELI isječci 500 x 500.

Isto kao EfficientNetB0_ImageNet_v1_boja.py (ImageNet težine, koraci A i B, v1
augmentacija: bilo koji kut 0–360° + perspektiva + zrcaljeni rub 300 px), a razlika je SAMO u
ulaznim slikama: crno-bijeli (sivi, 1 kanal) isječci iz rezanje500x500_i_crnoBijelo.py.

Model: ImageNet mreža očekuje 3 kanala (RGB). Sivi isječak se unutar modela kopira u sva 3
kanala (trening_imagenet.EfficientNetB0ImageNet.forward: x.expand(-1, 3, -1, -1)), pa ImageNet
težine rade i na sivim slikama. Augmentacija v1 (klasa IsjecciDatasetV1) radi i na 1 kanalu;
svjetlina/kontrast se mijenjaju kao i kod slika u boji.

NEOVISNA KOPIJA model_i_mobile_app/model/EfficientNetB0_ImageNet_v2_KORISTI_blackWhite500x500slike.py – uvozi samo
datoteke iz foldera ImageNetNeovisan/.

Pokus: koliko točnosti model izgubi kad ne vidi boju drva (samo teksturu: godove, pore, zrake).
Usporedba: EfficientNetB0_ImageNet_v1_boja.py (u boji, ista augmentacija).

Ulaz: isječci 500 x 500, sivi
      iz REZANJE_SLIKA_SIVO_DIR (iz .env)/<verzija>/<drvo>/<drvo>_dobraSlika/
      (prvo pokreni: python3 RezanjeSlika/RezanjeSlike500x500_sivo.py za svih 6 drva)
Izlaz: IZLAZ_TRENINGA_DIR (iz .env)/EfficientNetB0_ImageNet_v2_sivo/<vN>/

Pokretanje (iz foldera cijeli_python_kod/, u .venv s torch + torchvision):
    python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v2_sivo.py --probni
    caffeinate -i python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v2_sivo.py
    python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v2_sivo.py --verzija v1   # nastavak
    python3 ImageNetNeovisan/EfficientNetB0_ImageNet_v2_sivo.py --verzija v1 --samo-evaluacija
Ostale opcije: --help.
"""
from EfficientNetB0_ImageNet_v1_boja import IsjecciDatasetV1
from trening_imagenet import main

#: Podaci pokusa koji se predaju funkciji main. Augmentacija je ista kao u boji (klasa
#: IsjecciDatasetV1 iz v1 datoteke).
POKUS = dict(
    #: Vlastiti izlazni folder.
    ime="EfficientNetB0_ImageNet_v2_sivo",
    #: Ključ u .env: crno-bijeli isječci (RezanjeSlike500x500_sivo.py).
    isjecci_env="REZANJE_SLIKA_SIVO_DIR",
    #: Isječak je 500 x 500 px.
    velicina=500,
    #: Sivi tonovi (1 kanal); model ga sam proširi na 3 kanala.
    kanali=1,
    #: Isto kao kod ostalih 500 x 500 pokusa (pošten pokus).
    batch=8,
)

if __name__ == "__main__":
    main(POKUS, IsjecciDatasetV1)
