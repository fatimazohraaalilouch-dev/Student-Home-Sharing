"""Service d'intelligence SHS. /internal/proof/verify (S3-A1) et /internal/rank (S3-B1) sont RÉELLES ;
trust et copilot/run restent SIMULÉES (les vraies règles arrivent plus tard)."""
import logging
from typing import Literal

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

import proof_verify
import ranking

logger = logging.getLogger("shs.intelligence")

app = FastAPI(title="SHS intelligence (simulé)")


class RankIn(BaseModel):
    """candidates : id, price_monthly, distance_km, amenities, rating_avg, review_count.
    importances : budget, distance, amenities, rating (0 à 100).
    criteria : budget_max, max_distance_km, amenities (équipements souhaités)."""
    candidates: list[dict] = Field(default=[], max_length=1000)
    importances: dict = {}
    criteria: dict = {}


class TrustIn(BaseModel):
    listing_id: str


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
    return {"riskScore": 20, "level": "LOW", "reasons": [], "simulated": True}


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
