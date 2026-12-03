"""Testes Unitários para o Servidor MCP do Argos OSINT (JSON-RPC stdio).
"""
import json
import pytest
from backend.mcp_server import handle_tool_call, TOOLS_CATALOG


def test_mcp_tools_catalog_structure():
    """Valida que todas as ferramentas do catálogo MCP possuem schemas válidos."""
    assert len(TOOLS_CATALOG) >= 8
    names = [t["name"] for t in TOOLS_CATALOG]
    assert "argos_scan_footprint" in names
    assert "argos_dork_search" in names
    assert "argos_resolve_bio" in names
    assert "argos_inspect_domain" in names
    assert "argos_subdomain_enum" in names
    assert "argos_email_footprint" in names
    assert "argos_archive_lookup" in names
    assert "argos_generate_dossier" in names

    for tool in TOOLS_CATALOG:
        assert "name" in tool
        assert "description" in tool
        assert "inputSchema" in tool
        assert tool["inputSchema"]["type"] == "object"


@pytest.mark.asyncio
async def test_mcp_tool_call_dork():
    """Valida invocação direta da ferramenta de dork via MCP."""
    res = await handle_tool_call(
        "argos_dork_search",
        {"query": "TestTarget", "preset": "reputation", "max_results": 2},
    )
    assert res["query"] == "TestTarget"
    assert "reputation" in res["preset"]
    assert "results" in res


@pytest.mark.asyncio
async def test_mcp_tool_call_domain_inspect():
    """Valida invocação da ferramenta de inspeção de domínio via MCP."""
    res = await handle_tool_call(
        "argos_inspect_domain",
        {"domain": "example.com"},
    )
    assert res["domain"] == "example.com"
    assert "dns" in res
    assert "ssl_certificate" in res


@pytest.mark.asyncio
async def test_mcp_tool_call_email_footprint():
    """Valida checagem passiva de e-mail via MCP."""
    res = await handle_tool_call(
        "argos_email_footprint",
        {"email": "security@example.com"},
    )
    assert res["email"] == "security@example.com"
    assert "email_hash_md5" in res
    assert "all_results" in res


def test_mcp_v21_remote_tools_in_catalog():
    """Valida que as novas ferramentas conectadas ao servidor estão registradas no catálogo MCP."""
    names = {t["name"] for t in TOOLS_CATALOG}
    expected_remote = {
        "argos_list_cases",
        "argos_get_case",
        "argos_update_case_notes",
        "argos_consolidate_case_ai",
        "argos_export_case_report",
        "argos_instagram_scan",
        "argos_instagram_reports",
        "argos_instagram_ai_chat",
    }
    assert expected_remote.issubset(names)


@pytest.mark.asyncio
async def test_mcp_remote_tools_require_server_url(monkeypatch):
    """Sem ARGOS_SERVER_URL configurada, tools remotas devem retornar orientação clara sem quebrar."""
    monkeypatch.delenv("ARGOS_SERVER_URL", raising=False)
    res = await handle_tool_call("argos_list_cases", {"limit": 5})
    assert res["configured"] is False
    assert "ARGOS_SERVER_URL" in res["error"]


@pytest.mark.asyncio
async def test_mcp_remote_case_and_instagram_tools_mocked(monkeypatch):
    """Valida invocação das tools remotas v2.1 com mock de _remote_request."""
    from unittest.mock import AsyncMock, patch

    async def fake_remote(method, path, params=None, json_body=None, timeout=45.0):
        if path == "/api/mobile/cases":
            return [{"id": "case_1", "title": "Teste", "risk_level": "HIGH"}]
        if path == "/api/mobile/cases/case_1/consolidate":
            return {"case_id": "case_1", "ai_report": {"risk_level": "HIGH", "risk_score": 80}}
        if path == "/api/mobile/instagram/scan":
            return {"job_id": "job_1", "status": "queued"}
        if path == "/api/mobile/instagram/jobs/job_1":
            return {"job_id": "job_1", "status": "completed", "report_id": "anl_1", "summary": {"username": "alvo"}}
        if path == "/api/mobile/instagram/reports/anl_1/ai-chat":
            return {"report_id": "anl_1", "reply": "Resposta IA"}
        return {}

    with patch("backend.mcp_server._remote_request", side_effect=fake_remote), \
         patch("asyncio.sleep", new_callable=AsyncMock):
        cases_res = await handle_tool_call("argos_list_cases", {"limit": 10})
        assert cases_res["cases"][0]["id"] == "case_1"

        cons_res = await handle_tool_call("argos_consolidate_case_ai", {"case_id": "case_1"})
        assert cons_res["ai_report"]["risk_score"] == 80

        ig_res = await handle_tool_call("argos_instagram_scan", {"username": "@alvo", "max_posts": 10})
        assert ig_res["status"] == "completed"
        assert ig_res["report_id"] == "anl_1"

        chat_res = await handle_tool_call("argos_instagram_ai_chat", {"report_id": "anl_1", "message": "Resumo?"})
        assert chat_res["reply"] == "Resposta IA"

