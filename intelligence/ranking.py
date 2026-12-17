"""Classement multicritère des annonces (S3-B1).

Le score de compatibilité mesure l'adéquation entre une annonce et les préférences du locataire
(budget, distance, équipements, note). Il ne mesure PAS le risque : le risque est géré par l'API
(annonce à risque élevé exclue, facteur 0,9 pour le risque moyen).

Chaque critère donne une note entre 0 et 1. Le score est la moyenne des notes pondérée par les
importances du profil (0 à 100). Un critère sans donnée (pas de budget maximum, annonce sans avis,
distance inconnue...) est ignoré, et les autres poids sont recalculés : une donnée manquante ne
pénalise jamais une annonce.
"""
from __future__ import annotations

CRITERIA = ("budget", "distance", "amenities", "rating")

# (rapport jusqu'auquel la note vaut 1, note à la limite du profil, rapport où la note tombe à 0)
BUDGET_CURVE = (0.7, 0.5, 1.2)
DISTANCE_CURVE = (0.3, 0.5, 1.5)

DEFAULT_MAX_DISTANCE_KM = 5.0
# Note moyenne « neutre » et poids de cette valeur (en nombre d'avis) : évite qu'un seul avis fasse tout.
RATING_PRIOR = 4.0
RATING_PRIOR_WEIGHT = 3

AMENITY_LABELS = {
    "WIFI": "Wifi",
    "HOT_WATER": "Eau chaude",
    "KITCHEN": "Cuisine",
    "WASHER": "Machine à laver",
    "DESK": "Bureau",
    "AIR_CONDITIONING": "Climatisation",
}

MAX_REASONS = 3


def curve(ratio: float, full_until: float, at_limit: float, zero_at: float) -> float:
    """Note décroissante selon le rapport valeur / limite du profil.

    1 jusqu'à `full_until`, puis descente linéaire jusqu'à `at_limit` quand le rapport vaut 1
    (la limite exacte du profil), puis jusqu'à 0 à `zero_at` (annonce hors limite, cas de la
    relaxation des filtres).
    """
    if ratio <= full_until:
        return 1.0
    if ratio <= 1.0:
        return 1.0 - (1.0 - at_limit) * (ratio - full_until) / (1.0 - full_until)
    if ratio >= zero_at:
        return 0.0
    return at_limit * (1.0 - (ratio - 1.0) / (zero_at - 1.0))


def _number(value) -> float | None:
    if isinstance(value, bool) or value is None:
        return None
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def _km(value: float) -> str:
    return f"{value:.1f}".replace(".", ",")


def _weights(importances: dict) -> dict[str, float]:
    """Importances du profil bornées à 0..100. Tout à zéro : poids égaux plutôt qu'une division par 0."""
    w = {}
    for name in CRITERIA:
        v = _number(importances.get(name))
        w[name] = min(100.0, max(0.0, v)) if v is not None else 50.0
    if sum(w.values()) == 0:
        return {name: 1.0 for name in CRITERIA}
    return w


def score_candidate(candidate: dict, criteria: dict, weights: dict[str, float]) -> dict:
    """Note une annonce. Renvoie {compatibilityPercent, strengths, cautions} (sans l'identifiant)."""
    notes: dict[str, float] = {}
    strengths: list[str] = []
    cautions: list[str] = []

    # Budget
    price = _number(candidate.get("price_monthly"))
    budget_max = _number(criteria.get("budget_max"))
    if price is not None and budget_max and budget_max > 0:
        ratio = price / budget_max
        notes["budget"] = curve(ratio, *BUDGET_CURVE)
        if ratio <= 1.0:
            strengths.append("Dans votre budget")
        else:
            cautions.append("Au-dessus de votre budget")

    # Distance
    distance = _number(candidate.get("distance_km"))
    max_distance = _number(criteria.get("max_distance_km"))
    if distance is not None:
        limit = max_distance if max_distance and max_distance > 0 else DEFAULT_MAX_DISTANCE_KM
        ratio = distance / limit
        notes["distance"] = curve(ratio, *DISTANCE_CURVE)
        if ratio <= 1.0:
            strengths.append(f"À {_km(distance)} km de votre campus")
        else:
            cautions.append(f"À {_km(distance)} km, plus loin que votre limite")

    # Équipements
    wanted = [a for a in dict.fromkeys(criteria.get("amenities") or []) if isinstance(a, str)]
    if wanted:
        have = set(candidate.get("amenities") or [])
        missing = [a for a in wanted if a not in have]
        notes["amenities"] = (len(wanted) - len(missing)) / len(wanted)
        if not missing:
            strengths.append("Tous les équipements demandés")
        else:
            names = ", ".join(AMENITY_LABELS.get(a, a) for a in missing)
            cautions.append(f"Il manque : {names}")

    # Note des avis (ignorée sans avis)
    rating = _number(candidate.get("rating_avg"))
    count = _number(candidate.get("review_count")) or 0
    if rating is not None and count > 0:
        smoothed = (rating * count + RATING_PRIOR * RATING_PRIOR_WEIGHT) / (count + RATING_PRIOR_WEIGHT)
        notes["rating"] = min(1.0, max(0.0, smoothed / 5.0))
        if rating >= 4.0:
            strengths.append(f"Bien notée ({_km(rating)}/5)")
        elif rating < 3.5 and count >= 3:
            cautions.append(f"Note moyenne ({_km(rating)}/5)")

    total_weight = sum(weights[name] for name in notes)
    if not notes or total_weight == 0:
        score = 0.5  # rien à comparer : score neutre
    else:
        score = sum(weights[name] * note for name, note in notes.items()) / total_weight

    return {
        "compatibilityPercent": max(0, min(100, round(score * 100))),
        "strengths": strengths[:MAX_REASONS],
        "cautions": cautions[:MAX_REASONS],
    }


def rank(candidates: list[dict], importances: dict, criteria: dict) -> list[dict]:
    """Une entrée par candidat, dans l'ordre reçu (le tri et les pages sont faits par l'API)."""
    weights = _weights(importances or {})
    items = []
    for c in candidates:
        item = score_candidate(c, criteria or {}, weights)
        item["listingId"] = c.get("id")
        items.append(item)
    return items
