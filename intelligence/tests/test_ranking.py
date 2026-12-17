"""Tests du classement multicritère (S3-B1). Données entièrement fictives."""
import pytest
from fastapi.testclient import TestClient

import ranking
from main import app

client = TestClient(app)

IMPORTANCES = {"budget": 90, "distance": 75, "amenities": 70, "rating": 40}
CRITERIA = {"budget_max": 2000, "max_distance_km": 3, "amenities": ["WIFI", "DESK"]}


def listing(id="a", price=1800, distance=1.2, amenities=("WIFI", "DESK"), rating=None, reviews=0):
    return {
        "id": id,
        "price_monthly": price,
        "distance_km": distance,
        "amenities": list(amenities),
        "rating_avg": rating,
        "review_count": reviews,
    }


def percent(candidate, importances=IMPORTANCES, criteria=CRITERIA):
    return ranking.rank([candidate], importances, criteria)[0]["compatibilityPercent"]


# ---------- courbe ----------

def test_curve_vaut_1_en_dessous_du_seuil_et_0_loin_de_la_limite():
    assert ranking.curve(0.5, 0.7, 0.5, 1.2) == 1.0
    assert ranking.curve(1.3, 0.7, 0.5, 1.2) == 0.0


def test_curve_vaut_la_note_de_limite_quand_la_valeur_atteint_la_limite():
    assert ranking.curve(1.0, 0.7, 0.5, 1.2) == pytest.approx(0.5)


def test_curve_decroit_sans_jamais_remonter():
    ratios = [i / 100 for i in range(0, 150)]
    notes = [ranking.curve(r, 0.7, 0.5, 1.2) for r in ratios]
    assert notes == sorted(notes, reverse=True)


# ---------- score ----------

def test_une_annonce_parfaite_vaut_100():
    best = listing(price=1000, distance=0.5)
    assert percent(best) == 100


def test_le_score_reste_entre_0_et_100():
    worst = listing(price=9000, distance=50, amenities=())
    assert percent(worst) == 0
    assert 0 <= percent(listing()) <= 100


def test_moins_cher_donne_un_meilleur_score_a_distance_egale():
    assert percent(listing(price=1200)) > percent(listing(price=1950))


def test_plus_proche_donne_un_meilleur_score_a_prix_egal():
    assert percent(listing(distance=0.5)) > percent(listing(distance=2.9))


def test_equipement_manquant_baisse_le_score_et_est_signale():
    full = ranking.rank([listing()], IMPORTANCES, CRITERIA)[0]
    missing = ranking.rank([listing(amenities=("WIFI",))], IMPORTANCES, CRITERIA)[0]
    assert missing["compatibilityPercent"] < full["compatibilityPercent"]
    assert "Il manque : Bureau" in missing["cautions"]
    assert "Tous les équipements demandés" in full["strengths"]


def test_les_importances_ponderent_les_criteres():
    cheap_far = listing(price=1000, distance=2.9)
    close_pricey = listing(price=1950, distance=0.4)
    budget_first = {"budget": 100, "distance": 0, "amenities": 0, "rating": 0}
    distance_first = {"budget": 0, "distance": 100, "amenities": 0, "rating": 0}
    assert percent(cheap_far, budget_first) > percent(close_pricey, budget_first)
    assert percent(close_pricey, distance_first) > percent(cheap_far, distance_first)


def test_importances_toutes_nulles_ne_divisent_pas_par_zero():
    zero = {"budget": 0, "distance": 0, "amenities": 0, "rating": 0}
    assert 0 <= percent(listing(), zero) <= 100


def test_annonce_hors_budget_apres_relaxation_est_penalisee_et_signalee():
    over = ranking.rank([listing(price=2100)], IMPORTANCES, CRITERIA)[0]
    assert "Au-dessus de votre budget" in over["cautions"]
    assert over["compatibilityPercent"] < percent(listing(price=1500))


# ---------- données manquantes ----------

def test_sans_avis_la_note_ne_penalise_pas():
    without_reviews = percent(listing(rating=None, reviews=0))
    mediocre = percent(listing(rating=2.0, reviews=20))
    assert without_reviews > mediocre


def test_un_seul_bon_avis_ne_fait_pas_tout():
    one_review = percent(listing(rating=5.0, reviews=1))
    many_reviews = percent(listing(rating=5.0, reviews=40))
    assert one_review <= many_reviews


def test_sans_distance_connue_le_critere_est_ignore():
    no_distance = ranking.rank([listing(distance=None)], IMPORTANCES, CRITERIA)[0]
    assert all("km" not in text for text in no_distance["strengths"] + no_distance["cautions"])
    assert 0 <= no_distance["compatibilityPercent"] <= 100


def test_sans_aucun_critere_le_score_est_neutre():
    assert percent({"id": "x"}, IMPORTANCES, {}) == 50


# ---------- explications ----------

def test_les_explications_sont_limitees_a_trois():
    item = ranking.rank([listing(rating=4.8, reviews=10)], IMPORTANCES, CRITERIA)[0]
    assert len(item["strengths"]) <= 3
    assert len(item["cautions"]) <= 3
    assert item["strengths"][:2] == ["Dans votre budget", "À 1,2 km de votre campus"]


# ---------- stabilité et route ----------

def test_le_resultat_est_identique_a_chaque_appel_et_garde_l_ordre_recu():
    candidates = [listing(id=str(i), price=1000 + i * 100, distance=0.5 + i * 0.2) for i in range(6)]
    first = ranking.rank(candidates, IMPORTANCES, CRITERIA)
    assert first == ranking.rank(candidates, IMPORTANCES, CRITERIA)
    assert [i["listingId"] for i in first] == [c["id"] for c in candidates]


def test_route_rank_renvoie_un_item_par_candidat():
    body = {"candidates": [listing(id="a"), listing(id="b", price=1950)], "importances": IMPORTANCES, "criteria": CRITERIA}
    r = client.post("/internal/rank", json=body)
    assert r.status_code == 200
    items = r.json()["items"]
    assert [i["listingId"] for i in items] == ["a", "b"]
    assert items[0]["compatibilityPercent"] > items[1]["compatibilityPercent"]
    assert set(items[0]) == {"listingId", "compatibilityPercent", "strengths", "cautions"}


def test_route_rank_accepte_un_corps_vide():
    r = client.post("/internal/rank", json={})
    assert r.status_code == 200
    assert r.json() == {"items": []}
