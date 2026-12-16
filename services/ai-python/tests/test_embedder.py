import json
import math

import pytest

from app.config import settings
from app.services import embedder

URL = "https://emb.test/v1/embeddings"


@pytest.fixture(autouse=True)
def api_settings(monkeypatch):
    monkeypatch.setattr(settings, "embed_provider", "api")
    monkeypatch.setattr(settings, "embed_api_url", "https://emb.test/v1")
    monkeypatch.setattr(settings, "embed_api_key", "emb-key")
    monkeypatch.setattr(settings, "embed_model", "gemini-embedding-001")
    monkeypatch.setattr(settings, "embed_batch_size", 2)
    monkeypatch.setattr(embedder.time, "sleep", lambda s: None)


def _response(n, dims=768):
    return {"data": [{"index": i, "embedding": [float(i + 1)] * dims} for i in range(n)]}


def test_api_vectors_are_cut_to_384_normalized_and_empty_text_replaced(httpx_mock):
    httpx_mock.add_response(url=URL, json=_response(2))

    vectors = embedder.embed_texts(["hola", ""])

    assert len(vectors) == 2 and all(len(v) == embedder.DIMENSIONS for v in vectors)
    assert math.isclose(sum(x * x for x in vectors[0]), 1.0, rel_tol=1e-9)
    req = httpx_mock.get_request()
    assert req.headers["Authorization"] == "Bearer emb-key"
    assert json.loads(req.content) == {"model": "gemini-embedding-001", "input": ["hola", " "]}


def test_api_splits_in_batches(httpx_mock):
    httpx_mock.add_response(url=URL, json=_response(2))
    httpx_mock.add_response(url=URL, json=_response(1))

    vectors = embedder.embed_texts(["a", "b", "c"])

    assert len(vectors) == 3
    assert [json.loads(r.content)["input"] for r in httpx_mock.get_requests()] == [["a", "b"], ["c"]]


def test_api_retries_on_rate_limit(httpx_mock):
    httpx_mock.add_response(url=URL, status_code=429)
    httpx_mock.add_response(url=URL, json=_response(1))

    assert len(embedder.embed_texts(["a"])) == 1


def test_missing_key_fails(monkeypatch):
    monkeypatch.setattr(settings, "embed_api_key", "")
    with pytest.raises(RuntimeError):
        embedder.embed_texts(["a"])


def test_too_few_dimensions_fails(httpx_mock):
    httpx_mock.add_response(url=URL, json=_response(1, dims=100))
    with pytest.raises(RuntimeError):
        embedder.embed_texts(["a"])


def test_local_provider_uses_fastembed_model(monkeypatch):
    class FakeVector(list):
        def tolist(self):
            return list(self)

    class FakeModel:
        def embed(self, texts, batch_size):
            self.seen = list(texts)
            return (FakeVector([0.1] * embedder.DIMENSIONS) for _ in texts)

    fake = FakeModel()
    monkeypatch.setattr(settings, "embed_provider", "local")
    monkeypatch.setattr(embedder, "_local_model", lambda: fake)

    vectors = embedder.embed_texts(["hola", ""])

    assert len(vectors[0]) == embedder.DIMENSIONS and fake.seen == ["hola", " "]
