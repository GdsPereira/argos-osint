"""Testes unitários para os conectores Apify multi-plataforma (Google Dorks, Maps e Facebook) + Cache TTL."""
from unittest.mock import AsyncMock, patch
import pytest
from fastapi.testclient import TestClient

import main
from collectors import apify_hub


@pytest.fixture(autouse=True)
def reset_apify_cache(monkeypatch):
    apify_hub.clear_cache()
    monkeypatch.delenv("ARGOS_API_TOKEN", raising=False)
    yield
    apify_hub.clear_cache()


def test_google_dork_apify_and_ttl_cache():
    sample_pages = [
        {
            "organicResults": [
                {"title": "Relatório Público", "url": "https://acme.com.br/relatorio.pdf", "description": "Documento corporativo"},
            ]
        }
    ]
    with patch("collectors.apify_hub._call_actor_dataset", new_callable=AsyncMock, return_value=sample_pages) as mock_call:
        import asyncio

        first = asyncio.run(apify_hub.run_google_dork_apify('site:acme.com.br filetype:pdf', max_results=10))
        second = asyncio.run(apify_hub.run_google_dork_apify('site:acme.com.br filetype:pdf', max_results=10))

        assert len(first) == 1
        assert first[0]["source_engine"] == "apify_google_serp"
        assert second == first
        # Segunda chamada deve vir do cache TTL (apenas 1 chamada ao Actor Apify)
        mock_call.assert_awaited_once()


def test_maps_intel_and_facebook_intel_endpoints():
    client = TestClient(main.app)

    fake_maps = [
        {
            "title": "Acme Tecnologia Ltda",
            "categoryName": "Empresa de software",
            "address": "Av. Paulista, 1000 - São Paulo, SP",
            "city": "São Paulo",
            "phone": "+55 11 3000-0000",
            "website": "https://acme.com.br",
            "totalScore": 4.8,
            "reviewsCount": 42,
            "location": {"lat": -23.5614, "lng": -46.6559},
            "url": "https://maps.google.com/?cid=123",
        }
    ]
    with patch("collectors.apify_hub._call_actor_dataset", new_callable=AsyncMock, return_value=fake_maps):
        res = client.post("/api/argos/maps-intel", json={"query": "Acme Tecnologia", "location": "São Paulo", "max_results": 5})
        assert res.status_code == 200
        body = res.json()
        assert body["total_found"] == 1
        assert body["places"][0]["name"] == "Acme Tecnologia Ltda"
        assert body["places"][0]["phone"] == "+55 11 3000-0000"

    fake_fb = [
        {
            "title": "Acme Brasil",
            "pageUrl": "https://www.facebook.com/acmebrasil",
            "categories": ["Tecnologia", "Consultoria"],
            "followers": 12500,
            "likes": 11900,
            "phone": "+55 11 3000-0000",
            "email": "contato@acme.com.br",
            "website": "https://acme.com.br",
            "verified": True,
        }
    ]
    with patch("collectors.apify_hub._call_actor_dataset", new_callable=AsyncMock, return_value=fake_fb):
        res_fb = client.post("/api/argos/facebook-intel", json={"target": "@acmebrasil"})
        assert res_fb.status_code == 200
        body_fb = res_fb.json()
        assert body_fb["total_found"] == 1
        assert body_fb["pages"][0]["followers"] == 12500
        assert body_fb["pages"][0]["email"] == "contato@acme.com.br"
