"""Putanje iz datoteke .env (u ovom folderu, cijeli_python_kod/).

Sve skripte u cijeli_python_kod/ čitaju putanje do podataka i izlaza OVDJE, umjesto da su upisane
u kod. Na drugom računalu dovoljno je promijeniti .env (predložak: .env.primjer).

Pravila:
  • redak  KLJUC=vrijednost  (prazni retci i retci koji počinju s # se preskaču; navodnici oko
    vrijednosti su dopušteni);
  • relativna putanja računa se od foldera u kojem je .env (cijeli_python_kod/);
  • varijabla okoline istog imena ima prednost pred .env (npr. IZLAZ_TRENINGA_DIR=/tmp/x python3 …);
  • ne treba nikakav dodatni paket (python-dotenv).

Upotreba u skripti:
    from putanje import putanja
    REZULTATI = putanja("REZULTATI_OBRADE_DIR")
"""
from __future__ import annotations

import os

#: Apsolutna putanja foldera u kojem je ova datoteka (cijeli_python_kod/).
OVDJE = os.path.dirname(os.path.abspath(__file__))
#: Putanja datoteke .env s postavkama putanja.
ENV_DATOTEKA = os.path.join(OVDJE, ".env")
#: Pročitane vrijednosti iz .env (None dok se datoteka prvi put ne pročita).
_vrijednosti: dict[str, str] | None = None


def _ucitaj() -> dict[str, str]:
    """Pročita .env pri prvom pozivu, a poslije vraća već pročitane vrijednosti.

    :return: rječnik ključ -> vrijednost (prazan ako .env ne postoji)
    """
    global _vrijednosti
    if _vrijednosti is None:
        _vrijednosti = {}
        if os.path.exists(ENV_DATOTEKA):
            with open(ENV_DATOTEKA, encoding="utf-8") as fh:
                for redak in fh:
                    redak = redak.strip()
                    if not redak or redak.startswith("#") or "=" not in redak:
                        continue
                    #: Ključ i vrijednost iz trenutnog retka.
                    kljuc, vrijednost = redak.split("=", 1)
                    _vrijednosti[kljuc.strip()] = vrijednost.strip().strip('"').strip("'")
    return _vrijednosti


def putanja(kljuc: str) -> str:
    """Apsolutna putanja za `kljuc` iz okoline ili .env. Ako je nema, program stane s porukom.

    :param kljuc: naziv varijable okoline ili ključa u .env
    :return: normalizirana apsolutna putanja
    """
    #: Zadana putanja; varijabla okoline ima prednost pred .env.
    vrijednost = os.environ.get(kljuc) or _ucitaj().get(kljuc)
    if not vrijednost:
        raise SystemExit(f"Nema putanje '{kljuc}'. Dodaj je u {ENV_DATOTEKA} "
                         f"(predložak: {os.path.join(OVDJE, '.env.primjer')}).")
    vrijednost = os.path.expanduser(vrijednost)
    if not os.path.isabs(vrijednost):
        vrijednost = os.path.join(OVDJE, vrijednost)
    return os.path.normpath(vrijednost)
