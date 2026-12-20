"""Service d'intelligence SHS. /internal/proof/verify (S3-A1), /internal/rank (S3-B1) et /internal/trust
(S3-A3) sont RÉELLES ; copilot/run reste SIMULÉE (les vraies règles arrivent plus tard)."""
import logging
from typing import Literal

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

import proof_verify
import ranking
import trust as trust_rules

logger = logging.getLogger("shs.intelligence")

app = FastAPI(title="SHS intelligence (simulé)")


class RankIn(BaseModel):
    """candidates : id, price_monthly, distance_km, amenities, rating_avg, review_count.
    importances : budget, distance, amenities, rating (0 à 100).
    criteria : budget_max, max_distance_km, amenities (équipements souhaités)."""
    candidates: list[dict] = Field(default=[], max_length=1000)
    importances: dict = {}
    criteria: dict = {}


class TrustOther(BaseModel):
    """Une autre annonce à comparer : seulement le texte et les empreintes de photos, aucune identité."""
    id: str = ""
    description: str | None = Field(default=None, max_length=5000)
    photo_hashes: list[str] = Field(default=[], max_length=50)


class TrustIn(BaseModel):
    """listing_id : identifiant (pour le journal). description, price_monthly, photo_count, photo_hashes :
    l'annonce analysée. others : annonces d'AUTRES propriétaires à comparer. zone_prices : loyers des
    annonces voisines de même type. Tous les champs hors listing_id sont facultatifs : sans eux, seules
    les règles qui n'en ont pas besoin s'appliquent."""
    listing_id: str
    description: str | None = Field(default=None, max_length=5000)
    price_monthly: float | None = None
    photo_count: int = Field(default=0, ge=0)
    photo_hashes: list[str] = Field(default=[], max_length=50)
    others: list[TrustOther] = Field(default=[], max_length=1000)
    zone_prices: list[float] = Field(default=[], max_length=1000)


class ProofIn(BaseModel):
    document_type: Literal["TITLE_DEED", "PURCHASE_CONTRACT", "LEASE_WITH_SUBLET_AUTH", "POWER_OF_ATTORNEY"]
    file_hash: str
    # Image déchiffrée en mémoire par l'API (10 Mo max => ~13,4 M caractères en Base64).
    image_base64: str = Field(max_length=14_000_000)
    owner_name: str = Field(min_length=1, max_length=200)
    listing_address: str = Field(min_length=1, max_length=500)


class ProofOut(BaseModel):
    status: Literal["VERIFIED", "TO_COMPLETE", "INCONSISTENT"]
    extractedName: str | None = None
    extractedAddress: str | None = None
    consistencyScore: float = Field(ge=0, le=1)
    reason: str


class CopilotIn(BaseModel):
    user_id: str
    task: str
    payload: dict = {}


@app.get("/health")
def health():
    return {"status": "ok", "simulated": True}


@app.post("/internal/rank")
def rank(body: RankIn):
    """Score de COMPATIBILITÉ (préférences du locataire), jamais un score de risque.
    Ne journalise aucune donnée personnelle : seulement le nombre de candidats."""
    items = ranking.rank(body.candidates, body.importances, body.criteria)
    logger.info("rank candidats=%d", len(items))
    return {"items": items}


@app.post("/internal/trust")
def trust(body: TrustIn):
    """Indice de risque : un signal d'attention expliqué par des règles, jamais une accusation.
    Ne journalise ni la description ni les photos : seulement l'annonce, le niveau et le nombre de comparaisons."""
    out = trust_rules.evaluate(
        body.description, body.price_monthly, body.photo_count, body.photo_hashes,
        [o.model_dump() for o in body.others], body.zone_prices)
    logger.info("trust listing=%s level=%s score=%s comparees=%d", body.listing_id, out["level"],
                out["riskScore"], len(body.others))
    return out


@app.post("/internal/proof/verify", response_model=ProofOut)
def proof_verify_route(body: ProofIn):
    """Score de COHÉRENCE du justificatif, jamais une conclusion juridique.
    Ne journalise ni le nom, ni l'adresse, ni le texte extrait."""
    try:
        out = proof_verify.verify(body.document_type, body.image_base64, body.owner_name, body.listing_address)
    except proof_verify.InvalidImageData:
        raise HTTPException(status_code=422, detail="image_base64 invalide")
    except proof_verify.OcrUnavailable:
        logger.error("OCR indisponible (Tesseract absent)")
        raise HTTPException(status_code=503, detail="OCR indisponible")
    logger.info("proof/verify file_hash=%s status=%s score=%s", body.file_hash[:12], out["status"], out["consistencyScore"])
    return out


@app.post("/internal/copilot/run")
def copilot_run(body: CopilotIn):
    return {
        "text": "Réponse simulée. Copilot peut se tromper. Vérifiez les informations avant de vous engager.",
        "certainty": "LOW",
        "listings": [],
    }
