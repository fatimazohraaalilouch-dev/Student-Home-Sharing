"""Indice de risque d'une annonce (S3-A3).

L'indice mesure des SIGNAUX D'ATTENTION, jamais une accusation : une annonce « à surveiller » n'est pas
une annonce frauduleuse. Chaque règle est explicite, chiffrée et accompagnée d'une raison lisible ; les
points s'additionnent (maximum 100). Une donnée absente (pas assez d'annonces voisines pour un prix de
référence, pas de photo exploitable...) ne compte ni pour ni contre l'annonce : la règle est ignorée.

Les données arrivent déjà réunies par l'API (aucun accès à la base ici, aucune identité) :
description et prix de l'annonce, empreintes de ses photos, annonces d'autres propriétaires à comparer
(description et empreintes seulement) et prix des annonces voisines de même type.

Règles (points) :
- description très proche d'une autre annonce (TF-IDF, similarité cosinus) : >= 0,90 -> 30 ; >= 0,75 -> 15
- photos retrouvées dans d'autres annonces (phash, distance de Hamming <= 6 sur 64 bits) :
  au moins la moitié des photos -> 40 ; au moins une -> 25
- loyer par rapport à la médiane de la zone (au moins 5 annonces voisines) :
  moins de 50 % de la médiane -> 35 ; moins de 70 % -> 15 ; plus de 200 % -> 10
- moins de 3 photos -> 10
- description de moins de 40 caractères -> 10

Niveaux (décision 46 de docs/DECISIONS.md) : LOW < 35 <= MEDIUM < 65 <= HIGH.
"""
from __future__ import annotations

import math
import re
import statistics
import unicodedata
from collections import Counter

LEVEL_MEDIUM_MIN = 35
LEVEL_HIGH_MIN = 65

# Description
MIN_TOKENS = 8            # en dessous, la similarité n'a pas de sens (texte trop court pour être comparé)
DESC_HIGH_SIM = 0.90
DESC_MEDIUM_SIM = 0.75
DESC_HIGH_POINTS = 30
DESC_MEDIUM_POINTS = 15
SHORT_DESCRIPTION_CHARS = 40
SHORT_DESCRIPTION_POINTS = 10

# Photos
PHASH_BITS = 64
PHASH_MAX_DISTANCE = 6    # dHash : une recompression ou un léger recadrage change quelques bits
PHOTO_MAJORITY_POINTS = 40
PHOTO_SOME_POINTS = 25
MIN_PHOTOS = 3
FEW_PHOTOS_POINTS = 10

# Prix
MIN_ZONE_SAMPLES = 5
PRICE_VERY_LOW_RATIO = 0.5
PRICE_LOW_RATIO = 0.7
PRICE_HIGH_RATIO = 2.0
PRICE_VERY_LOW_POINTS = 35
PRICE_LOW_POINTS = 15
PRICE_HIGH_POINTS = 10

_STOPWORDS = frozenset(
    # français
    "les des une est pas par pour avec dans sur aux qui que quoi plus tres tout tous cette ces ses son sont "
    "vous nous mais ainsi chez entre sans sous elle ils elles etre avoir fait comme aussi "
    # anglais
    "the and for with this that are was were has have from your you our its not but all can will "
    .split()
)


# ---------- texte : TF-IDF ----------

def tokenize(text: str | None) -> list[str]:
    """Mots en minuscules, sans accents latins, sans mots vides ni mots de moins de 3 lettres.
    Les lettres arabes sont conservées (\\w couvre l'Unicode)."""
    if not text:
        return []
    decomposed = unicodedata.normalize("NFKD", text.lower())
    stripped = "".join(c for c in decomposed if not unicodedata.combining(c))
    return [w for w in re.findall(r"\w+", stripped) if len(w) >= 3 and w not in _STOPWORDS and not w.isdigit()]


def _vectors(docs: list[list[str]]) -> list[dict[str, float]]:
    """Vecteurs TF-IDF normalisés (idf lissé : ln((1+N)/(1+df)) + 1, jamais nul)."""
    n = len(docs)
    df: Counter[str] = Counter()
    for tokens in docs:
        df.update(set(tokens))
    idf = {term: math.log((1 + n) / (1 + count)) + 1.0 for term, count in df.items()}
    vectors = []
    for tokens in docs:
        weights = {term: tf * idf[term] for term, tf in Counter(tokens).items()}
        norm = math.sqrt(sum(w * w for w in weights.values()))
        vectors.append({t: w / norm for t, w in weights.items()} if norm else {})
    return vectors


def description_similarity(target: str | None, others: list[str | None]) -> float:
    """Plus forte similarité cosinus (0 à 1) entre la description et celles des autres annonces.
    0 si la description ou toutes les autres sont trop courtes pour être comparées."""
    target_tokens = tokenize(target)
    if len(target_tokens) < MIN_TOKENS:
        return 0.0
    other_tokens = [t for t in (tokenize(o) for o in others) if len(t) >= MIN_TOKENS]
    if not other_tokens:
        return 0.0
    vectors = _vectors([target_tokens] + other_tokens)
    first, rest = vectors[0], vectors[1:]
    best = 0.0
    for v in rest:
        small, large = (first, v) if len(first) <= len(v) else (v, first)
        best = max(best, sum(w * large.get(t, 0.0) for t, w in small.items()))
    return min(1.0, best)


# ---------- photos : phash ----------

def _hash_value(value: str | None) -> int | None:
    if not isinstance(value, str) or not re.fullmatch(r"[0-9a-fA-F]{16}", value.strip()):
        return None
    return int(value.strip(), 16)


def hamming(a: int, b: int) -> int:
    return bin(a ^ b).count("1")


def photos_found_elsewhere(hashes: list[str], other_hashes: list[str]) -> tuple[int, int]:
    """(photos de l'annonce retrouvées ailleurs, photos exploitables). Une photo est « retrouvée »
    quand une photo d'une autre annonce est à moins de PHASH_MAX_DISTANCE bits de la sienne."""
    mine = [h for h in (_hash_value(x) for x in hashes) if h is not None]
    theirs = [h for h in (_hash_value(x) for x in other_hashes) if h is not None]
    found = sum(1 for m in mine if any(hamming(m, t) <= PHASH_MAX_DISTANCE for t in theirs))
    return found, len(mine)


# ---------- règles ----------

def _reason(code: str, passed: bool, text: str, points: int = 0) -> dict:
    return {"code": code, "passed": passed, "text": text, "points": 0 if passed else points}


def level_for(score: int) -> str:
    if score >= LEVEL_HIGH_MIN:
        return "HIGH"
    if score >= LEVEL_MEDIUM_MIN:
        return "MEDIUM"
    return "LOW"


def evaluate(description: str | None, price_monthly: float | None, photo_count: int, photo_hashes: list[str],
             others: list[dict], zone_prices: list[float]) -> dict:
    """Applique les règles. Renvoie {riskScore, level, reasons[{code, passed, text}]}.
    `reasons` contient les contrôles réussis (passed = true) ET les points d'attention (passed = false)."""
    reasons: list[dict] = []

    # 1. Description
    similarity = description_similarity(description, [o.get("description") for o in others])
    if len(tokenize(description)) >= MIN_TOKENS and any(len(tokenize(o.get("description"))) >= MIN_TOKENS for o in others):
        if similarity >= DESC_HIGH_SIM:
            reasons.append(_reason("DESCRIPTION_SIMILAR", False,
                                   "La description est presque identique à celle d'une autre annonce : à vérifier.",
                                   DESC_HIGH_POINTS))
        elif similarity >= DESC_MEDIUM_SIM:
            reasons.append(_reason("DESCRIPTION_SIMILAR", False,
                                   "La description ressemble beaucoup à celle d'une autre annonce.",
                                   DESC_MEDIUM_POINTS))
        else:
            reasons.append(_reason("DESCRIPTION_SIMILAR", True, "Description différente des autres annonces."))

    # 2. Photos
    other_hashes = [h for o in others for h in (o.get("photo_hashes") or [])]
    found, usable = photos_found_elsewhere(photo_hashes, other_hashes)
    if usable and other_hashes:
        if found * 2 >= usable:
            reasons.append(_reason("PHOTOS_REUSED", False,
                                   f"{found} photo(s) sur {usable} ressemblent à celles d'autres annonces : à vérifier.",
                                   PHOTO_MAJORITY_POINTS))
        elif found >= 1:
            reasons.append(_reason("PHOTOS_REUSED", False,
                                   f"{found} photo(s) sur {usable} ressemblent à celles d'une autre annonce.",
                                   PHOTO_SOME_POINTS))
        else:
            reasons.append(_reason("PHOTOS_REUSED", True, "Photos non retrouvées dans d'autres annonces."))

    # 3. Prix par rapport à la médiane de la zone
    prices = [p for p in zone_prices if isinstance(p, (int, float)) and p > 0]
    if price_monthly and price_monthly > 0 and len(prices) >= MIN_ZONE_SAMPLES:
        median = statistics.median(prices)
        ratio = price_monthly / median
        gap = round(abs(1 - ratio) * 100)
        if ratio < PRICE_VERY_LOW_RATIO:
            reasons.append(_reason("PRICE_FAR_BELOW_ZONE", False,
                                   f"Loyer {gap} % en dessous de la médiane des annonces proches : à vérifier.",
                                   PRICE_VERY_LOW_POINTS))
        elif ratio < PRICE_LOW_RATIO:
            reasons.append(_reason("PRICE_BELOW_ZONE", False,
                                   f"Loyer {gap} % en dessous de la médiane des annonces proches.",
                                   PRICE_LOW_POINTS))
        elif ratio > PRICE_HIGH_RATIO:
            reasons.append(_reason("PRICE_ABOVE_ZONE", False,
                                   f"Loyer {gap} % au-dessus de la médiane des annonces proches.",
                                   PRICE_HIGH_POINTS))
        else:
            reasons.append(_reason("PRICE_IN_RANGE", True, "Loyer cohérent avec les annonces proches."))

    # 4. Nombre de photos
    if photo_count < MIN_PHOTOS:
        reasons.append(_reason("FEW_PHOTOS", False, f"Moins de {MIN_PHOTOS} photos.", FEW_PHOTOS_POINTS))
    else:
        reasons.append(_reason("ENOUGH_PHOTOS", True, f"{MIN_PHOTOS} photos ou plus."))

    # 5. Longueur de la description
    if len((description or "").strip()) < SHORT_DESCRIPTION_CHARS:
        reasons.append(_reason("DESCRIPTION_SHORT", False, "Description très courte.", SHORT_DESCRIPTION_POINTS))
    else:
        reasons.append(_reason("DESCRIPTION_DETAILED", True, "Description détaillée."))

    score = max(0, min(100, sum(r["points"] for r in reasons)))
    return {
        "riskScore": score,
        "level": level_for(score),
        "reasons": [{"code": r["code"], "passed": r["passed"], "text": r["text"]} for r in reasons],
    }
