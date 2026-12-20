"""Tests de l'indice de risque (S3-A3). Données entièrement fictives."""
import pytest
from fastapi.testclient import TestClient

import trust
from main import app

client = TestClient(app)

DESC = ("Belle chambre lumineuse et calme près de la faculté, cuisine équipée, wifi inclus, "
        "salle de bain partagée avec une seule personne, quartier tranquille et bien desservi.")
OTHER_DESC = ("Grand studio récent au centre ville avec balcon, ascenseur, parking privé, "
              "idéal pour un couple, proche des commerces et des transports.")
HASH_A = "ffff0000ffff0000"
HASH_FAR = "0123456789abcdef"
ZONE = [1000, 1100, 1200, 1300, 1400]


def run(description=DESC, price=1200, photo_count=4, photo_hashes=(HASH_FAR,), others=(), zone=ZONE):
    return trust.evaluate(description, price, photo_count, list(photo_hashes), list(others), list(zone))


def codes(result, passed):
    return {r["code"] for r in result["reasons"] if r["passed"] == passed}


# ---------- texte ----------

def test_tokenize_retire_accents_mots_vides_et_mots_courts():
    assert trust.tokenize("Près de l'Université, très calme !") == ["pres", "universite", "calme"]


def test_tokenize_garde_l_arabe():
    assert trust.tokenize("غرفة نظيفة قرب الجامعة") == ["غرفة", "نظيفة", "قرب", "الجامعة"]


def test_description_identique_similarite_1():
    assert trust.description_similarity(DESC, [DESC]) == pytest.approx(1.0)


def test_description_differente_similarite_faible():
    assert trust.description_similarity(DESC, [OTHER_DESC]) < 0.3


def test_description_trop_courte_pas_de_comparaison():
    assert trust.description_similarity("Chambre calme", [DESC]) == 0.0


def test_similarite_retient_la_plus_proche():
    near = DESC.replace("calme", "paisible")
    assert trust.description_similarity(DESC, [OTHER_DESC, near]) > 0.75


# ---------- photos ----------

def test_hamming():
    assert trust.hamming(0b1011, 0b1000) == 2


def test_photo_retrouvee_a_quelques_bits_pres():
    almost = "ffff0000ffff0003"  # 2 bits de différence
    assert trust.photos_found_elsewhere([HASH_A], [almost]) == (1, 1)


def test_photo_differente_non_retrouvee():
    assert trust.photos_found_elsewhere([HASH_A], [HASH_FAR]) == (0, 1)


def test_empreintes_invalides_ignorees():
    assert trust.photos_found_elsewhere(["zz", None, ""], [HASH_A]) == (0, 0)


# ---------- règles ----------

def test_annonce_ordinaire_risque_faible_et_controles_reussis():
    r = run(others=[{"description": OTHER_DESC, "photo_hashes": [HASH_A]}])
    assert r["riskScore"] == 0
    assert r["level"] == "LOW"
    assert codes(r, False) == set()
    assert {"DESCRIPTION_SIMILAR", "PHOTOS_REUSED", "PRICE_IN_RANGE", "ENOUGH_PHOTOS",
            "DESCRIPTION_DETAILED"} <= codes(r, True)


def test_description_copiee_donne_30_points():
    r = run(others=[{"description": DESC, "photo_hashes": []}])
    assert r["riskScore"] == 30
    assert "DESCRIPTION_SIMILAR" in codes(r, False)


def test_photos_majoritairement_reprises_donne_40_points():
    r = run(photo_hashes=[HASH_A, HASH_FAR], others=[{"description": None, "photo_hashes": [HASH_A]}])
    assert r["riskScore"] == 40
    assert "PHOTOS_REUSED" in codes(r, False)


def test_une_photo_reprise_sur_quatre_donne_25_points():
    hashes = [HASH_A, "1111111111111111", "2222222222222222", "4444444444444444"]
    r = run(photo_hashes=hashes, others=[{"description": None, "photo_hashes": [HASH_A]}])
    assert r["riskScore"] == 25


def test_prix_tres_bas_donne_35_points_et_niveau_moyen():
    r = run(price=500)  # médiane 1200 -> 42 % de la médiane
    assert r["riskScore"] == 35
    assert r["level"] == "MEDIUM"
    assert "PRICE_FAR_BELOW_ZONE" in codes(r, False)


def test_prix_un_peu_bas_donne_15_points():
    assert run(price=750)["riskScore"] == 15  # 62,5 % de la médiane


def test_prix_tres_haut_donne_10_points():
    assert run(price=3000)["riskScore"] == 10


def test_prix_ignore_sans_assez_d_annonces_voisines():
    r = run(price=100, zone=[1000, 1100, 1200, 1300])
    assert r["riskScore"] == 0
    assert not {"PRICE_IN_RANGE", "PRICE_FAR_BELOW_ZONE"} & (codes(r, True) | codes(r, False))


def test_peu_de_photos_et_description_courte():
    r = run(description="Chambre calme", photo_count=2, photo_hashes=[])
    assert r["riskScore"] == 20
    assert {"FEW_PHOTOS", "DESCRIPTION_SHORT"} == codes(r, False)


def test_cumul_photos_et_prix_donne_niveau_eleve():
    r = run(price=400, photo_hashes=[HASH_A, HASH_FAR],
            others=[{"description": None, "photo_hashes": [HASH_A]}])
    assert r["riskScore"] == 75
    assert r["level"] == "HIGH"


def test_score_plafonne_a_100():
    r = run(description="court", price=100, photo_count=1, photo_hashes=[HASH_A],
            others=[{"description": "court", "photo_hashes": [HASH_A]}])
    assert 0 <= r["riskScore"] <= 100


@pytest.mark.parametrize("score,level", [(0, "LOW"), (34, "LOW"), (35, "MEDIUM"), (64, "MEDIUM"),
                                         (65, "HIGH"), (100, "HIGH")])
def test_seuils_des_niveaux(score, level):
    assert trust.level_for(score) == level


def test_les_textes_ne_contiennent_aucune_accusation():
    r = run(description="court", price=100, photo_count=1, photo_hashes=[HASH_A],
            others=[{"description": "court", "photo_hashes": [HASH_A]}])
    text = " ".join(x["text"].lower() for x in r["reasons"])
    for word in ("arnaque", "fraude", "frauduleu", "escroc", "faux", "voleur", "menteur"):
        assert word not in text


def test_resultat_deterministe():
    others = [{"description": DESC, "photo_hashes": [HASH_A]}]
    assert run(others=others) == run(others=others)


# ---------- route ----------

def test_route_trust_avec_donnees():
    body = {"listing_id": "abc", "description": DESC, "price_monthly": 500, "photo_count": 4,
            "photo_hashes": [HASH_FAR], "others": [], "zone_prices": ZONE}
    r = client.post("/internal/trust", json=body)
    assert r.status_code == 200
    out = r.json()
    assert out["riskScore"] == 35 and out["level"] == "MEDIUM"
    assert set(out) == {"riskScore", "level", "reasons"}
    assert set(out["reasons"][0]) == {"code", "passed", "text"}


def test_route_trust_sans_donnees_reste_compatible():
    r = client.post("/internal/trust", json={"listing_id": "abc"})
    assert r.status_code == 200
    assert r.json()["level"] in {"LOW", "MEDIUM", "HIGH"}


def test_route_trust_exige_listing_id():
    assert client.post("/internal/trust", json={}).status_code == 422
