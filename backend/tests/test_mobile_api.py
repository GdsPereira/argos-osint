"""Testes de integração e projeção enxuta para os endpoints /api/mobile/*."""
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch
import pytest
from fastapi.testclient import TestClient

import jobs
import main


@pytest.fixture
def client(monkeypatch):
    monkeypatch.delenv("ARGOS_API_TOKEN", raising=False)
    return TestClient(main.app)


def test_mobile_auth_enforced_when_token_configured(monkeypatch):
    monkeypatch.setenv("ARGOS_API_TOKEN", "secret-test-token")
    c = TestClient(main.app)
    res_unauth = c.get("/api/mobile/cases")
    assert res_unauth.status_code == 401

    with patch("repository.list_osint_cases", new_callable=AsyncMock, return_value=[]):
        res_auth = c.get("/api/mobile/cases", headers={"Authorization": "Bearer secret-test-token"})
        assert res_auth.status_code == 200


SAMPLE_CASE_DATA = {
    "case_id": "case_abc123",
    "title": "Investigação Acme Corp",
    "query": "acme.com.br",
    "target": "acme.com.br",
    "entity_type": "domain",
    "sha256_hash": "deadbeef" * 8,
    "analyst_notes": "Nota inicial",
    "pivots_trail": ["acme.com.br"],
    "entity_graph": {
        "total_nodes": 12,
        "total_edges": 15,
        "nodes": [{"id": f"n{i}"} for i in range(12)],
        "edges": [{"source": "n0", "target": "n1"}],
    },
    "domain_intelligence": {
        "dns": {"A": ["1.2.3.4", "5.6.7.8"]},
        "http_security": {"security_grade": "B"},
    },
    "threat_intelligence": {
        "risk_level": "HIGH",
        "risk_score": 78,
        "breaches_found": 2,
        "stealers_found": 1,
        "breach_details": [{"name": "Leak2024", "date": "2024-05-01"}],
    },
    "findings": [
        {"title": "Exposição", "detail": "2 vazamentos encontrados"},
    ],
}


def test_mobile_list_cases_slim_and_filtered(client):
    sample_list = [
        {
            "id": "case_1",
            "title": "Acme Investigation",
            "root_query": "acme.com",
            "entity_type": "domain",
            "total_nodes": 5,
            "total_edges": 4,
            "risk_level": "HIGH",
            "has_ai_report": True,
            "updated_at": "2026-01-01T00:00:00Z",
        },
        {
            "id": "case_2",
            "title": "Other Target",
            "root_query": "other.org",
            "entity_type": "email",
            "total_nodes": 2,
            "total_edges": 1,
            "risk_level": "LOW",
            "has_ai_report": False,
            "updated_at": "2026-01-02T00:00:00Z",
        },
    ]
    with patch("repository.list_osint_cases", new_callable=AsyncMock, return_value=sample_list), \
         patch("mobile_routes._enrich_cases_metadata", new_callable=AsyncMock, return_value={}):
        res = client.get("/api/mobile/cases?q=acme&limit=10")
        assert res.status_code == 200
        data = res.json()
        assert len(data) == 1
        assert data[0]["id"] == "case_1"
        assert data[0]["nodes_count"] == 5
        assert data[0]["has_ai_report"] is True
        assert "case_data" not in data[0]


def test_mobile_get_case_detail_and_404(client):
    with patch("repository.get_osint_case_by_id", new_callable=AsyncMock, return_value=None):
        res_404 = client.get("/api/mobile/cases/missing_id")
        assert res_404.status_code == 404

    with patch("repository.get_osint_case_by_id", new_callable=AsyncMock, return_value=dict(SAMPLE_CASE_DATA)):
        res = client.get("/api/mobile/cases/case_abc123")
        assert res.status_code == 200
        data = res.json()
        assert data["id"] == "case_abc123"
        assert data["nodes_count"] == 12
        assert data["edges_count"] == 15
        assert len(data["top_findings"]) >= 1
        assert any("1.2.3.4" in x for x in data["iocs_summary"])
        assert "entity_graph" not in data


def test_mobile_patch_notes_and_delete_case(client):
    with patch("repository.get_osint_case_by_id", new_callable=AsyncMock, return_value=dict(SAMPLE_CASE_DATA)), \
         patch("repository.upsert_osint_case", new_callable=AsyncMock, return_value={"id": "case_abc123"}) as mock_upsert:
        res = client.patch(
            "/api/mobile/cases/case_abc123/notes",
            json={"analyst_notes": "Confirmado C2", "add_pivot": "1.2.3.4"},
        )
        assert res.status_code == 200
        data = res.json()
        assert data["analyst_notes"] == "Confirmado C2"
        assert "1.2.3.4" in data["pivots_trail"]
        mock_upsert.assert_awaited_once()

    with patch("repository.delete_osint_case", new_callable=AsyncMock, return_value=True):
        res_del = client.delete("/api/mobile/cases/case_abc123")
        assert res_del.status_code == 200
        assert res_del.json()["deleted"] is True


def test_mobile_consolidate_case_ai_and_fallback(client):
    llm_json = (
        '{"risk_level": "HIGH", "risk_score": 82, '
        '"executive_summary": "Alvo com exposição crítica em breaches e infostealer.", '
        '"key_findings": ["2 vazamentos", "1 infostealer"], '
        '"iocs": ["1.2.3.4", "acme.com.br"], '
        '"recommended_pivots": ["Investigar ASN de 1.2.3.4"], '
        '"confidence": "HIGH"}'
    )
    with patch("repository.get_osint_case_by_id", new_callable=AsyncMock, return_value=dict(SAMPLE_CASE_DATA)), \
         patch("repository.upsert_osint_case", new_callable=AsyncMock, return_value={"id": "case_abc123"}), \
         patch("ai_service._ensure_env", lambda: None), \
         patch("ai_service._resolve_provider_and_model", return_value=("gemini", "gemini-3.5-flash", "key", None)), \
         patch("ai_service._execute_llm", new_callable=AsyncMock, return_value=(llm_json, {"provider": "gemini", "model": "gemini-3.5-flash"})):
        res = client.post("/api/mobile/cases/case_abc123/consolidate")
        assert res.status_code == 200
        body = res.json()
        assert body["case_id"] == "case_abc123"
        rep = body["ai_report"]
        assert rep["risk_level"] == "HIGH"
        assert rep["risk_score"] == 82
        assert "1.2.3.4" in rep["iocs"]
        assert rep["confidence"] == "HIGH"

    # Fallback heurístico quando LLM não está disponível
    with patch("repository.get_osint_case_by_id", new_callable=AsyncMock, return_value=dict(SAMPLE_CASE_DATA)), \
         patch("repository.upsert_osint_case", new_callable=AsyncMock, return_value={"id": "case_abc123"}), \
         patch("ai_service._ensure_env", lambda: None), \
         patch("ai_service._execute_llm", new_callable=AsyncMock, side_effect=ValueError("Sem chave")):
        res_fb = client.post("/api/mobile/cases/case_abc123/consolidate")
        assert res_fb.status_code == 200
        rep_fb = res_fb.json()["ai_report"]
        assert rep_fb["risk_level"] in ("LOW", "MEDIUM", "HIGH", "CRITICAL")
        assert rep_fb["executive_summary"]


def test_mobile_export_case_md_and_html(client):
    case_with_ai = dict(SAMPLE_CASE_DATA)
    case_with_ai["mobile_ai_report"] = {
        "risk_level": "HIGH",
        "risk_score": 80,
        "executive_summary": "Resumo consolidado.",
        "key_findings": ["Achado A"],
        "iocs": ["1.2.3.4"],
        "recommended_pivots": ["Pivô B"],
    }
    with patch("repository.get_osint_case_by_id", new_callable=AsyncMock, return_value=case_with_ai):
        res_md = client.get("/api/mobile/cases/case_abc123/export?format=md")
        assert res_md.status_code == 200
        assert "text/markdown" in res_md.headers["content-type"]
        assert "Resumo consolidado." in res_md.text

        res_html = client.get("/api/mobile/cases/case_abc123/export?format=html")
        assert res_html.status_code == 200
        assert "text/html" in res_html.headers["content-type"]
        assert "acme.com.br" in res_html.text


def test_mobile_instagram_scan_polling_reports_and_ai_chat(client):
    with patch("main.analyze_async", new_callable=AsyncMock, return_value={"job_id": "job_ig_1", "status": "pending"}) as mock_async:
        res = client.post(
            "/api/mobile/instagram/scan",
            json={
                "username": "@target_ig",
                "max_posts": 15,
                "with_stories": True,
                "with_highlights": True,
                "with_tagged": True,
            },
        )
        assert res.status_code == 202
        data = res.json()
        assert data["job_id"] == "job_ig_1"
        assert data["username"] == "target_ig"
        called_req = mock_async.call_args[0][0]
        assert called_req.with_stories is True
        assert called_req.with_highlights is True
        assert called_req.with_tagged is True

    fake_analysis = {
        "id": "anl_999",
        "info": {
            "username": "target_ig",
            "nome_completo": "Target IG",
            "biografia": "Bio teste",
            "verificado": True,
            "conta_business": True,
            "categoria_business": "Technology",
            "link_externo": "https://target.example.com",
            "seguidores": 10000,
            "seguindo": 250,
            "posts": 120,
        },
        "summary": {
            "taxa_engajamento": 4.25,
            "media_curtidas": 400.0,
            "media_comentarios": 25.0,
            "posts_por_semana": 3.5,
            "melhor_dia": "Qua",
            "melhor_hora": 18,
        },
        "top_posts": [
            {
                "shortcode": f"SC{i}",
                "legenda": "X" * 220,
                "curtidas": 500 - i,
                "comentarios": 20,
                "tipo": "GraphVideo",
                "data": "2026-01-01T10:00:00Z",
                "local": "São Paulo",
            }
            for i in range(14)
        ],
        "hashtags": {"top": [{"item": "osint", "usos": 5}]},
        "mentions": [{"item": "parceiro", "usos": 2}],
        "locations": [{"item": "São Paulo", "usos": 4}],
        "extra": {
            "stories": [
                {"url": "https://cdn.example/s1.mp4", "video_url": "https://cdn.example/s1.mp4", "is_video": True, "link_sticker": "https://promo.example"}
            ],
            "highlights": [
                {"title": "Eventos", "url": "https://instagram.com/stories/highlights/1", "items": [{"id": 1}, {"id": 2}]}
            ],
            "tagged": [
                {"shortcode": "TG1", "legenda": "Marcado em evento", "curtidas": 99, "comentarios": 4}
            ],
        },
    }
    completed_job = SimpleNamespace(
        id="job_ig_1",
        status=jobs.JobStatus.COMPLETED,
        progress="Concluído",
        result=fake_analysis,
        error=None,
    )
    with patch.object(main.job_manager, "get_job", new_callable=AsyncMock, return_value=completed_job):
        res_job = client.get("/api/mobile/instagram/jobs/job_ig_1")
        assert res_job.status_code == 200
        jdata = res_job.json()
        assert jdata["status"] == "completed"
        assert jdata["report_id"] == "anl_999"
        sum_obj = jdata["summary"]
        assert sum_obj["is_verified"] is True
        assert sum_obj["external_url"] == "https://target.example.com"
        assert len(sum_obj["top_posts"]) == 12
        assert sum_obj["top_posts"][0]["url"].endswith("/SC0/")
        assert len(sum_obj["top_posts"][0]["caption"]) <= 180
        assert len(sum_obj["stories"]) == 1
        assert len(sum_obj["highlights"]) == 1
        assert sum_obj["highlights"][0]["items_count"] == 2
        assert len(sum_obj["tagged_posts"]) == 1
        assert "osint" in sum_obj["top_hashtags"]

    with patch("repository.list_analyses", new_callable=AsyncMock, return_value=[
        {"id": "anl_999", "username": "target_ig", "full_name": "Target IG", "followers": 10000, "engagement_rate": 4.25, "posts_count": 120}
    ]):
        res_list = client.get("/api/mobile/instagram/reports")
        assert res_list.status_code == 200
        assert res_list.json()[0]["id"] == "anl_999"

    with patch("repository.get_analysis_by_id", new_callable=AsyncMock, return_value=fake_analysis), \
         patch("repository.save_ai_report", new_callable=AsyncMock, return_value="rep_1"), \
         patch("ai_service.generate_diagnosis", new_callable=AsyncMock, return_value={
             "health_score": 88,
             "executive_summary": "Perfil orgânico consistente.",
             "quick_wins": ["Postar às 18h"],
             "swot": {"strengths": ["Reels"]},
             "meta": {"provider": "gemini", "model": "gemini-3.5-flash"},
         }):
        res_diag = client.post("/api/mobile/instagram/reports/anl_999/ai-diagnose")
        assert res_diag.status_code == 200
        assert res_diag.json()["health_score"] == 88

    with patch("repository.get_analysis_by_id", new_callable=AsyncMock, return_value=fake_analysis), \
         patch("ai_service.chat_with_profile", new_callable=AsyncMock, return_value={
             "reply": "O melhor horário observado é 18h.",
             "meta": {"provider": "gemini", "model": "gemini-3.5-flash"},
         }):
        res_chat = client.post(
            "/api/mobile/instagram/reports/anl_999/ai-chat",
            json={"message": "Qual o melhor horário?", "history": []},
        )
        assert res_chat.status_code == 200
        assert "18h" in res_chat.json()["reply"]


def test_mobile_case_graph_projection(client):
    big_case = {
        "case_id": "case_graph_1",
        "target": "acme.com.br",
        "entity_graph": {
            "total_nodes": 55,
            "total_edges": 70,
            "nodes": [
                {"id": f"n{i}", "label": f"Node {i}", "type": "breach" if i == 1 else "domain", "metadata": {"value": f"v{i}"}}
                for i in range(55)
            ],
            "edges": [
                {"source": "n0", "target": f"n{i}", "label": "links"}
                for i in range(1, 55)
            ],
        },
    }
    with patch("repository.get_osint_case_by_id", new_callable=AsyncMock, return_value=big_case):
        res = client.get("/api/mobile/cases/case_graph_1/graph")
        assert res.status_code == 200
        body = res.json()
        assert body["case_id"] == "case_graph_1"
        assert body["target"] == "acme.com.br"
        assert len(body["nodes"]) == 40
        # Arestas para nós além do índice 39 devem ser filtradas para integridade
        assert all(int(e["target"][1:]) < 40 for e in body["edges"])
        breach_node = next(n for n in body["nodes"] if n["id"] == "n1")
        assert breach_node["risk"] == "HIGH"


def test_mobile_multi_search_dispatch_job_runs_and_ai_audit(client):
    fake_job = SimpleNamespace(id="job_multi_1")
    with patch.object(main.job_manager, "create_job", new_callable=AsyncMock, return_value=fake_job), \
         patch("main._run_multi_search_background", new_callable=AsyncMock):
        res_post = client.post(
            "/api/mobile/multi-search",
            json={"query": "osint brasil", "search_mode": "topic", "platforms": ["youtube", "reddit"], "limit": 10},
        )
        assert res_post.status_code == 202
        assert res_post.json()["job_id"] == "job_multi_1"

    fake_run = {
        "db_id": "sr_123",
        "query": "osint brasil",
        "search_mode": "topic",
        "platforms_requested": ["youtube", "reddit"],
        "total_items": 2,
        "platform_summaries": {"youtube": {"count": 1}, "reddit": {"count": 1}},
        "posts": [
            {"platform": "youtube", "author_username": "canal1", "title": "Guia OSINT", "url": "https://yt.example/1", "views": 1200},
            {"platform": "reddit", "author_username": "user2", "content": "Discussão técnica", "url": "https://rd.example/2", "likes": 45, "comments_count": 8},
        ],
    }
    completed_job = SimpleNamespace(
        id="job_multi_1",
        status=jobs.JobStatus.COMPLETED,
        progress="Concluído",
        result=fake_run,
        error=None,
    )
    with patch.object(main.job_manager, "get_job", new_callable=AsyncMock, return_value=completed_job):
        res_job = client.get("/api/mobile/multi-search/jobs/job_multi_1")
        assert res_job.status_code == 200
        jdata = res_job.json()
        assert jdata["status"] == "completed"
        assert jdata["summary"]["search_id"] == "sr_123"
        assert jdata["summary"]["platform_counts"]["youtube"] == 1
        assert len(jdata["summary"]["top_items"]) == 2

    with patch("repository.list_search_runs", new_callable=AsyncMock, return_value=[
        {"id": "sr_123", "query": "osint brasil", "search_mode": "topic", "platforms": ["youtube", "reddit"], "total_items": 2, "created_at": "2026-12-03T12:00:00Z"}
    ]):
        res_runs = client.get("/api/mobile/multi-search/runs?limit=15")
        assert res_runs.status_code == 200
        assert res_runs.json()["items"][0]["id"] == "sr_123"

    with patch("repository.get_search_run_by_id", new_callable=AsyncMock, return_value=fake_run):
        res_detail = client.get("/api/mobile/multi-search/runs/sr_123")
        assert res_detail.status_code == 200
        assert res_detail.json()["query"] == "osint brasil"

    with patch("repository.get_search_run_by_id", new_callable=AsyncMock, return_value=fake_run), \
         patch("repository.save_omnichannel_report", new_callable=AsyncMock, return_value="omni_1"), \
         patch("ai_service.generate_omnichannel_audit", new_callable=AsyncMock, return_value={
             "report": {
                 "executive_summary": "Forte tração em vídeo e comunidade técnica.",
                 "strategic_recommendations": ["Expandir para TikTok"],
                 "content_repurpose_ideas": [{"source_platform": "reddit", "target_platform": "youtube", "concept": "Shorts FAQ"}],
             },
             "meta": {"provider": "gemini", "model": "gemini-3.5-flash"},
         }):
        res_audit = client.post("/api/mobile/multi-search/runs/sr_123/ai-audit")
        assert res_audit.status_code == 200
        adata = res_audit.json()
        assert adata["search_id"] == "sr_123"
        assert "tração" in adata["executive_summary"]
        assert "Expandir para TikTok" in adata["key_insights"]
        assert len(adata["content_ideas"]) == 1
