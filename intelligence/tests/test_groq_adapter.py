import json
import logging
from uuid import UUID

import pytest
from pydantic import TypeAdapter

from groq_adapter import (
    ALLOWED_TOOLS,
    DISCLAIMER,
    GROQ_CHAT_COMPLETIONS_URL,
    GroqAdapter,
    GroqAdapterError,
)
from llm_config import GroqConfig, load_groq_config
from main import CopilotRunResponse

REQUEST_ID = "11111111-1111-4111-8111-111111111111"


class FakeTransport:
    def __init__(self, response=None, *, status=200, content_type="application/json", error=None):
        self.response = response
        self.status = status
        self.content_type = content_type
        self.error = error
        self.calls = []

    def __call__(self, url, headers, body, timeout, max_response_bytes):
        self.calls.append((url, dict(headers), body, timeout, max_response_bytes))
        if self.error is not None:
            raise self.error
        response_body = self.response if isinstance(self.response, bytes) else json.dumps(self.response).encode()
        return self.status, response_body, self.content_type


def request(operation="CHAT", turn=1, input_data=None, tool_results=None):
    return {
        "requestId": REQUEST_ID,
        "operation": operation,
        "turn": turn,
        "input": {} if input_data is None else input_data,
        "toolResults": [] if tool_results is None else tool_results,
    }


def provider_final(content, finish_reason="stop"):
    return {
        "choices": [{
            "finish_reason": finish_reason,
            "message": {"role": "assistant", "content": json.dumps(content, ensure_ascii=False)},
        }]
    }


def provider_tool_calls(calls):
    return {
        "choices": [{
            "finish_reason": "tool_calls",
            "message": {"role": "assistant", "content": None, "tool_calls": calls},
        }]
    }


def tool_call(name="search_listings", arguments="{}", call_id="provider-call-1"):
    return {
        "id": call_id,
        "type": "function",
        "function": {"name": name, "arguments": arguments},
    }


def adapter(transport, *, max_payload_bytes=512 * 1024):
    return GroqAdapter(
        GroqConfig("fake-groq-api-key", "openai/gpt-oss-20b"),
        transport=transport,
        max_payload_bytes=max_payload_bytes,
    )


def test_construit_une_requete_chat_completions_avec_le_modele_et_les_garde_fous():
    transport = FakeTransport(provider_final({"text": "Conseil fictif", "certainty": "MEDIUM"}))

    result = adapter(transport).run(request(input_data={"message": "Données fictives"}))

    url, headers, raw_body, timeout, max_response_bytes = transport.calls[0]
    body = json.loads(raw_body)
    assert url == GROQ_CHAT_COMPLETIONS_URL
    assert headers["Authorization"] == "Bearer fake-groq-api-key"
    assert body["model"] == "openai/gpt-oss-20b"
    assert body["max_completion_tokens"] == 512
    assert body["parallel_tool_calls"] is False
    assert body["tool_choice"] == "auto"
    assert {item["function"]["name"] for item in body["tools"]} == {
        "search_listings", "get_listing"
    }
    assert timeout == 20
    assert max_response_bytes == 512 * 1024
    assert result["requestId"] == REQUEST_ID
    assert result["turn"] == 1
    assert result["type"] == "final"
    assert result["result"]["disclaimer"] == DISCLAIMER


@pytest.mark.parametrize(("operation", "expected_tools"), [
    ("CHAT", {"search_listings", "get_listing"}),
    ("ADVICE", set()),
    ("COMPARE", {"compare_listings"}),
    ("RELIABILITY", {"get_reliability"}),
])
def test_expose_uniquement_les_outils_autorises_pour_operation(operation, expected_tools):
    final = (
        {"summary": "Résumé fictif", "certainty": "LOW", "suggestedReply": "Brouillon fictif"}
        if operation == "ADVICE"
        else {"text": "Résultat fictif", "certainty": "LOW"}
    )
    transport = FakeTransport(provider_final(final))

    adapter(transport).run(request(operation=operation))

    provider_request = json.loads(transport.calls[0][2])
    actual_tools = {tool["function"]["name"] for tool in provider_request.get("tools", [])}
    assert actual_tools == expected_tools
    assert provider_request["tool_choice"] == ("auto" if expected_tools else "none")


def test_transmet_les_schemas_json_stricts_et_exactement_approuves():
    definitions = {}
    for operation in ("CHAT", "COMPARE", "RELIABILITY"):
        transport = FakeTransport(provider_final({"text": "Résultat fictif", "certainty": "LOW"}))
        adapter(transport).run(request(operation=operation))
        definitions.update({
            item["function"]["name"]: item["function"]["parameters"]
            for item in json.loads(transport.calls[0][2])["tools"]
        })
    assert definitions["search_listings"] == {
        "type": "object",
        "additionalProperties": False,
        "required": [],
        "properties": {
            "budgetMin": {"type": "number", "minimum": 0},
            "budgetMax": {"type": "number", "minimum": 0},
            "maxDistanceKm": {"type": "number", "exclusiveMinimum": 0},
            "type": {
                "type": "array",
                "items": {"type": "string", "enum": ["ROOM", "STUDIO", "APARTMENT", "SHARED_ROOM"]},
            },
            "amenities": {
                "type": "array",
                "items": {
                    "type": "string",
                    "enum": ["WIFI", "HOT_WATER", "KITCHEN", "WASHER", "DESK", "AIR_CONDITIONING"],
                },
            },
            "furnished": {"type": "boolean"},
            "availableFrom": {"type": "string", "format": "date"},
            "sort": {"type": "string", "enum": ["COMPATIBILITY", "PRICE", "DISTANCE"]},
        },
    }
    for tool_name in ("get_listing", "get_reliability"):
        assert definitions[tool_name] == {
            "type": "object",
            "additionalProperties": False,
            "required": ["listingId"],
            "properties": {"listingId": {"type": "string", "format": "uuid"}},
        }
    assert definitions["compare_listings"] == {
        "type": "object",
        "additionalProperties": False,
        "required": ["listingIds"],
        "properties": {
            "listingIds": {
                "type": "array",
                "minItems": 3,
                "maxItems": 3,
                "uniqueItems": True,
                "items": {"type": "string", "format": "uuid"},
            },
        },
    }


@pytest.mark.parametrize(("operation", "name", "arguments"), [
    ("CHAT", "search_listings", {
        "budgetMin": 0,
        "budgetMax": 2500,
        "maxDistanceKm": 8.5,
        "type": ["ROOM", "STUDIO"],
        "amenities": ["WIFI", "DESK"],
        "furnished": True,
        "availableFrom": "2026-12-24",
        "sort": "PRICE",
    }),
    ("CHAT", "get_listing", {"listingId": "11111111-1111-4111-8111-111111111111"}),
    ("RELIABILITY", "get_reliability", {"listingId": "11111111-1111-4111-8111-111111111111"}),
    ("COMPARE", "compare_listings", {"listingIds": [
        "11111111-1111-4111-8111-111111111111",
        "22222222-2222-4222-8222-222222222222",
        "33333333-3333-4333-8333-333333333333",
    ]}),
])
def test_valide_et_normalise_les_arguments_de_chaque_outil(operation, name, arguments):
    transport = FakeTransport(provider_tool_calls([tool_call(name=name, arguments=json.dumps(arguments))]))

    result = adapter(transport).run(request(operation=operation))

    assert result["type"] == "tool_call"
    assert result["toolCall"]["name"] == name
    assert result["toolCall"]["arguments"] == arguments


@pytest.mark.parametrize(("operation", "name", "arguments"), [
    ("CHAT", "search_listings", '{"budgetMin":1,"budgetMax":0}'),
    ("CHAT", "search_listings", '{"budgetMin":-1}'),
    ("CHAT", "search_listings", '{"maxDistanceKm":0}'),
    ("CHAT", "search_listings", '{"type":["PENTHOUSE"]}'),
    ("CHAT", "search_listings", '{"amenities":["POOL"]}'),
    ("CHAT", "search_listings", '{"furnished":"true"}'),
    ("CHAT", "search_listings", '{"sort":[]}'),
    ("CHAT", "search_listings", '{"availableFrom":"24-12-2026"}'),
    ("CHAT", "search_listings", '{"bbox":"0,0,1,1"}'),
    ("CHAT", "search_listings", '{"furnished":null}'),
    ("CHAT", "get_listing", '{}'),
    ("CHAT", "get_listing", '{"listingId":"not-a-uuid"}'),
    ("CHAT", "get_listing", '{"listingId":"11111111-1111-4111-8111-111111111111","userId":"x"}'),
    ("RELIABILITY", "get_reliability", '{}'),
    ("COMPARE", "compare_listings", '{"listingIds":["11111111-1111-4111-8111-111111111111"]}'),
    ("COMPARE", "compare_listings", '{"listingIds":["11111111-1111-4111-8111-111111111111",'
     '"11111111-1111-4111-8111-111111111111","33333333-3333-4333-8333-333333333333"]}'),
    ("COMPARE", "compare_listings", '{"listingIds":[],"userId":"x"}'),
])
def test_rejette_arguments_hors_schema_et_contraintes(operation, name, arguments):
    transport = FakeTransport(provider_tool_calls([tool_call(name=name, arguments=arguments)]))

    with pytest.raises(GroqAdapterError) as error:
        adapter(transport).run(request(operation=operation))

    assert error.value.kind == "invalid_tool_arguments"


def test_convertit_une_reponse_finale_chat():
    transport = FakeTransport(provider_final({"text": "Réponse", "certainty": "HIGH"}))

    result = adapter(transport).run(request())

    assert result["result"] == {"text": "Réponse", "certainty": "HIGH", "disclaimer": DISCLAIMER}


def test_convertit_une_reponse_finale_advice_et_garde_les_suggestions_modifiables():
    transport = FakeTransport(provider_final({
        "summary": "Résumé fictif",
        "certainty": "LOW",
        "suggestedReply": "Brouillon modifiable",
        "attentionPoints": ["Point à vérifier"],
        "options": ["demander des précisions"],
    }))

    result = adapter(transport).run(request(operation="ADVICE"))

    assert result["result"] == {
        "summary": "Résumé fictif",
        "certainty": "LOW",
        "suggestedReply": "Brouillon modifiable",
        "attentionPoints": ["Point à vérifier"],
        "options": ["demander des précisions"],
        "disclaimer": DISCLAIMER,
    }


@pytest.mark.parametrize("operation", ["COMPARE", "RELIABILITY"])
def test_compare_et_reliability_suivent_le_schema_commun_actuel_sans_champ_invente(operation):
    transport = FakeTransport(provider_final({"text": "Résultat fictif", "certainty": "MEDIUM"}))

    result = adapter(transport).run(request(operation=operation))

    assert result["result"] == {
        "text": "Résultat fictif",
        "certainty": "MEDIUM",
        "disclaimer": DISCLAIMER,
    }
    assert set(result["result"]) == {"text", "certainty", "disclaimer"}


def test_convertit_un_appel_outil_unique_valide_vers_le_protocole_v1():
    transport = FakeTransport(provider_tool_calls([tool_call()]))

    result = adapter(transport).run(request())
    validated = TypeAdapter(CopilotRunResponse).validate_python(result)

    assert validated.type == "tool_call"
    assert validated.requestId == UUID(REQUEST_ID)
    assert validated.turn == 1
    assert validated.toolCall.name == "search_listings"
    assert validated.toolCall.arguments == {}
    assert isinstance(validated.toolCall.callId, UUID)


def test_integre_les_tool_results_du_tour_precedent_dans_le_contexte_suivant():
    tool_results = [{"callId": "22222222-2222-4222-8222-222222222222", "result": {"items": [{"id": "fake-listing"}]}}]
    transport = FakeTransport(provider_final({"text": "Synthèse fictive", "certainty": "LOW"}))

    adapter(transport).run(request(turn=2, tool_results=tool_results))

    body = json.loads(transport.calls[0][2])
    context = json.loads(body["messages"][1]["content"])
    assert context["toolResults"] == tool_results


def test_nemet_aucun_outil_au_troisieme_tour_et_refuse_un_tool_call_fournisseur():
    transport = FakeTransport(provider_tool_calls([tool_call()]))

    with pytest.raises(GroqAdapterError) as error:
        adapter(transport).run(request(turn=3))

    body = json.loads(transport.calls[0][2])
    assert "tools" not in body
    assert body["tool_choice"] == "none"
    assert error.value.kind == "tool_call_on_final_turn"


def test_refuse_un_outil_inconnu():
    unknown_name = "delete_listing_private_name"
    transport = FakeTransport(provider_tool_calls([tool_call(name=unknown_name)]))

    with pytest.raises(GroqAdapterError) as error:
        adapter(transport).run(request())

    assert error.value.kind == "unknown_tool"
    assert unknown_name not in str(error.value)


def test_un_outil_inconnu_au_tour_trois_reste_classe_unknown_tool():
    unknown_name = "delete_listing_private_name"
    transport = FakeTransport(provider_tool_calls([tool_call(name=unknown_name)]))

    with pytest.raises(GroqAdapterError) as error:
        adapter(transport).run(request(turn=3))

    assert error.value.kind == "unknown_tool"
    assert unknown_name not in str(error.value)


def test_refuse_plusieurs_appels_outils_memes_si_le_fournisseur_a_desactive_le_parallele():
    transport = FakeTransport(provider_tool_calls([tool_call(), tool_call(name="get_listing")]))

    with pytest.raises(GroqAdapterError) as error:
        adapter(transport).run(request())

    assert error.value.kind == "multiple_tool_calls"


def test_refuse_les_arguments_doutil_non_json_ou_non_objet():
    for arguments in ("{invalid", "[]"):
        transport = FakeTransport(provider_tool_calls([tool_call(arguments=arguments)]))

        with pytest.raises(GroqAdapterError):
            adapter(transport).run(request())


def test_normalise_le_timeout_sans_retry():
    transport = FakeTransport(error=TimeoutError())

    with pytest.raises(GroqAdapterError) as error:
        adapter(transport).run(request())

    assert error.value.kind == "timeout"
    assert len(transport.calls) == 1


@pytest.mark.parametrize(("status", "expected_kind"), [
    (401, "authentication"),
    (403, "authentication"),
    (429, "rate_limit"),
    (500, "provider_http_error"),
])
def test_normalise_les_erreurs_http_fournisseur_sans_renvoyer_le_corps(status, expected_kind):
    transport = FakeTransport(
        {"error": {"message": "fake-groq-api-key private-data"}},
        status=status,
    )

    with pytest.raises(GroqAdapterError) as error:
        adapter(transport).run(request())

    assert error.value.kind == expected_kind
    assert "fake-groq-api-key" not in str(error.value)
    assert "private-data" not in str(error.value)


def test_refuse_une_reponse_http_non_json_ou_un_json_fournisseur_malforme():
    invalid_responses = [
        FakeTransport(b"not-json"),
        FakeTransport(b"{}", content_type="text/plain"),
        FakeTransport({"choices": []}),
    ]
    for transport in invalid_responses:
        with pytest.raises(GroqAdapterError) as error:
            adapter(transport).run(request())
        assert error.value.kind == "invalid_response"


def test_limite_le_corps_envoye_et_recu_avec_la_limite_configurable_existante():
    outbound_transport = FakeTransport(provider_final({"text": "Réponse", "certainty": "LOW"}))
    with pytest.raises(GroqAdapterError) as outbound_error:
        adapter(outbound_transport, max_payload_bytes=128).run(request(input_data={"message": "x"}))

    inbound_transport = FakeTransport(b"x" * (4097))
    with pytest.raises(GroqAdapterError) as inbound_error:
        adapter(inbound_transport, max_payload_bytes=4096).run(request())

    assert outbound_error.value.kind == "request_too_large"
    assert not outbound_transport.calls
    assert inbound_error.value.kind == "invalid_response"


def test_refuse_un_contenu_final_non_json_vide_ou_inexploitable():
    contents = ["not-json", "", "[]", '{"text":"x","text":"y","certainty":"LOW"}']
    for content in contents:
        transport = FakeTransport({
            "choices": [{"finish_reason": "stop", "message": {"role": "assistant", "content": content}}]
        })
        with pytest.raises(GroqAdapterError) as error:
            adapter(transport).run(request())
        assert error.value.kind == "invalid_response"


@pytest.mark.parametrize("environment", [
    {"SHS_LLM_MODEL": "openai/gpt-oss-20b"},
    {"SHS_LLM_API_KEY": "fake-groq-api-key"},
])
def test_configuration_absente_est_refusee_sans_secret(environment):
    with pytest.raises(RuntimeError):
        load_groq_config(environment)


def test_aucune_donnee_ou_cle_napparait_dans_les_logs(caplog):
    secret = "fake-groq-api-key"
    sensitive_text = "message-confidentiel-fictif"
    transport = FakeTransport(error=RuntimeError(f"{secret} {sensitive_text}"))

    with caplog.at_level(logging.DEBUG):
        with pytest.raises(GroqAdapterError):
            GroqAdapter(GroqConfig(secret, "openai/gpt-oss-20b"), transport=transport).run(
                request(input_data={"message": sensitive_text})
            )

    assert secret not in caplog.text
    assert sensitive_text not in caplog.text