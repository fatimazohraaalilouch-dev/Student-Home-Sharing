"""Tests de la vérification du justificatif (S3-A1).

Toutes les images sont FABRIQUÉES ici avec Pillow (texte dessiné sur fond blanc) avec des
données FICTIVES. Ne jamais ajouter de vrai document ni de donnée personnelle au dépôt.
"""
import base64
import io
import shutil

import pytest
from fastapi.testclient import TestClient
from PIL import Image, ImageDraw, ImageFilter, ImageFont

import proof_verify as pv
from main import app

client = TestClient(app)

needs_ocr = pytest.mark.skipif(shutil.which("tesseract") is None, reason="Tesseract absent")

OWNER = "Youssef El Fassi"
ADDRESS = "12 Rue des Orangers, Quartier Hassan, Rabat"


def make_image(lines: list[str], size=(1200, 900), font_size=34, blur: float = 0, fmt="PNG") -> str:
    """Document factice : une ligne de texte noir par ligne, sur fond blanc. Renvoie du Base64."""
    img = Image.new("RGB", size, "white")
    draw = ImageDraw.Draw(img)
    font = ImageFont.load_default(size=font_size)
    y = 60
    for line in lines:
        draw.text((60, y), line, fill="black", font=font)
        y += int(font_size * 1.9)
    if blur:
        img = img.filter(ImageFilter.GaussianBlur(blur))
    buf = io.BytesIO()
    img.save(buf, format=fmt)
    return base64.b64encode(buf.getvalue()).decode()


def verify(doc_type, image, owner=OWNER, address=ADDRESS):
    return pv.verify(doc_type, image, owner, address)


# ----------------------------------------------------------------- sans OCR (toujours exécutés)

def test_normalize_accents_casse_ponctuation():
    assert pv.normalize("  Fatima-Zahra  BÉNALI, ") == "fatima zahra benali"


def test_extraction_titre_foncier():
    text = "TITRE FONCIER\nPropriétaire : Youssef El Fassi\nAdresse du bien : 12 Rue des Orangers, Rabat\n"
    assert pv.extract_fields(text, "TITLE_DEED") == ("Youssef El Fassi", "12 Rue des Orangers, Rabat")


def test_extraction_selon_le_type():
    text = "Mandant : Autre Personne\nMandataire : Youssef El Fassi\nBien situé à : 12 Rue des Orangers\n"
    name, address = pv.extract_fields(text, "POWER_OF_ATTORNEY")
    assert name == "Youssef El Fassi"
    assert address == "12 Rue des Orangers"


def test_extraction_champ_absent():
    assert pv.extract_fields("Texte sans libellé reconnu", "TITLE_DEED") == (None, None)


def test_adresse_sur_deux_lignes():
    text = "Propriétaire : Youssef El Fassi\nAdresse : 12 Rue des Orangers,\nQuartier Hassan, Rabat\n"
    assert pv.extract_fields(text, "TITLE_DEED")[1] == "12 Rue des Orangers, Quartier Hassan, Rabat"


def test_nom_inverse_et_accents_restent_coherents():
    assert pv.name_score("EL FASSI youssef", "Youssef El Fassi") == 1.0


def test_numero_de_rue_different_penalise_ladresse():
    meme = pv.address_score("12 Rue des Orangers Rabat", "12 Rue des Orangers Rabat")
    autre = pv.address_score("21 Rue des Orangers Rabat", "12 Rue des Orangers Rabat")
    assert meme == 1.0
    assert autre < pv.FIELD_MIN


def test_nom_incomplet_ou_different_nest_pas_coherent():
    assert pv.name_score("Youssef", OWNER) < 0.75
    assert pv.name_score("Youssef Alaoui", OWNER) < 0.75


def test_nom_sans_particule_reste_coherent():
    assert pv.name_score("Youssef Fassi", OWNER) >= 0.75


@pytest.mark.parametrize("score,status", [(0.95, "VERIFIED"), (0.75, "VERIFIED"),
                                          (0.74, "TO_COMPLETE"), (0.5, "TO_COMPLETE"),
                                          (0.49, "INCONSISTENT"), (0.0, "INCONSISTENT")])
def test_seuils_de_decision(score, status):
    assert pv.decide(score)[0] == status


def test_un_champ_tres_faible_donne_incoherent_meme_si_le_score_global_est_bon():
    assert pv.decide(0.8, weakest=0.3)[0] == "INCONSISTENT"


def test_un_champ_moyen_empeche_verified():
    assert pv.decide(0.9, weakest=0.73)[0] == "TO_COMPLETE"


def test_route_base64_invalide_422():
    r = client.post("/internal/proof/verify", json={
        "document_type": "TITLE_DEED", "file_hash": "h", "image_base64": "pas du base64 !!",
        "owner_name": OWNER, "listing_address": ADDRESS})
    assert r.status_code == 422


def test_route_type_de_document_inconnu_422():
    r = client.post("/internal/proof/verify", json={
        "document_type": "PASSEPORT", "file_hash": "h", "image_base64": "AAAA",
        "owner_name": OWNER, "listing_address": ADDRESS})
    assert r.status_code == 422


def test_fichier_qui_nest_pas_une_image_est_illisible():
    r = pv.verify("TITLE_DEED", base64.b64encode(b"ceci n'est pas une image").decode(), OWNER, ADDRESS)
    assert r["status"] == "TO_COMPLETE" and r["reason"] == pv.REASON_UNREADABLE


# ----------------------------------------------------------------- avec OCR (Tesseract requis)

@needs_ocr
def test_document_coherent_est_verifie():
    img = make_image(["TITRE FONCIER", f"Propriétaire : {OWNER}", f"Adresse du bien : {ADDRESS}"])
    r = verify("TITLE_DEED", img)
    assert r["status"] == "VERIFIED"
    assert r["consistencyScore"] >= 0.75
    assert "fassi" in pv.normalize(r["extractedName"])


@needs_ocr
def test_nom_different_est_incoherent():
    img = make_image(["TITRE FONCIER", "Propriétaire : Karim Bennani", f"Adresse du bien : {ADDRESS}"])
    r = verify("TITLE_DEED", img)
    assert r["status"] == "INCONSISTENT"
    assert r["consistencyScore"] < 0.75


@needs_ocr
def test_adresse_differente_est_incoherente():
    img = make_image(["TITRE FONCIER", f"Propriétaire : {OWNER}", "Adresse du bien : 98 Avenue Mohammed V, Casablanca"])
    assert verify("TITLE_DEED", img)["status"] == "INCONSISTENT"


@needs_ocr
def test_numero_de_rue_different_est_incoherent():
    img = make_image(["TITRE FONCIER", f"Propriétaire : {OWNER}",
                      "Adresse du bien : 21 Rue des Orangers, Quartier Hassan, Rabat"])
    assert verify("TITLE_DEED", img)["status"] == "INCONSISTENT"


@needs_ocr
def test_meme_prenom_autre_nom_nest_pas_verifie():
    img = make_image(["TITRE FONCIER", "Propriétaire : Youssef Alaoui", f"Adresse du bien : {ADDRESS}"])
    assert verify("TITLE_DEED", img)["status"] != "VERIFIED"


@needs_ocr
def test_nom_et_adresse_differents_sont_incoherents():
    img = make_image(["TITRE FONCIER", "Propriétaire : Karim Bennani",
                      "Adresse du bien : 98 Avenue Mohammed V, Casablanca"])
    r = verify("TITLE_DEED", img)
    assert r["status"] == "INCONSISTENT"
    assert r["reason"] == pv.REASON_INCONSISTENT


@needs_ocr
def test_image_floue_est_a_completer():
    img = make_image(["TITRE FONCIER", f"Propriétaire : {OWNER}", f"Adresse du bien : {ADDRESS}"], blur=9)
    r = verify("TITLE_DEED", img)
    assert r["status"] == "TO_COMPLETE"


@needs_ocr
def test_page_blanche_est_a_completer():
    r = verify("TITLE_DEED", make_image([]))
    assert r["status"] == "TO_COMPLETE"
    assert r["reason"] == pv.REASON_UNREADABLE


@needs_ocr
def test_adresse_manquante_est_a_completer():
    img = make_image(["TITRE FONCIER", f"Propriétaire : {OWNER}", "Conservation foncière de Rabat"])
    r = verify("TITLE_DEED", img)
    assert r["status"] == "TO_COMPLETE"
    assert r["reason"] == pv.REASON_FIELDS_MISSING


@needs_ocr
@pytest.mark.parametrize("doc_type,name_label,addr_label", [
    ("PURCHASE_CONTRACT", "Acquéreur", "Bien situé à"),
    ("LEASE_WITH_SUBLET_AUTH", "Locataire principal", "Adresse du logement"),
    ("POWER_OF_ATTORNEY", "Mandataire", "Adresse du bien"),
])
def test_chaque_type_de_document(doc_type, name_label, addr_label):
    img = make_image(["DOCUMENT FICTIF", f"{name_label} : {OWNER}", f"{addr_label} : {ADDRESS}"])
    assert verify(doc_type, img)["status"] == "VERIFIED"


@needs_ocr
def test_route_complete_et_format_jpeg():
    img = make_image(["TITRE FONCIER", f"Propriétaire : {OWNER}", f"Adresse du bien : {ADDRESS}"], fmt="JPEG")
    r = client.post("/internal/proof/verify", json={
        "document_type": "TITLE_DEED", "file_hash": "abc123def456xyz", "image_base64": img,
        "owner_name": OWNER, "listing_address": ADDRESS})
    assert r.status_code == 200
    body = r.json()
    assert set(body) == {"status", "extractedName", "extractedAddress", "consistencyScore", "reason"}
    assert body["status"] == "VERIFIED"
