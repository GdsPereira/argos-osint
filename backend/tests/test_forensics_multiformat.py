"""Suíte de Testes Automatizados — Argos OSINT v2.0 Multi-Format & Forensics Engine.

Valida:
- Classificação automática de 17 formatos de entidades (JWT, CVE, Cripto, Hashes, ASN/CIDR, IPv4/IPv6, MAC, GPS, CEP, etc.)
- Proteção SSRF endurecida (cloud metadata, .local/.internal, IPv6 loopback)
- Decodificadores técnicos offline (CPF dígito verificador/região fiscal, JWT, MAC OUI/randomization)
- Extrator universal de IOCs em texto/logs/EML bruto
- Forense de arquivos em memória (PNG, Disfarce de extensão PDF->JPG, DOCX com macro/links, EML com spoofing/hops, SQLite, HAR)
- Endpoints FastAPI (/api/argos/forensics/file, /bulk, /export/report, /capabilities, /omni-search/async)
- Servidor MCP v2.0
"""
from __future__ import annotations

import base64
import io
import json
import sqlite3
import tempfile
import zipfile
from unittest.mock import AsyncMock, patch

import pytest
from fastapi.testclient import TestClient
from PIL import Image

from main import app
from collectors.osint_collector import OsintCollector, is_safe_url
from collectors.entity_intel import (
    decode_jwt_token,
    lookup_asn_or_cidr,
    lookup_mac_address,
    validate_cnpj_digits,
    validate_cpf,
)
from collectors.forensics_engine import (
    analyze_bulk_text,
    analyze_uploaded_file,
    extract_iocs_from_text,
)
from mcp_server import TOOLS_CATALOG, handle_tool_call


@pytest.fixture
def client():
    return TestClient(app)


def _make_sample_jwt(payload: dict, alg: str = "none") -> str:
    h = base64.urlsafe_b64encode(json.dumps({"alg": alg, "typ": "JWT"}).encode()).decode().rstrip("=")
    p = base64.urlsafe_b64encode(json.dumps(payload).encode()).decode().rstrip("=")
    return f"{h}.{p}.sig"


def test_classify_all_17_entity_formats():
    """Garante classificação precisa de todos os 17 formatos de entidades OSINT."""
    jwt_tok = _make_sample_jwt({"sub": "user1", "email": "ops@argos.org", "exp": 1700000000})
    cases = [
        (jwt_tok, "jwt"),
        ("analista@empresa.com.br", "email"),
        ("CVE-2024-3094", "cve"),
        ("0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045", "crypto"),
        ("bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh", "crypto"),
        ("TNPeeaaFB7K9cmo4uQpcU32zGK8G1NYqeL", "crypto"),
        ("275a021bbfb6489e54d471899f7db9d1663fc695ec2fe2a2c4538aabf651fd0f", "hash"),
        ("44d88612fea8a8f36de82e1278abb02f", "hash"),
        ("AS15169", "asn"),
        ("8.8.8.0/24", "cidr"),
        ("B8:27:EB:12:34:56", "mac"),
        ("-23.5505, -46.6333", "coordinates"),
        ("01310-100", "cep"),
        ("8.8.8.8", "ip"),
        ("2001:4860:4860::8888", "ip"),
        ("00.000.000/0001-91", "cnpj"),
        ("529.982.247-25", "cpf"),
        ("https://linktr.ee/exemplo", "url"),
        ("+55 11 99999-8888", "phone"),
        ("petrobras.com.br", "domain"),
        ("@torvalds", "username"),
        ("Maria Silva Sauro", "entity"),
    ]
    for raw, expected in cases:
        res = OsintCollector.classify_input(raw)
        assert res["entity_type"] == expected, f"Esperado '{expected}' para '{raw}', obtido '{res['entity_type']}'"


def test_strict_ssrf_blocks_metadata_and_internal_hosts():
    """Valida endurecimento SSRF contra cloud metadata, domínios internos e IPv6 loopback."""
    assert is_safe_url("https://example.com/path") is True
    assert is_safe_url("http://169.254.169.254/latest/meta-data/") is False
    assert is_safe_url("http://metadata.google.internal/computeMetadata/v1/") is False
    assert is_safe_url("http://service.internal/api") is False
    assert is_safe_url("http://printer.local/") is False
    assert is_safe_url("http://[::1]:8000/") is False


def test_offline_decoders_cpf_cnpj_jwt_mac():
    """Valida CPF/CNPJ matemático, JWT offline e MAC OUI/randomization."""
    cpf_ok = validate_cpf("529.982.247-25")
    assert cpf_ok["valid"] is True
    assert cpf_ok["fiscal_region_digit"] == "7"
    assert "Rio de Janeiro" in cpf_ok["fiscal_region"]

    cpf_bad = validate_cpf("111.111.111-11")
    assert cpf_bad["valid"] is False

    assert validate_cnpj_digits("00.000.000/0001-91") is True
    assert validate_cnpj_digits("00.000.000/0001-00") is False

    jwt_res = decode_jwt_token(_make_sample_jwt({"sub": "admin", "email": "ceo@alvo.com", "role": "admin", "exp": 1600000000}, alg="none"))
    assert jwt_res["status"] == "success"
    assert jwt_res["is_expired"] is True
    assert any("none" in w.lower() for w in jwt_res["security_warnings"])
    assert "ceo@alvo.com" in jwt_res["extracted_pivots"]


@pytest.mark.asyncio
async def test_mac_and_cidr_decoders():
    """Valida decodificador MAC (OUI + randomizado) e cálculo de sub-rede CIDR."""
    mac_pi = await lookup_mac_address("B8:27:EB:AA:BB:CC")
    assert mac_pi["status"] == "success"
    assert "Raspberry Pi" in mac_pi["vendor"]
    assert mac_pi["is_randomized_likely"] is False

    mac_rand = await lookup_mac_address("02:11:22:33:44:55")
    assert mac_rand["is_randomized_likely"] is True

    with patch("httpx.AsyncClient.get", side_effect=Exception("offline")):
        cidr = await lookup_asn_or_cidr("192.0.2.0/24")
        assert cidr["status"] == "success"
        assert cidr["kind"] == "cidr"
        assert cidr["total_addresses"] == 256
        assert cidr["network_address"] == "192.0.2.0"


def test_universal_ioc_extractor():
    """Valida extração e classificação simultânea de IOCs de texto misto."""
    text = """
    Incident report: contact ops@target.com.br or visit https://evil.example.org/login
    IPs: 8.8.8.8, 2001:4860:4860::8888 | ASN: AS15169 | MAC: B8:27:EB:01:02:03
    CNPJ: 00.000.000/0001-91 | CPF válido: 529.982.247-25 | Tel: +55 11 98765-4321
    ETH: 0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045
    CVE: CVE-2024-3094 | Coords: -23.5505, -46.6333
    SHA256: 275a021bbfb6489e54d471899f7db9d1663fc695ec2fe2a2c4538aabf651fd0f
    """
    res = extract_iocs_from_text(text)
    by_type = res["by_type"]
    assert "ops@target.com.br" in by_type["emails"]
    assert "8.8.8.8" in by_type["ipv4"]
    assert "CVE-2024-3094" in by_type["cves"]
    assert "00.000.000/0001-91" in by_type["cnpjs"]
    assert "529.982.247-25" in by_type["cpfs"]
    assert "0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045" in by_type["crypto_eth"]
    assert "AS15169" in by_type["asns"]
    assert "-23.5505, -46.6333" in by_type["coordinates"]
    assert res["total_entities"] >= 10


@pytest.mark.asyncio
async def test_file_forensics_image_docx_eml_and_extension_mismatch():
    """Valida forense completa de imagem PNG, disfarce PDF->JPG, DOCX com macro e EML com spoofing."""
    # 1. Imagem PNG em memória
    img_buf = io.BytesIO()
    Image.new("RGB", (64, 48), color=(20, 120, 220)).save(img_buf, format="PNG")
    res_img = await analyze_uploaded_file(img_buf.getvalue(), "evidencia.png", check_hash_threat_intel=False)
    assert res_img["file_forensics"]["magic"]["mime"] == "image/png"
    assert res_img["file_forensics"]["magic"]["mismatch"] is False
    assert res_img["file_forensics"]["details"]["width"] == 64
    assert res_img["file_forensics"]["details"]["perceptual_dhash"] is not None

    # 2. Disfarce de extensão (PDF renomeado para .jpg)
    fake_jpg = b"%PDF-1.4\n1 0 obj << /OpenAction << /S /JavaScript /JS (app.alert(1)) >> >>\n%%EOF"
    res_poly = await analyze_uploaded_file(fake_jpg, "foto_comprovante.jpg", check_hash_threat_intel=False)
    assert res_poly["file_forensics"]["magic"]["mismatch"] is True
    assert res_poly["file_forensics"]["risk_level"] in ("HIGH", "CRITICAL")
    assert any("DISFARCE" in w for w in res_poly["file_forensics"]["warnings"])
    assert any("JavaScript" in w for w in res_poly["file_forensics"]["warnings"])

    # 3. DOCX com autor, macro VBA e IOC no texto
    docx_buf = io.BytesIO()
    with zipfile.ZipFile(docx_buf, "w") as zf:
        zf.writestr(
            "word/document.xml",
            "<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p>Contato suspeito@evil.org IP 8.8.8.8</w:p></w:body></w:document>",
        )
        zf.writestr(
            "docProps/core.xml",
            "<cp:coreProperties xmlns:cp='http://schemas.openxmlformats.org/package/2006/metadata/core-properties' xmlns:dc='http://purl.org/dc/elements/1.1/'><dc:creator>Joao Forense</dc:creator></cp:coreProperties>",
        )
        zf.writestr("word/vbaProject.bin", b"FAKE_MACRO_BINARY")
    res_docx = await analyze_uploaded_file(docx_buf.getvalue(), "contrato.docx", check_hash_threat_intel=False)
    assert res_docx["file_forensics"]["details"]["format"] == "DOCX"
    assert res_docx["file_forensics"]["details"]["has_macros"] is True
    assert res_docx["file_forensics"]["details"]["metadata"]["creator"] == "Joao Forense"
    assert "suspeito@evil.org" in res_docx["file_forensics"]["iocs"]["by_type"]["emails"]
    assert res_docx["entity_graph"]["total_nodes"] >= 3

    # 4. EML com spoofing From vs Return-Path e hops Received
    eml_raw = (
        b"Return-Path: <bounce@attacker.xyz>\r\n"
        b"From: Diretoria <ceo@banco-oficial.com.br>\r\n"
        b"Reply-To: coleta@phish-drop.net\r\n"
        b"Authentication-Results: mx.alvo.com; spf=fail; dmarc=fail\r\n"
        b"Received: from smtp.attacker.xyz ([185.220.101.1]) by mx.alvo.com\r\n"
        b"Subject: Pagamento Urgente\r\n\r\n"
        b"Clique em https://phish-drop.net/boleto\r\n"
    )
    res_eml = await analyze_uploaded_file(eml_raw, "phishing.eml", check_hash_threat_intel=False)
    assert res_eml["file_forensics"]["details"]["kind"] == "email"
    assert res_eml["file_forensics"]["details"]["auth_status"]["spf"] == "fail"
    assert res_eml["file_forensics"]["details"]["total_hops"] == 1
    assert any("SPOOFING" in w for w in res_eml["file_forensics"]["warnings"])
    assert "185.220.101.1" in res_eml["file_forensics"]["iocs"]["by_type"]["ipv4"]


def test_api_forensics_bulk_capabilities_and_reports(client):
    """Testa os novos endpoints HTTP de forense, lote, capacidades e exportação HTML/Markdown."""
    # 1. Capabilities
    cap_resp = client.get("/api/argos/capabilities")
    assert cap_resp.status_code == 200
    cap_data = cap_resp.json()
    assert cap_data["version"] in ("2.0.0", "2.1.0")
    assert "byok_keys" in cap_data
    assert "crypto" in cap_data["entity_formats_supported"]
    assert cap_data["engines"]["dnspython_full_dns"] is True
    assert cap_data["engines"]["pillow_image_exif"] is True
    assert cap_data["engines"]["pypdf_document_forensics"] is True

    # 2. Bulk IOC extraction
    bulk_resp = client.post(
        "/api/argos/forensics/bulk",
        json={
            "raw_text": "Alerta: CVE-2024-3094 vindo de 8.8.8.8 carteira 0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045",
            "source_label": "Log Teste",
            "auto_save": False,
        },
    )
    assert bulk_resp.status_code == 200
    bulk_data = bulk_resp.json()
    assert bulk_data["entity_type"] == "bulk"
    assert bulk_data["bulk_intelligence"]["iocs"]["total_entities"] >= 3
    assert bulk_data["entity_graph"]["total_nodes"] >= 4

    # 3. File upload endpoint
    img_buf = io.BytesIO()
    Image.new("RGB", (32, 32), color=(255, 0, 0)).save(img_buf, format="PNG")
    file_resp = client.post(
        "/api/argos/forensics/file",
        files={"file": ("sample.png", img_buf.getvalue(), "image/png")},
        data={"check_hash_intel": "false", "auto_save": "false"},
    )
    assert file_resp.status_code == 200
    fdata = file_resp.json()
    assert fdata["entity_type"] == "file"
    assert fdata["file_forensics"]["filename"] == "sample.png"

    # 4. Report Export (HTML & Markdown) com escape contra XSS
    xss_dossier = {
        "target": "<script>alert(1)</script>",
        "entity_label": "Teste",
        "sha256_hash": "abc123",
        "transforms_executed": ["Teste"],
        "entity_graph": {"total_nodes": 1, "total_edges": 0},
    }
    html_resp = client.post("/api/argos/export/report", json={"dossier": xss_dossier, "format": "html"})
    assert html_resp.status_code == 200
    assert "<script>alert(1)</script>" not in html_resp.text
    assert "&lt;script&gt;alert(1)&lt;/script&gt;" in html_resp.text

    md_resp = client.post("/api/argos/export/report", json={"dossier": xss_dossier, "format": "markdown"})
    assert md_resp.status_code == 200
    assert "# Dossiê de Inteligência OSINT" in md_resp.text


@pytest.mark.asyncio
async def test_mcp_server_v2_new_tools():
    """Valida que o servidor MCP v2.0 expõe e executa as novas ferramentas forenses."""
    tool_names = {t["name"] for t in TOOLS_CATALOG}
    for expected in ("argos_omni_investigate", "argos_crypto_lookup", "argos_hash_intel", "argos_cve_intel", "argos_extract_iocs", "argos_analyze_file"):
        assert expected in tool_names

    bulk_mcp = await handle_tool_call("argos_extract_iocs", {"raw_text": "IP 8.8.8.8 CVE-2024-3094", "source_label": "MCP"})
    assert bulk_mcp["entity_type"] == "bulk"
    assert "CVE-2024-3094" in bulk_mcp["bulk_intelligence"]["iocs"]["by_type"]["cves"]


@pytest.mark.asyncio
async def test_deep_data_breach_and_kanonymity_password(monkeypatch):
    """Testa auditoria profunda multi-fonte de Data Breaches (com mascaramento OWASP) e HIBP k-Anonymity."""
    import hashlib
    import httpx
    from collectors.entity_intel import (
        _mask_secret,
        build_breach_verification_portals,
        check_pwned_password_kanonymity,
        lookup_data_breaches_deep,
    )

    # 1. Mascaramento de credenciais nunca deve vazar senha em texto claro
    masked = _mask_secret("SuperSecret2026!")
    assert "SuperSecret2026!" not in masked
    assert masked.startswith("Su") and masked.endswith("!") and "*" in masked

    # 2. Portais de verificação pré-preenchidos
    portals = build_breach_verification_portals("analista@empresa.com.br", "email")
    assert len(portals) >= 6
    assert any("haveibeenpwned.com" in p["url"] for p in portals)
    assert any("intelx.io" in p["url"] for p in portals)

    # 3. Mock das APIs externas para lookup_data_breaches_deep e check_pwned_password_kanonymity
    target_pwd = "hunter2"
    sha1_full = hashlib.sha1(target_pwd.encode("utf-8")).hexdigest().upper()
    prefix_expected, suffix_expected = sha1_full[:5], sha1_full[5:]
    sent_urls: list[str] = []

    class DummyResp:
        def __init__(self, status_code: int, json_data=None, text_data: str = ""):
            self.status_code = status_code
            self._json = json_data or {}
            self.text = text_data

        def json(self):
            return self._json

    async def fake_get(self, url: str, *args, **kwargs):
        sent_urls.append(str(url))
        u = str(url)
        if "breach-analytics" in u:
            return DummyResp(200, {
                "ExposedBreaches": {
                    "breaches_details": [
                        {
                            "breach": "Dropbox",
                            "domain": "dropbox.com",
                            "industry": "Cloud Storage",
                            "xposed_date": "2012",
                            "xposed_records": 68648009,
                            "xposed_data": "Email addresses;Passwords",
                            "password_risk": "hardtocrack",
                            "details": "Exposição de hashes de clientes.",
                        }
                    ]
                }
            })
        if "leakcheck.io" in u:
            return DummyResp(200, {
                "success": True,
                "found": 2,
                "fields": ["email", "password", "phone"],
                "sources": [{"name": "LinkedIn", "date": "2021-06"}],
            })
        if "cavalier.hudsonrock.com/api/json/v2/osint-tools/search-by-domain" in u:
            return DummyResp(200, {
                "total": 633,
                "employees": 142,
                "users": 491,
                "third_parties": 38,
                "last_employee_compromised": "2026-10-14T08:12:00.000Z",
                "employeePasswords": {"too_weak": {"perc": 12.4}, "weak": {"perc": 18.6}},
                "stealerFamilies": {"RedLine": 210, "Lumma": 165, "Raccoon": 90, "total": 465},
                "data": {
                    "employees_urls": [{"url": "https://sso.empresa.com.br/adfs/ls", "occurrence": 48, "type": "Employee"}],
                    "clients_urls": [{"url": "https://portal.empresa.com.br/login", "occurrence": 112, "type": "Client"}],
                },
                "thirdPartyDomains": [{"domain": "microsoftonline.com", "occurrence": 29}],
            })
        if "hudsonrock.com" in u:
            return DummyResp(200, {
                "stealers": [
                    {
                        "computer_name": "DESKTOP-CORP01",
                        "operating_system": "Windows 11 Pro",
                        "date_compromised": "2025-02-14T10:00:00Z",
                        "malware_path": "C:\\Temp\\lumma.exe",
                        "ip": "200.160.2.3",
                        "total_corporate_services": 4,
                        "total_user_services": 18,
                    }
                ]
            })
        if "proxynova.com/combiters" in u:
            return DummyResp(200, {
                "count": 1,
                "lines": ["analista@empresa.com.br:SenhaUltraSecreta99"],
            })
        if "api.pwnedpasswords.com/range/" in u:
            return DummyResp(200, text_data=f"00000000000000000000000000000000000:2\r\n{suffix_expected}:48210\r\n")
        return DummyResp(404)

    monkeypatch.setattr(httpx.AsyncClient, "get", fake_get)

    breach_res = await lookup_data_breaches_deep("analista@empresa.com.br", "email")
    assert breach_res["risk_level"] == "CRITICAL"
    assert breach_res["risk_score"] >= 75
    assert breach_res["breaches_found"] == 2
    assert breach_res["stealers_found"] == 1
    assert breach_res["combo_exposures_count"] == 1
    assert "Senhas" in breach_res["exposed_data_classes"]
    # Garante que a senha real do COMB foi mascarada!
    raw_dump_json = str(breach_res)
    assert "SenhaUltraSecreta99" not in raw_dump_json
    assert len(breach_res["sources_audited"]) == 4
    assert all(src.get("proof_url") for src in breach_res["sources_audited"])

    # Audita também o modo Domínio Corporativo (HudsonRock search-by-domain com 633 hits, URLs SSO e famílias)
    dom_breach = await lookup_data_breaches_deep("empresa.com.br", "domain")
    assert dom_breach["risk_level"] == "CRITICAL"
    assert dom_breach["stealers_found"] == 633
    dsi = dom_breach["domain_stealer_intel"]
    assert dsi is not None
    assert dsi["employees_compromised"] == 142
    assert dsi["users_compromised"] == 491
    assert dsi["weak_employee_passwords_pct"] == 31.0
    assert dsi["employees_urls"][0]["url"] == "https://sso.empresa.com.br/adfs/ls"
    assert dsi["stealer_families"][0]["family"] == "RedLine"
    assert "cavalier.hudsonrock.com/api/json/v2/osint-tools/search-by-domain" in dsi["raw_api_proof_url"]

    pwd_res = await check_pwned_password_kanonymity(target_pwd)
    assert pwd_res["status"] == "success"
    assert pwd_res["is_pwned"] is True
    assert pwd_res["exposures_count"] == 48210
    assert pwd_res["sha1_prefix_sent"] == prefix_expected
    # Verifica que apenas os 5 primeiros caracteres do SHA-1 foram enviados na URL!
    hibp_calls = [u for u in sent_urls if "pwnedpasswords.com" in u]
    assert hibp_calls == [f"https://api.pwnedpasswords.com/range/{prefix_expected}"]


def test_api_breach_and_pwned_password_endpoints(client, monkeypatch):
    """Testa os novos endpoints REST /api/argos/breach-check e /api/argos/pwned-password."""
    import main as main_mod

    async def fake_breach(target: str, entity_type: str = "email"):
        return {
            "target": target,
            "entity_type": entity_type,
            "risk_level": "HIGH",
            "risk_score": 65,
            "breaches_found": 1,
            "breaches": ["Adobe"],
            "breach_details": [{"name": "Adobe", "date": "2013", "data_classes": ["E-mails", "Senhas"], "source_engine": "XposedOrNot"}],
            "exposed_data_classes": ["E-mails", "Senhas"],
            "stealers_found": 0,
            "stealers": [],
            "combo_exposures_count": 0,
            "combo_samples": [],
            "sources_audited": [{"engine": "XposedOrNot", "status": "hit", "hits": 1, "detail": "1 incidente"}],
            "verification_portals": [{"name": "HIBP", "category": "Global", "url": "https://haveibeenpwned.com/", "how_to_use": "Consultar"}],
        }

    async def fake_pwd(pwd: str):
        return {
            "status": "success",
            "input_mode": "password",
            "sha1_prefix_sent": "5BAA6",
            "sha1_masked": "5BAA6...4B22",
            "is_pwned": True,
            "exposures_count": 999999,
            "risk_level": "CRITICAL",
            "verdict": "SENHA COMPROMETIDA",
        }

    monkeypatch.setattr(main_mod, "lookup_data_breaches_deep", fake_breach)
    monkeypatch.setattr(main_mod, "check_pwned_password_kanonymity", fake_pwd)

    r1 = client.post("/api/argos/breach-check", json={"target": "teste@dominio.com", "entity_type": "auto"})
    assert r1.status_code == 200
    assert r1.json()["breaches_found"] == 1
    assert r1.json()["entity_type"] == "email"

    r2 = client.post("/api/argos/pwned-password", json={"password_or_sha1": "password"})
    assert r2.status_code == 200
    assert r2.json()["is_pwned"] is True
    assert r2.json()["sha1_prefix_sent"] == "5BAA6"


@pytest.mark.asyncio
async def test_deep_osint_all_5_packs_and_byok_vault(client, monkeypatch):
    """Valida todos os 5 pacotes Deep OSINT v2.1: BYOK Vault mascarado, Commit Miner/Keybase/Bluesky,
    Google News RSS + Wikidata + OpenAlex, Querido Diário Brasil e URLScan/Favicon MMH3/GreyNoise.
    """
    import httpx
    from collectors.deep_osint import (
        aggregate_web_intelligence,
        compute_shodan_favicon_hash,
        enrich_identity_deep,
        lookup_brazil_public_records,
        murmurhash3_32_signed,
        recon_domain_and_ip_deep,
    )

    # 1. MurmurHash3 determinístico (Shodan Favicon Hash)
    assert isinstance(murmurhash3_32_signed(b"argos-osint"), int)
    fav_hash = compute_shodan_favicon_hash(b"\x00\x00\x01\x00ICONDATA")
    assert isinstance(fav_hash, int)

    # 2. BYOK Vault: nunca deve expor a chave em texto claro no GET
    secret_val = "vt_super_secret_token_987654"
    post_k = client.post("/api/argos/keys", json={"keys": {"VIRUSTOTAL_API_KEY": secret_val}})
    assert post_k.status_code == 200
    body_k = post_k.json()
    assert secret_val not in str(body_k)
    vt_entry = next(k for k in body_k["keys"] if k["key_id"] == "VIRUSTOTAL_API_KEY")
    assert vt_entry["configured"] is True
    assert "••••" in vt_entry["masked_preview"]
    # Limpa chave de teste
    client.post("/api/argos/keys", json={"keys": {"VIRUSTOTAL_API_KEY": ""}})

    # 3. Mock unificado para testar os 4 motores assíncronos de rede
    rss_xml = """<?xml version="1.0" encoding="UTF-8"?>
    <rss version="2.0"><channel><item>
      <title>Empresa X fecha contrato milionário</title>
      <link>https://noticias.exemplo.com/materia-1</link>
      <pubDate>Sat, 28 Nov 2026 10:00:00 GMT</pubDate>
      <source>Valor Econômico</source>
    </item></channel></rss>"""

    class FakeResp:
        def __init__(self, status_code: int, json_data=None, text_data: str = "", content_bytes: bytes = b"", headers=None):
            self.status_code = status_code
            self._json = json_data if json_data is not None else {}
            self.text = text_data
            self.content = content_bytes or text_data.encode("utf-8")
            self.headers = headers or {"content-type": "application/json"}

        def json(self):
            return self._json

    async def fake_get(self, url: str, *args, **kwargs):
        u = str(url)
        if "api.github.com/users/torvalds/events" in u:
            return FakeResp(200, [{
                "type": "PushEvent",
                "repo": {"name": "torvalds/linux"},
                "payload": {"commits": [{"author": {"email": "torvalds@linux-foundation.org", "name": "Linus Torvalds"}}]},
            }])
        if "api.github.com/users/torvalds" in u:
            return FakeResp(200, {"login": "torvalds", "name": "Linus Torvalds", "bio": "Linux creator", "followers": 220000, "public_repos": 8, "html_url": "https://github.com/torvalds"})
        if "keybase.io/_/api/1.0/user/lookup.json" in u:
            return FakeResp(200, {"them": [{"profile": {"full_name": "Linus"}, "proofs_summary": {"all": [{"proof_type": "github", "nametag": "torvalds", "service_url": "https://github.com/torvalds"}]}}]})
        if "public.api.bsky.app" in u:
            return FakeResp(200, {"did": "did:plc:123", "handle": "torvalds.bsky.social", "displayName": "Linus", "followersCount": 500})
        if "news.google.com/rss" in u:
            return FakeResp(200, text_data=rss_xml, headers={"content-type": "application/xml"})
        if "wikidata.org/w/api.php" in u:
            return FakeResp(200, {"search": [{"id": "Q34253", "label": "Linus Torvalds", "description": "Engenheiro de software", "aliases": ["Linus"]}]})
        if "wikipedia.org/api/rest_v1/page/summary" in u:
            return FakeResp(200, {"type": "standard", "extract": "Criador do kernel Linux."})
        if "hn.algolia.com" in u:
            return FakeResp(200, {"hits": [{"title": "Linux 6.12 Released", "url": "https://kernel.org", "points": 900, "num_comments": 300}]})
        if "api.openalex.org/works" in u:
            return FakeResp(200, {"results": [{"title": "Linux Operating System", "publication_year": 2024, "cited_by_count": 42, "authorships": [{"author": {"display_name": "L. Torvalds"}, "institutions": [{"display_name": "Linux Foundation"}]}]}]})
        if "queridodiario.ok.org.br/api/gazettes" in u:
            return FakeResp(200, {"gazettes": [{"territory_name": "São Paulo", "state_code": "SP", "date": "2026-05-10", "edition": "102", "excerpts": ["Contrato firmado com <em>Empresa X</em>"], "url": "https://queridodiario.ok.org.br/doc.pdf"}]})
        if "urlscan.io/api/v1/search" in u:
            return FakeResp(200, {"results": [{"page": {"domain": "exemplo.com.br", "ip": "93.184.216.34", "server": "nginx"}, "task": {"uuid": "abc-123", "time": "2026-10-01"}}]})
        if "api.hackertarget.com" in u:
            return FakeResp(200, text_data="api.exemplo.com.br,93.184.216.34\nportal.exemplo.com.br,93.184.216.34")
        if "api.greynoise.io/v3/community" in u:
            return FakeResp(200, {"noise": False, "riot": True, "classification": "benign", "name": "Cloudflare"})
        return FakeResp(404)

    async def fake_post(self, url: str, *args, **kwargs):
        return FakeResp(200, {"query_status": "no_results"})

    monkeypatch.setattr(httpx.AsyncClient, "get", fake_get)
    monkeypatch.setattr(httpx.AsyncClient, "post", fake_post)

    id_res = await enrich_identity_deep("torvalds", "username")
    assert any(c["email"] == "torvalds@linux-foundation.org" for c in id_res["commit_emails"])
    assert len(id_res["profiles_extracted"]) >= 2
    assert len(id_res["verified_proofs"]) >= 1

    agg_res = await aggregate_web_intelligence("Linus Torvalds", "entity")
    assert len(agg_res["news_articles"]) >= 1
    assert agg_res["knowledge_graph"]["wikidata_id"] == "Q34253"
    assert len(agg_res["community_discussions"]) >= 1
    assert len(agg_res["academic_works"]) >= 1

    br_res = await lookup_brazil_public_records("Empresa X", "entity")
    assert br_res["gazettes_found"] == 1
    assert br_res["official_gazettes"][0]["territory_name"] == "São Paulo"

    rec_res = await recon_domain_and_ip_deep("93.184.216.34", "ip")
    assert len(rec_res["urlscan_hits"]) == 1
    assert "api.exemplo.com.br" in rec_res["cohosted_domains"]
    assert rec_res["greynoise"]["classification"] == "benign"


