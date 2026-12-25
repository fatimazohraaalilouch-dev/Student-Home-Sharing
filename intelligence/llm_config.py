import os
from collections.abc import Mapping
from dataclasses import dataclass, field


@dataclass(frozen=True)
class GroqConfig:
    api_key: str = field(repr=False)
    model: str


def load_groq_config(environ: Mapping[str, str] | None = None) -> GroqConfig:
    values = os.environ if environ is None else environ
    api_key = values.get("SHS_LLM_API_KEY", "").strip()
    model = values.get("SHS_LLM_MODEL", "").strip()

    if not api_key:
        raise RuntimeError("SHS_LLM_API_KEY is required for Groq configuration")
    if not model:
        raise RuntimeError("SHS_LLM_MODEL is required for Groq configuration")

    return GroqConfig(api_key=api_key, model=model)