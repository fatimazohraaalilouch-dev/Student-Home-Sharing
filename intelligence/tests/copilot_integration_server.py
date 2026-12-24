import argparse
import json
import sys
from pathlib import Path
import urllib.request

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import main
from groq_adapter import GROQ_CHAT_COMPLETIONS_URL, GroqAdapter
from llm_config import GroqConfig


state = {"calls": [], "realTransportAttempts": 0}


def reject_real_transport(*args, **kwargs):
    state["realTransportAttempts"] += 1
    raise AssertionError("Real Groq HTTP transport is disabled in this integration test")


urllib.request.urlopen = reject_real_transport


class FakeProviderTransport:
    def __call__(self, url, headers, body, timeout, max_response_bytes):
        if url != GROQ_CHAT_COMPLETIONS_URL:
            raise AssertionError("Unexpected provider URL")

        request = json.loads(body)
        context = json.loads(request["messages"][-1]["content"])
        operation = context["operation"]
        message = context["input"].get("message", "")
        tool_results = context["toolResults"]
        state["calls"].append({
            "operation": operation,
            "toolResults": tool_results,
            "toolChoice": request["tool_choice"],
        })

        if message == "fake-integration:unknown" or (
                message.startswith("fake-integration:unknown-third:") and request["tool_choice"] == "none"):
            tool_calls = [{
                "id": "fake-provider-unknown-call",
                "type": "function",
                "function": {"name": "unapproved_private_tool", "arguments": "{}"},
            }]
            return _provider_tool_calls(tool_calls)

        if message.startswith("fake-integration:unknown-third:"):
            listing_id = message.removeprefix("fake-integration:unknown-third:")
            tool_calls = [{
                "id": "fake-provider-listing-call",
                "type": "function",
                "function": {
                    "name": "get_listing",
                    "arguments": json.dumps({"listingId": listing_id}),
                },
            }]
            return _provider_tool_calls(tool_calls)

        if message.startswith("fake-integration:cycle:"):
            if not tool_results:
                listing_id = message.removeprefix("fake-integration:cycle:")
                tool_calls = [{
                    "id": "fake-provider-listing-call",
                    "type": "function",
                    "function": {
                        "name": "get_listing",
                        "arguments": json.dumps({"listingId": listing_id}),
                    },
                }]
                return _provider_tool_calls(tool_calls)
            if len(tool_results) != 1 or "result" not in tool_results[0]:
                raise AssertionError("Spring did not return the tool result to the next turn")
            return _provider_final({"text": "Cycle fictif termine", "certainty": "LOW"})

        if message == "fake-integration:error:authentication":
            return 401, b'{"error":"private provider detail"}', "application/json"
        if message == "fake-integration:error:rate_limit":
            return 429, b'{"error":"private provider detail"}', "application/json"
        if message == "fake-integration:error:provider_http_error":
            return 500, b'{"error":"private provider detail"}', "application/json"
        if message == "fake-integration:error:invalid_response":
            return 200, b"not-json", "application/json"

        return _provider_final({"text": "Réponse finale fictive", "certainty": "MEDIUM"})


def _provider_final(result):
    response = {
        "choices": [{
            "finish_reason": "stop",
            "message": {
                "role": "assistant",
                "content": json.dumps(result, ensure_ascii=False),
            },
        }],
    }
    return 200, json.dumps(response).encode(), "application/json"


def _provider_tool_calls(tool_calls):
    response = {
        "choices": [{
            "finish_reason": "tool_calls",
            "message": {"role": "assistant", "content": None, "tool_calls": tool_calls},
        }],
    }
    return 200, json.dumps(response).encode(), "application/json"


def fake_adapter():
    return GroqAdapter(
        GroqConfig("integration-test-only-key", "openai/gpt-oss-20b"),
        transport=FakeProviderTransport(),
    )


def reset_state():
    state["calls"].clear()
    state["realTransportAttempts"] = 0
    return state


main.create_groq_adapter = fake_adapter
main.app.add_api_route("/__test/state", lambda: state, methods=["GET"])
main.app.add_api_route("/__test/reset", reset_state, methods=["POST"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, required=True)
    arguments = parser.parse_args()
    import uvicorn

    uvicorn.run(main.app, host="127.0.0.1", port=arguments.port, log_level="warning")