"""Embeddings de 384 dimensiones para los fragmentos de mails (columna vector(384) en Postgres).

Por defecto usa una API compatible con OpenAI (Gemini, gratis) y no carga ningún modelo en
memoria: así el servicio entra en los 512 MB del plan gratuito de Render.
Con EMBED_PROVIDER=local vuelve al modelo fastembed/ONNX (~500 MB de RAM), solo para correrlo
en una máquina con memoria de sobra (instalar requirements-local.txt).
"""
import logging
import math
import time
from functools import lru_cache

import httpx

from app.config import settings

log = logging.getLogger(__name__)

LOCAL_MODEL = "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2"
DIMENSIONS = 384
_RETRIES = 4


def embed_texts(texts: list[str]) -> list[list[float]]:
    # Texto vacío se reemplaza por un espacio para no desalinear los vectores.
    clean = [t or " " for t in texts]
    if settings.embed_provider == "local":
        return _embed_local(clean)
    vectors: list[list[float]] = []
    size = max(1, settings.embed_batch_size)
    for start in range(0, len(clean), size):
        vectors.extend(_embed_api(clean[start:start + size]))
    return vectors


def _embed_api(texts: list[str]) -> list[list[float]]:
    if not settings.embed_api_key:
        raise RuntimeError("EMBED_API_KEY no configurada")
    url = settings.embed_api_url.rstrip("/") + "/embeddings"
    headers = {"Authorization": f"Bearer {settings.embed_api_key}"}
    body = {"model": settings.embed_model, "input": texts}
    for attempt in range(_RETRIES):
        resp = _client().post(url, json=body, headers=headers)
        # 429/5xx: la capa gratuita limita peticiones por minuto; se reintenta con espera creciente.
        if resp.status_code == 429 or resp.status_code >= 500:
            if attempt < _RETRIES - 1:
                wait = 2 ** attempt * 2
                log.warning("API de embeddings respondió %s, reintento en %ss", resp.status_code, wait)
                time.sleep(wait)
                continue
        resp.raise_for_status()
        data = sorted(resp.json()["data"], key=lambda d: d.get("index", 0))
        if len(data) != len(texts):
            raise RuntimeError(f"La API devolvió {len(data)} vectores para {len(texts)} textos")
        return [_fit(d["embedding"]) for d in data]
    raise RuntimeError("API de embeddings no disponible")


def _fit(vector: list[float]) -> list[float]:
    """Recorta a 384 dimensiones y renormaliza.

    gemini-embedding-001 (como los modelos de OpenAI y Jina) usa Matryoshka: las primeras N
    dimensiones son un embedding válido, pero hay que volver a normalizarlo para la distancia coseno.
    """
    if len(vector) < DIMENSIONS:
        raise RuntimeError(f"El modelo devolvió {len(vector)} dimensiones, se necesitan {DIMENSIONS}")
    cut = vector[:DIMENSIONS]
    norm = math.sqrt(sum(x * x for x in cut)) or 1.0
    return [x / norm for x in cut]


@lru_cache(maxsize=1)
def _client() -> httpx.Client:
    return httpx.Client(timeout=30.0)


@lru_cache(maxsize=1)
def _local_model():
    # Import perezoso: fastembed no está en requirements.txt (ver requirements-local.txt).
    from fastembed import TextEmbedding

    return TextEmbedding(model_name=LOCAL_MODEL)


def _embed_local(texts: list[str]) -> list[list[float]]:
    return [v.tolist() for v in _local_model().embed(texts, batch_size=32)]
