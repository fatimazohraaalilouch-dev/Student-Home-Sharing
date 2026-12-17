"""Vérification de cohérence d'un justificatif (S3-A1).

Ce module dit si un document est COHÉRENT avec le propriétaire et l'adresse de l'annonce.
Il ne prouve ni l'authenticité juridique ni la qualité du logement (docs/07-etat-justificatif.mmd).

Confidentialité :
- l'image reste en mémoire (aucun fichier écrit par ce code) ;
- le texte extrait n'est jamais journalisé.
"""
from __future__ import annotations

import base64
import binascii
import io
import re
import unicodedata

import pytesseract
from PIL import Image, ImageFilter, ImageOps, UnidentifiedImageError
from rapidfuzz import fuzz

# Protection contre les images « bombes » (10 Mo de fichier max côté API).
Image.MAX_IMAGE_PIXELS = 60_000_000

MAX_WIDTH = 2000          # réduire avant l'OCR : le service doit répondre en moins de 30 s
MIN_WIDTH = 1000          # agrandir les petites photos : l'OCR lit mal le texte minuscule
OCR_LANGS = "fra+ara+eng"
OCR_TIMEOUT_S = 25
MIN_TEXT_CHARS = 20       # en dessous : page manquante ou illisible

# Seuils de départ (docs/ISSUES.md S3-A1) : à ajuster sur les jeux de test.
NAME_WEIGHT = 0.6
ADDRESS_WEIGHT = 0.4
VERIFIED_MIN = 0.75
INCONSISTENT_BELOW = 0.5
# Si le nom OU l'adresse, pris séparément, est en dessous de ce seuil : INCONSISTENT
# (un document au nom d'un autre ne doit pas être sauvé par une bonne adresse).
FIELD_MIN = 0.5
# VERIFIED exige aussi que le nom ET l'adresse atteignent ce seuil chacun (un nom de famille
# différent donne ~0,73 : il ne doit pas être « rattrapé » par une adresse parfaite).
FIELD_OK = 0.8
# Numéro de rue différent (12 ≠ 21) : l'adresse tombe sous FIELD_MIN.
NUMBER_MISMATCH_FACTOR = 0.4

REASON_UNREADABLE = "Page manquante ou illisible"
REASON_FIELDS_MISSING = "Nom ou adresse introuvables sur le document"
REASON_INCONSISTENT = "Nom ou adresse non concordants"
REASON_PARTIAL = "Cohérence partielle : déposez une photo plus nette ou la page complète"
REASON_OK = "Document cohérent avec le propriétaire et l'adresse de l'annonce"

DOCUMENT_TYPES = ("TITLE_DEED", "PURCHASE_CONTRACT", "LEASE_WITH_SUBLET_AUTH", "POWER_OF_ATTORNEY")


class InvalidImageData(ValueError):
    """base64 invalide : erreur de l'appelant (HTTP 422), pas un document illisible."""


class OcrUnavailable(RuntimeError):
    """Binaire Tesseract absent : erreur du service (HTTP 503)."""


# --------------------------------------------------------------------------- normalisation

def normalize(text: str) -> str:
    """Minuscules, sans accents, sans ponctuation, espaces réduits."""
    text = unicodedata.normalize("NFKD", text or "")
    text = "".join(c for c in text if not unicodedata.combining(c))
    text = text.lower()
    text = re.sub(r"[^\w\s]|_", " ", text, flags=re.UNICODE)
    return re.sub(r"\s+", " ", text).strip()


# --------------------------------------------------------------------------- image + OCR

def load_image(image_base64: str) -> Image.Image:
    try:
        raw = base64.b64decode(image_base64, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise InvalidImageData("image_base64 invalide") from exc
    img = Image.open(io.BytesIO(raw))
    img.load()
    return img


def preprocess(img: Image.Image) -> Image.Image:
    """Redresser (EXIF), niveaux de gris, contraste, largeur bornée."""
    img = ImageOps.exif_transpose(img)
    img = img.convert("L")
    width, height = img.size
    if width > MAX_WIDTH or width < MIN_WIDTH:
        target = MAX_WIDTH if width > MAX_WIDTH else MIN_WIDTH
        img = img.resize((target, max(1, round(height * target / width))), Image.LANCZOS)
    img = ImageOps.autocontrast(img)
    return img.filter(ImageFilter.SHARPEN)


def run_ocr(img: Image.Image) -> str:
    try:
        return pytesseract.image_to_string(img, lang=OCR_LANGS, config="--psm 6", timeout=OCR_TIMEOUT_S)
    except pytesseract.TesseractNotFoundError as exc:
        raise OcrUnavailable("Tesseract n'est pas installé") from exc
    except RuntimeError:
        # délai dépassé ou sortie illisible : on traite comme un document illisible
        return ""


# --------------------------------------------------------------------------- extraction

# Libellés propres à chaque type de document (FR, EN, AR). Le propriétaire est la personne
# qui dépose le justificatif : titulaire, acquéreur, locataire principal ou mandataire.
_NAME_LABELS = {
    "TITLE_DEED": ["propriétaire", "proprietaire", "titulaire", "نام المالك", "المالك", "اسم المالك"],
    "PURCHASE_CONTRACT": ["acquéreur", "acquereur", "acheteur", "المشتري", "buyer"],
    "LEASE_WITH_SUBLET_AUTH": ["locataire principal", "locataire", "preneur", "المكتري", "tenant"],
    "POWER_OF_ATTORNEY": ["mandataire", "الوكيل", "attorney"],
}
_NAME_LABELS_FALLBACK = ["nom et prénom", "nom complet", "nom", "name", "owner", "الاسم"]

_ADDRESS_LABELS = {
    "TITLE_DEED": ["adresse du bien", "adresse de l'immeuble", "immeuble sis", "situé à", "situe a", "adresse"],
    "PURCHASE_CONTRACT": ["adresse du bien", "bien situé à", "bien situe a", "situé à", "situe a", "adresse"],
    "LEASE_WITH_SUBLET_AUTH": ["adresse du logement", "local loué", "local loue", "situé à", "situe a", "adresse"],
    "POWER_OF_ATTORNEY": ["adresse du bien", "bien situé à", "bien situe a", "situé à", "situe a", "adresse"],
}
_ADDRESS_LABELS_FALLBACK = ["address", "العنوان", "adresse"]


LABEL_MATCH_MIN = 78  # similarité minimale (0-100) entre le libellé lu et le libellé attendu

_LINE_RE = re.compile(r"^\W*([^:;：]{2,40}?)\s*[:;：]\s*(.*)$", re.UNICODE)


def _label_matches(read_label: str, expected: str) -> bool:
    """L'OCR abîme surtout les lettres accentuées (« PropriXtaire ») : comparaison floue, sans accents."""
    return fuzz.ratio(normalize(read_label), normalize(expected)) >= LABEL_MATCH_MIN


def _find_value(lines: list[str], labels: list[str]) -> str | None:
    """Première ligne « libellé : valeur » ; ajoute la ligne suivante si la valeur finit par une virgule.
    Les libellés sont essayés dans l'ordre (les plus spécifiques d'abord)."""
    for expected in labels:
        for i, line in enumerate(lines):
            m = _LINE_RE.match(line.strip())
            if not m or not _label_matches(m.group(1), expected):
                continue
            value = m.group(2).strip(" \t.;")
            if value.endswith(",") and i + 1 < len(lines) and ":" not in lines[i + 1]:
                value = f"{value} {lines[i + 1].strip()}"
            value = value.strip(" ,.;")
            if len(normalize(value)) >= 3:
                return value
    return None


def extract_fields(text: str, document_type: str) -> tuple[str | None, str | None]:
    lines = [ln for ln in text.splitlines() if ln.strip()]
    name = _find_value(lines, _NAME_LABELS.get(document_type, []) + _NAME_LABELS_FALLBACK)
    address = _find_value(lines, _ADDRESS_LABELS.get(document_type, []) + _ADDRESS_LABELS_FALLBACK)
    return name, address


# --------------------------------------------------------------------------- score + décision

def _similarity(a: str, b: str) -> float:
    na, nb = normalize(a), normalize(b)
    if not na or not nb:
        return 0.0
    return fuzz.token_set_ratio(na, nb) / 100.0


def _numbers(s: str) -> set[str]:
    return set(re.findall(r"\d+", s))


def name_score(extracted: str, owner_name: str) -> float:
    """token_sort_ratio : insensible à l'ordre (« EL FASSI Youssef ») mais pénalise un nom
    incomplet ou différent. token_set_ratio donnerait 100 pour « Youssef » seul."""
    na, nb = normalize(extracted), normalize(owner_name)
    if not na or not nb:
        return 0.0
    return fuzz.token_sort_ratio(na, nb) / 100.0


def address_score(extracted: str, listing_address: str) -> float:
    score = _similarity(extracted, listing_address)
    a, b = _numbers(extracted), _numbers(listing_address)
    if a and b and a.isdisjoint(b):
        score *= NUMBER_MISMATCH_FACTOR
    return score


def decide(score: float, weakest: float = 1.0) -> tuple[str, str]:
    """score global + score du champ le plus faible (nom ou adresse)."""
    if score < INCONSISTENT_BELOW or weakest < FIELD_MIN:
        return "INCONSISTENT", REASON_INCONSISTENT
    if score >= VERIFIED_MIN and weakest >= FIELD_OK:
        return "VERIFIED", REASON_OK
    return "TO_COMPLETE", REASON_PARTIAL


def result(status: str, reason: str, name=None, address=None, score: float = 0.0) -> dict:
    return {
        "status": status,
        "extractedName": name,
        "extractedAddress": address,
        "consistencyScore": round(score, 2),
        "reason": reason,
    }


def verify(document_type: str, image_base64: str, owner_name: str, listing_address: str) -> dict:
    """Pipeline complet : image → OCR → extraction → score → statut."""
    try:
        img = load_image(image_base64)
    except (UnidentifiedImageError, OSError, Image.DecompressionBombError):
        # fichier corrompu ou pas une image : le document est illisible (pas une erreur d'appel)
        return result("TO_COMPLETE", REASON_UNREADABLE)
    text = run_ocr(preprocess(img))

    if len(re.findall(r"\w", text, flags=re.UNICODE)) < MIN_TEXT_CHARS:
        return result("TO_COMPLETE", REASON_UNREADABLE)

    name, address = extract_fields(text, document_type)
    if name is None or address is None:
        return result("TO_COMPLETE", REASON_FIELDS_MISSING, name, address)

    n_score = name_score(name, owner_name)
    a_score = address_score(address, listing_address)
    score = NAME_WEIGHT * n_score + ADDRESS_WEIGHT * a_score
    status, reason = decide(score, min(n_score, a_score))
    return result(status, reason, name, address, score)
