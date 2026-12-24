import pytest

from llm_config import load_groq_config


def test_loads_groq_configuration_without_exposing_api_key(monkeypatch):
    secret = "fake-groq-api-key-for-test"
    monkeypatch.setenv("SHS_LLM_API_KEY", secret)
    monkeypatch.setenv("SHS_LLM_MODEL", "openai/gpt-oss-20b")
    config = load_groq_config()

    assert config.api_key == secret
    assert config.model == "openai/gpt-oss-20b"
    assert secret not in repr(config)


def test_missing_api_key_raises_a_safe_configuration_error():
    with pytest.raises(RuntimeError, match="SHS_LLM_API_KEY is required") as error:
        load_groq_config({"SHS_LLM_MODEL": "openai/gpt-oss-20b"})

    assert "fake-groq-api-key-for-test" not in str(error.value)


def test_missing_model_raises_a_safe_configuration_error():
    with pytest.raises(RuntimeError, match="SHS_LLM_MODEL is required"):
        load_groq_config({"SHS_LLM_API_KEY": "fake-groq-api-key-for-test"})