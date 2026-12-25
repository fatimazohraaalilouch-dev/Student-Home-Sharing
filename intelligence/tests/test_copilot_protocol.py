import json
import logging
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from pydantic import TypeAdapter, ValidationError

from main import (
    COPILOT_MAX_PAYLOAD_BYTES,
    MAX_COPILOT_MAX_PAYLOAD_BYTES,
    MIN_COPILOT_MAX_PAYLOAD_BYTES,
    CopilotFinalResponse,
    CopilotRunRequest,
    CopilotRunResponse,
    CopilotToolCallResponse,
    _parse_copilot_max_payload_bytes,
    app,
)
from groq_adapter import GroqAdapter
from llm_config import GroqConfig

client = TestClient(app)
ENDPOINT = "/internal/v1/copilot/run"
FIXTURES = Path(__file__).parents[2] / "backend" / "src" / "test" / "resources" / "copilot-v1"


def fixture(name):
    return (FIXTURES / name).read_text(encoding="utf-8")


def test_shared_examples_match_strict_pydantic_models():
    request_json = fixture("request.json")
    request = CopilotRunRequest.model_validate_json(request_json)
    decoded_request = CopilotRunRequest.model_validate(json.loads(request_json))
    adapter = TypeAdapter(CopilotRunResponse)
    call_json = fixture("tool-call-response.json")
    final_json = fixture("final-response.json")
    call = adapter.validate_json(call_json)
    decoded_call = CopilotToolCallResponse.model_validate(json.loads(call_json))
    final = adapter.validate_json(final_json)
    decoded_final = CopilotFinalResponse.model_validate(json.loads(final_json))

    assert request.operation == "CHAT"
    assert decoded_request.requestId == request.requestId
    assert request.turn == 1
    assert call.toolCall.name == "search_listings"
    assert decoded_call.toolCall.callId == call.toolCall.callId
    assert final.type == "final"
    assert decoded_final.requestId == final.requestId


def test_java_python_shared_invalid_cases_are_rejected():
    response_adapter = TypeAdapter(CopilotRunResponse)
    cases = json.loads(fixture("validation-cases.json"))
    assert len(cases) == 22
    for case in cases:
        with pytest.raises(ValidationError):
            if case["model"] == "request":
                CopilotRunRequest.model_validate(case["payload"])
            else:
                response_adapter.validate_python(case["payload"])


def test_configuration_payload_respects_la_plage_documentee():
    assert _parse_copilot_max_payload_bytes(str(MIN_COPILOT_MAX_PAYLOAD_BYTES)) == 1
    assert _parse_copilot_max_payload_bytes(str(MAX_COPILOT_MAX_PAYLOAD_BYTES)) == 16 * 1024 * 1024
    assert COPILOT_MAX_PAYLOAD_BYTES == 512 * 1024

    with pytest.raises(RuntimeError):
        _parse_copilot_max_payload_bytes("0")
    with pytest.raises(RuntimeError):
        _parse_copilot_max_payload_bytes(str(MAX_COPILOT_MAX_PAYLOAD_BYTES + 1))


def test_requete_authentifiee_trop_volumineuse_est_refusee_sans_echo(monkeypatch):
    monkeypatch.setenv("SHS_INTELLIGENCE_SERVICE_TOKEN", "expected-secret")

    response = client.post(
        ENDPOINT,
        headers={"Authorization": "Bearer expected-secret"},
        content=b" " * (COPILOT_MAX_PAYLOAD_BYTES + 1),
    )

    assert response.status_code == 413
    assert response.json() == {"detail": "Copilot protocol payload too large"}


def test_requete_non_authentifiee_trop_volumineuse_retourne_401_sans_lire_le_corps(monkeypatch):
    monkeypatch.delenv("SHS_INTELLIGENCE_SERVICE_TOKEN", raising=False)

    class ReceiveProbe:
        def __init__(self, asgi_app):
            self.asgi_app = asgi_app
            self.receive_calls = 0

        async def __call__(self, scope, receive, send):
            if scope["type"] != "http":
                await self.asgi_app(scope, receive, send)
                return

            async def tracked_receive():
                self.receive_calls += 1
                return await receive()

            await self.asgi_app(scope, tracked_receive, send)

    probe = ReceiveProbe(app)
    response = TestClient(probe).post(ENDPOINT, content=b"x" * (COPILOT_MAX_PAYLOAD_BYTES + 1))

    assert response.status_code == 401
    assert probe.receive_calls == 0


@pytest.mark.parametrize("turn", [0, 4])
def test_request_refuse_un_tour_hors_limites(turn):
    request = json.loads(fixture("request.json"))
    request["turn"] = turn

    with pytest.raises(ValidationError):
        CopilotRunRequest.model_validate(request)


def test_request_refuse_les_champs_inconnus():
    request = json.loads(fixture("request.json"))
    request["unexpected"] = True

    with pytest.raises(ValidationError):
        CopilotRunRequest.model_validate(request)


def test_reponse_refuse_un_nom_doutil_non_documente():
    response = json.loads(fixture("tool-call-response.json"))
    response["toolCall"]["name"] = "unknown_tool"

    with pytest.raises(ValidationError):
        CopilotToolCallResponse.model_validate(response)


def test_authentification_absente_incorrecte_ou_secret_non_configure_est_refusee(monkeypatch):
    monkeypatch.setenv("SHS_INTELLIGENCE_SERVICE_TOKEN", "expected-secret")

    missing = client.post(ENDPOINT, content=b"not-json")
    wrong = client.post(ENDPOINT, headers={"Authorization": "Bearer wrong-secret"}, content=b"not-json")

    monkeypatch.delenv("SHS_INTELLIGENCE_SERVICE_TOKEN")
    unconfigured = client.post(ENDPOINT, headers={"Authorization": "Bearer expected-secret"}, content=b"not-json")

    assert missing.status_code == 401
    assert wrong.status_code == 401
    assert unconfigured.status_code == 401
    assert "expected-secret" not in missing.text + wrong.text + unconfigured.text


def test_authentification_valide_avec_configuration_absente_retourne_une_erreur_controlee(monkeypatch):
    monkeypatch.setenv("SHS_INTELLIGENCE_SERVICE_TOKEN", "expected-secret")
    monkeypatch.delenv("SHS_LLM_API_KEY", raising=False)
    monkeypatch.delenv("SHS_LLM_MODEL", raising=False)

    response = client.post(
        ENDPOINT,
        headers={"Authorization": "Bearer expected-secret"},
        content=fixture("request.json"),
    )

    assert response.status_code == 503
    assert response.json() == {"detail": "Copilot inference unavailable"}
    assert "expected-secret" not in response.text


def test_route_authentifiee_utilise_un_fournisseur_http_simule(monkeypatch):
    import main

    monkeypatch.setenv("SHS_INTELLIGENCE_SERVICE_TOKEN", "expected-secret")

    class FakeTransport:
        def __call__(self, url, headers, body, timeout, max_response_bytes):
            import json

            assert url == "https://api.groq.com/openai/v1/chat/completions"
            assert headers["Authorization"] == "Bearer fake-groq-api-key"
            assert timeout == 20
            provider_response = {
                "choices": [{
                    "finish_reason": "stop",
                    "message": {
                        "role": "assistant",
                        "content": json.dumps({"text": "Réponse fictive", "certainty": "HIGH"}),
                    },
                }]
            }
            return 200, json.dumps(provider_response).encode(), "application/json"

    fake_adapter = GroqAdapter(GroqConfig("fake-groq-api-key", "openai/gpt-oss-20b"), transport=FakeTransport())
    monkeypatch.setattr(main, "create_groq_adapter", lambda: fake_adapter)

    response = client.post(
        ENDPOINT,
        headers={"Authorization": "Bearer expected-secret"},
        content=fixture("request.json"),
    )

    assert response.status_code == 200
    assert response.json()["requestId"] == "11111111-1111-4111-8111-111111111111"
    assert response.json()["turn"] == 1
    assert response.json()["type"] == "final"
    assert response.json()["result"]["text"] == "Réponse fictive"
    assert "fake-groq-api-key" not in response.text


def test_route_groq_inconnu_retourne_le_signal_fixe_sans_nom_brut(monkeypatch, caplog):
    import main

    monkeypatch.setenv("SHS_INTELLIGENCE_SERVICE_TOKEN", "expected-secret")
    unknown_name = "delete_listing_private_name"
    provider_response = {
        "choices": [{
            "finish_reason": "tool_calls",
            "message": {
                "role": "assistant",
                "content": None,
                "tool_calls": [{
                    "id": "provider-call-1",
                    "type": "function",
                    "function": {"name": unknown_name, "arguments": "{}"},
                }],
            },
        }]
    }

    class FakeTransport:
        def __call__(self, url, headers, body, timeout, max_response_bytes):
            return 200, json.dumps(provider_response).encode(), "application/json"

    fake_adapter = GroqAdapter(
        GroqConfig("fake-groq-api-key", "openai/gpt-oss-20b"), transport=FakeTransport())
    monkeypatch.setattr(main, "create_groq_adapter", lambda: fake_adapter)

    with caplog.at_level(logging.DEBUG):
        response = client.post(
            ENDPOINT,
            headers={"Authorization": "Bearer expected-secret"},
            content=fixture("request.json"),
        )

    assert response.status_code == 422
    assert response.content == b'{"code":"UNKNOWN_TOOL"}'
    assert unknown_name not in response.text
    assert unknown_name not in caplog.text
    assert "fake-groq-api-key" not in response.text + caplog.text


def test_route_groq_inconnu_au_tour_trois_retourne_le_signal_fixe(monkeypatch, caplog):
    import main

    monkeypatch.setenv("SHS_INTELLIGENCE_SERVICE_TOKEN", "expected-secret")
    unknown_name = "delete_listing_private_name"
    provider_response = {
        "choices": [{
            "finish_reason": "tool_calls",
            "message": {
                "role": "assistant",
                "content": None,
                "tool_calls": [{
                    "id": "provider-call-final-turn",
                    "type": "function",
                    "function": {"name": unknown_name, "arguments": "{}"},
                }],
            },
        }]
    }

    class FakeTransport:
        def __call__(self, url, headers, body, timeout, max_response_bytes):
            return 200, json.dumps(provider_response).encode(), "application/json"

    fake_adapter = GroqAdapter(
        GroqConfig("fake-groq-api-key", "openai/gpt-oss-20b"), transport=FakeTransport())
    monkeypatch.setattr(main, "create_groq_adapter", lambda: fake_adapter)
    request = json.loads(fixture("request.json"))
    request["turn"] = 3

    with caplog.at_level(logging.DEBUG):
        response = client.post(
            ENDPOINT,
            headers={"Authorization": "Bearer expected-secret"},
            json=request,
        )

    assert response.status_code == 422
    assert response.content == b'{"code":"UNKNOWN_TOOL"}'
    assert unknown_name not in response.text + caplog.text
    assert "fake-groq-api-key" not in response.text + caplog.text


@pytest.mark.parametrize(("provider_status", "expected_code"), [
    (401, "PROVIDER_AUTHENTICATION"),
    (403, "PROVIDER_AUTHENTICATION"),
    (429, "PROVIDER_RATE_LIMIT"),
    (500, "PROVIDER_HTTP_ERROR"),
])
def test_route_transporte_une_categorie_fournisseur_interne_fixe(
        monkeypatch, provider_status, expected_code):
    import main

    monkeypatch.setenv("SHS_INTELLIGENCE_SERVICE_TOKEN", "expected-secret")

    class FakeTransport:
        def __call__(self, url, headers, body, timeout, max_response_bytes):
            return provider_status, b'{"error":"private provider detail"}', "application/json"

    fake_adapter = GroqAdapter(
        GroqConfig("fake-groq-api-key", "openai/gpt-oss-20b"), transport=FakeTransport())
    monkeypatch.setattr(main, "create_groq_adapter", lambda: fake_adapter)

    response = client.post(
        ENDPOINT,
        headers={"Authorization": "Bearer expected-secret"},
        content=fixture("request.json"),
    )

    assert response.status_code == 502
    assert response.content == json.dumps({"code": expected_code}, separators=(",", ":")).encode()
    assert "private provider detail" not in response.text
    assert "fake-groq-api-key" not in response.text


def test_route_transporte_une_reponse_fournisseur_invalide_sous_code_interne_fixe(monkeypatch):
    import main

    monkeypatch.setenv("SHS_INTELLIGENCE_SERVICE_TOKEN", "expected-secret")

    class FakeTransport:
        def __call__(self, url, headers, body, timeout, max_response_bytes):
            return 200, b"not-json", "application/json"

    fake_adapter = GroqAdapter(
        GroqConfig("fake-groq-api-key", "openai/gpt-oss-20b"), transport=FakeTransport())
    monkeypatch.setattr(main, "create_groq_adapter", lambda: fake_adapter)

    response = client.post(
        ENDPOINT,
        headers={"Authorization": "Bearer expected-secret"},
        content=fixture("request.json"),
    )

    assert response.status_code == 502
    assert response.content == b'{"code":"PROVIDER_INVALID_RESPONSE"}'
    assert "fake-groq-api-key" not in response.text


def test_requete_authentifiee_mal_formee_est_rejetee_sans_fuite(monkeypatch):
    monkeypatch.setenv("SHS_INTELLIGENCE_SERVICE_TOKEN", "expected-secret")
    request = json.loads(fixture("request.json"))
    request["unexpected"] = "sentinel"

    response = client.post(ENDPOINT, headers={"Authorization": "Bearer expected-secret"}, json=request)

    assert response.status_code == 422
    assert "sentinel" not in response.text


@pytest.mark.parametrize("invalid_body", [
    {"requestId": None, "operation": "CHAT", "turn": 1, "input": {}, "toolResults": []},
    {"requestId": "11111111-1111-4111-8111-111111111111", "operation": "CHAT", "turn": "1", "input": {}, "toolResults": []},
])
def test_route_refuse_les_champs_nuls_et_mal_types(monkeypatch, invalid_body):
    monkeypatch.setenv("SHS_INTELLIGENCE_SERVICE_TOKEN", "expected-secret")

    response = client.post(ENDPOINT, headers={"Authorization": "Bearer expected-secret"}, json=invalid_body)

    assert response.status_code == 422
    assert "expected-secret" not in response.text


def test_discriminant_de_reponse_est_valide_strictement():
    adapter = TypeAdapter(CopilotRunResponse)
    response = json.loads(fixture("final-response.json"))
    response["type"] = "unknown"

    with pytest.raises(ValidationError):
        adapter.validate_python(response)


def test_route_non_versionnee_simulee_est_retiree():
    response = client.post("/internal/copilot/run", content=b"{}")

    assert response.status_code == 404