"""Service d'intelligence SHS avec un adaptateur Groq pour le protocole Copilot v1."""
import hmac
import logging
import os
from typing import Annotated, Any, Literal
from uuid import UUID

from fastapi import FastAPI, HTTPException
from fastapi.exceptions import RequestValidationError
from fastapi.exception_handlers import request_validation_exception_handler
from fastapi.responses import JSONResponse
from pydantic import BeforeValidator, BaseModel, ConfigDict, Field, TypeAdapter, ValidationError

from groq_adapter import GroqAdapter, GroqAdapterError
from llm_config import load_groq_config
import proof_verify
import ranking
import trust as trust_rules

logger = logging.getLogger("shs.intelligence")

app = FastAPI(title="SHS intelligence (simulé)")

MIN_COPILOT_MAX_PAYLOAD_BYTES = 1
MAX_COPILOT_MAX_PAYLOAD_BYTES = 16 * 1024 * 1024


def _parse_copilot_max_payload_bytes(value: str) -> int:
    try:
        max_payload_bytes = int(value)
    except ValueError as exception:
        raise RuntimeError("SHS_COPILOT_MAX_PAYLOAD_BYTES must be an integer") from exception
    if not MIN_COPILOT_MAX_PAYLOAD_BYTES <= max_payload_bytes <= MAX_COPILOT_MAX_PAYLOAD_BYTES:
        raise RuntimeError("SHS_COPILOT_MAX_PAYLOAD_BYTES must be between 1 and 16777216")
    return max_payload_bytes


COPILOT_MAX_PAYLOAD_BYTES = _parse_copilot_max_payload_bytes(
    os.environ.get("SHS_COPILOT_MAX_PAYLOAD_BYTES", "524288")
)
COPILOT_PROVIDER_FAILURE_CODES = {
    "authentication": "PROVIDER_AUTHENTICATION",
    "rate_limit": "PROVIDER_RATE_LIMIT",
    "provider_http_error": "PROVIDER_HTTP_ERROR",
    "invalid_response": "PROVIDER_INVALID_RESPONSE",
}


def _parse_json_uuid(value: Any) -> Any:
    if isinstance(value, UUID):
        return value
    if isinstance(value, str):
        try:
            return UUID(value)
        except ValueError:
            return value
    return value


JsonUUID = Annotated[UUID, BeforeValidator(_parse_json_uuid)]


class CopilotPayloadLimitMiddleware:
    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        if (scope["type"] != "http" or scope.get("method") != "POST"
                or scope.get("path", "").rstrip("/") != "/internal/v1/copilot/run"):
            await self.app(scope, receive, send)
            return

        body = bytearray()
        while True:
            message = await receive()
            if message["type"] == "http.disconnect":
                return
            if message["type"] != "http.request":
                continue
            body.extend(message.get("body", b""))
            if len(body) > COPILOT_MAX_PAYLOAD_BYTES:
                response_body = b'{"detail":"Copilot protocol payload too large"}'
                await send({
                    "type": "http.response.start",
                    "status": 413,
                    "headers": [(b"content-type", b"application/json"),
                                (b"content-length", str(len(response_body)).encode())],
                })
                await send({"type": "http.response.body", "body": response_body})
                return
            if not message.get("more_body", False):
                break

        body_sent = False

        async def replay_body():
            nonlocal body_sent
            if not body_sent:
                body_sent = True
                return {"type": "http.request", "body": bytes(body), "more_body": False}
            return {"type": "http.disconnect"}

        await self.app(scope, replay_body, send)


app.add_middleware(CopilotPayloadLimitMiddleware)


@app.middleware("http")
async def authenticate_copilot_service(request, call_next):
    if request.method == "POST" and request.url.path.rstrip("/") == "/internal/v1/copilot/run":
        expected_token = os.environ.get("SHS_INTELLIGENCE_SERVICE_TOKEN", "")
        authorization = request.headers.get("authorization", "")
        scheme, separator, supplied_token = authorization.partition(" ")
        supplied_token = supplied_token.strip()
        if (not expected_token or not separator or scheme.lower() != "bearer" or not supplied_token
                or not hmac.compare_digest(supplied_token.encode(), expected_token.encode())):
            return JSONResponse(
                status_code=401,
                content={"detail": "Invalid service credentials"},
                headers={"WWW-Authenticate": "Bearer"},
            )
    return await call_next(request)


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)


class CopilotToolResult(StrictModel):
    callId: JsonUUID
    result: dict[str, Any]


class CopilotRunRequest(StrictModel):
    requestId: JsonUUID
    operation: Literal["CHAT", "ADVICE", "COMPARE", "RELIABILITY"]
    turn: int = Field(ge=1, le=3)
    input: dict[str, Any]
    toolResults: list[CopilotToolResult]


class CopilotToolCall(StrictModel):
    callId: JsonUUID
    name: Literal["search_listings", "get_listing", "get_reliability", "compare_listings"]
    arguments: dict[str, Any]


class CopilotToolCallResponse(StrictModel):
    requestId: JsonUUID
    turn: int = Field(ge=1, le=3)
    type: Literal["tool_call"]
    toolCall: CopilotToolCall


class CopilotFinalResponse(StrictModel):
    requestId: JsonUUID
    turn: int = Field(ge=1, le=3)
    type: Literal["final"]
    result: dict[str, Any]


CopilotRunResponse = Annotated[
    CopilotToolCallResponse | CopilotFinalResponse,
    Field(discriminator="type"),
]
copilot_response_adapter = TypeAdapter(CopilotRunResponse)


@app.exception_handler(RequestValidationError)
async def handle_request_validation_error(request, exception):
    if request.url.path.rstrip("/") == "/internal/v1/copilot/run":
        return JSONResponse(status_code=422, content={"detail": "Invalid Copilot protocol request"})
    return await request_validation_exception_handler(request, exception)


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


@app.post("/internal/v1/copilot/run")
def copilot_run(body: CopilotRunRequest):
    try:
        response = create_groq_adapter().run(body.model_dump(mode="json"))
        return copilot_response_adapter.validate_python(response)
    except RuntimeError:
        raise HTTPException(status_code=503, detail="Copilot inference unavailable") from None
    except GroqAdapterError as exception:
        if exception.kind == "unknown_tool":
            return JSONResponse(status_code=422, content={"code": "UNKNOWN_TOOL"})
        provider_failure_code = COPILOT_PROVIDER_FAILURE_CODES.get(exception.kind)
        if provider_failure_code is not None:
            return JSONResponse(status_code=502, content={"code": provider_failure_code})
        status_code = 502 if exception.kind in {
            "invalid_response",
            "invalid_tool_arguments",
            "multiple_tool_calls",
            "tool_call_on_final_turn",
        } else 503
        if exception.kind == "timeout":
            status_code = 504
        raise HTTPException(status_code=status_code, detail="Copilot inference unavailable") from None
    except ValidationError:
        raise HTTPException(status_code=502, detail="Copilot inference unavailable") from None


def create_groq_adapter() -> GroqAdapter:
    return GroqAdapter(
        load_groq_config(),
        max_payload_bytes=COPILOT_MAX_PAYLOAD_BYTES,
    )
