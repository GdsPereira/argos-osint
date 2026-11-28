"""Servidor MCP Nativo do Argos OSINT v2.0 (argos-osint).

Permite que o AGY (Antigravity CLI / IDE / Agentes Autônomos) execute todas as
ferramentas de inteligência em fontes abertas (OSINT) e forense multi-formato via
Model Context Protocol (stdio/JSON-RPC).

Execução:
    python backend/mcp_server.py
"""
from __future__ import annotations

import asyncio
import json
import logging
import sys
from pathlib import Path
from typing import Any

# Adiciona o diretório backend ao sys.path para importações locais
backend_dir = str(Path(__file__).resolve().parent)
if backend_dir not in sys.path:
    sys.path.insert(0, backend_dir)

# Configura logger em stderr (stdout é estritamente reservado para o protocolo MCP JSON-RPC)
logging.basicConfig(
    level=logging.INFO,
    format="[%(asctime)s] [Argos-MCP] %(message)s",
    stream=sys.stderr,
)
logger = logging.getLogger("argos_mcp")

from collectors.osint_collector import OsintCollector, ARGOS_USERNAME_TARGETS
from collectors.entity_intel import (
    decode_jwt_token,
    lookup_asn_or_cidr,
    lookup_cep_br,
    lookup_coordinates,
    lookup_crypto_wallet,
    lookup_cve_intel,
    lookup_file_hash_intel,
    lookup_ip_geo_asn,
    lookup_mac_address,
    validate_cpf,
)
from collectors.forensics_engine import (
    analyze_bulk_text,
    analyze_uploaded_file,
    extract_iocs_from_text,
)

SERVER_NAME = "argos-osint"
SERVER_VERSION = "2.0.0"

# Catálogo oficial de ferramentas MCP do Argos OSINT v2.0
TOOLS_CATALOG: list[dict[str, Any]] = [
    {
        "name": "argos_omni_investigate",
        "description": "Motor Unificado Maltego: aceita qualquer identificador (e-mail, telefone, CNPJ, CPF, IPv4/IPv6, ASN/CIDR, domínio, URL, @user, carteira cripto BTC/ETH/TRX/SOL, hash MD5/SHA1/SHA256, CVE, coordenadas, CEP, MAC, JWT ou nome) e executa todas as transforms aplicáveis em paralelo.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "query": {"type": "string", "description": "Entidade alvo de qualquer formato suportado."},
            },
            "required": ["query"],
        },
    },
    {
        "name": "argos_scan_footprint",
        "description": "Varre a presença de um @username em plataformas abertas (Dev, Social, Gaming, Design, Negócios, BR) com detecção heurística anti-soft-404.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "username": {"type": "string", "description": "Nome de usuário (@handle) do alvo."},
                "limit_targets": {"type": "integer", "description": "Quantidade máxima de plataformas para testar (padrão: 50, máx: 100).", "default": 50},
                "categories": {
                    "type": "array",
                    "items": {"type": "string"},
                    "description": "Filtro opcional de categorias: 'tech', 'social', 'streaming', 'audio', 'gaming', 'design', 'business', 'legal', 'regional'.",
                },
            },
            "required": ["username"],
        },
    },
    {
        "name": "argos_dork_search",
        "description": "Executa pesquisa de inteligência no DuckDuckGo/Web com operadores avançados de dorking (reputação, processos, vazamentos, mídia kits ou dorks livres).",
        "inputSchema": {
            "type": "object",
            "properties": {
                "query": {"type": "string", "description": "Termo de busca, empresa, marca ou nome da pessoa."},
                "preset": {
                    "type": "string",
                    "enum": ["reputation", "press", "media_kit", "transmedia", "judicial", "custom"],
                    "description": "Preset de inteligência especializado.",
                    "default": "reputation",
                },
                "max_results": {"type": "integer", "description": "Número de resultados retornados (máx 30).", "default": 15},
                "custom_dork": {"type": "string", "description": "Query dork livre (apenas se preset for 'custom')."},
            },
            "required": ["query"],
        },
    },
    {
        "name": "argos_resolve_bio",
        "description": "Resolve e extrai todos os links sociais, canais oficiais e rastreadores web (GA4/GTM/Pixel) de páginas de bio ou sites com proteção contra SSRF.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "bio_url": {"type": "string", "description": "URL pública da página ou agregador de bio."},
            },
            "required": ["bio_url"],
        },
    },
    {
        "name": "argos_inspect_domain",
        "description": "Audita passivamente DNS completo (A, AAAA, MX, NS, TXT, SPF/DMARC, CAA), certificados SSL/SANs e cabeçalhos de segurança HTTP + fingerprinting de stack.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "domain": {"type": "string", "description": "Domínio alvo (ex: empresa.com.br ou https://alvo.org)."},
            },
            "required": ["domain"],
        },
    },
    {
        "name": "argos_subdomain_enum",
        "description": "Enumera todos os subdomínios históricos de um domínio via logs de Certificate Transparency (crt.sh) de forma 100% passiva.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "domain": {"type": "string", "description": "Domínio base para descoberta de subdomínios (ex: target.com)."},
                "limit": {"type": "integer", "description": "Quantidade máxima de subdomínios retornados.", "default": 40},
            },
            "required": ["domain"],
        },
    },
    {
        "name": "argos_email_footprint",
        "description": "Investiga passivamente um e-mail: MX/SPF/DMARC, detecção de domínio descartável, Gravatar, GitHub, Keybase e OpenPGP Keyserver.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "email": {"type": "string", "description": "Endereço de e-mail para investigação."},
            },
            "required": ["email"],
        },
    },
    {
        "name": "argos_corporate_br",
        "description": "Consulta inteligência corporativa brasileira (CNPJ, Razão Social, Quadro Societário QSA, CNAE, Capital Social, Endereço e Contatos) via BrasilAPI/ReceitaWS.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "cnpj": {"type": "string", "description": "CNPJ brasileiro (formatado ou apenas 14 dígitos)."},
            },
            "required": ["cnpj"],
        },
    },
    {
        "name": "argos_phone_footprint",
        "description": "Analisa metadados telefônicos globais (E.164, país, DDD/região, operadora, fuso, tipo de linha, WhatsApp/Telegram/Signal e exposição web).",
        "inputSchema": {
            "type": "object",
            "properties": {
                "phone": {"type": "string", "description": "Número de telefone com DDI/DDD."},
            },
            "required": ["phone"],
        },
    },
    {
        "name": "argos_crypto_lookup",
        "description": "Consulta on-chain passiva para carteiras cripto (Bitcoin, Ethereum/EVM, Tron e Solana): saldo, transações, tipo de contrato e exploradores.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "address": {"type": "string", "description": "Endereço da carteira BTC, ETH (0x...), TRX (T...) ou sol:<addr>."},
            },
            "required": ["address"],
        },
    },
    {
        "name": "argos_hash_intel",
        "description": "Verifica hashes de arquivo (MD5, SHA-1, SHA-256) contra CIRCL Hashlookup (NSRL), MalwareBazaar e ThreatFox.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "file_hash": {"type": "string", "description": "Hash hexadecimal MD5, SHA-1 ou SHA-256."},
            },
            "required": ["file_hash"],
        },
    },
    {
        "name": "argos_cve_intel",
        "description": "Consulta vulnerabilidades CVE (CVSS, severidade, CWE, descrição, referências) + score de exploração FIRST EPSS.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "cve_id": {"type": "string", "description": "Identificador CVE (ex: CVE-2024-3094)."},
            },
            "required": ["cve_id"],
        },
    },
    {
        "name": "argos_geo_lookup",
        "description": "Geointeligência para coordenadas Lat/Lon (Nominatim + satélite/StreetView/SunCalc) ou CEP brasileiro (BrasilAPI/ViaCEP).",
        "inputSchema": {
            "type": "object",
            "properties": {
                "query": {"type": "string", "description": "Coordenadas '-23.5505, -46.6333' ou CEP '01310-100'."},
            },
            "required": ["query"],
        },
    },
    {
        "name": "argos_asn_cidr",
        "description": "Investiga Autonomous Systems (ASxxxx) ou blocos CIDR via RIPEstat/BGP.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "resource": {"type": "string", "description": "ASN (ex: AS15169) ou CIDR (ex: 8.8.8.0/24)."},
            },
            "required": ["resource"],
        },
    },
    {
        "name": "argos_extract_iocs",
        "description": "Extrai automaticamente todos os IOCs/entidades (e-mails, URLs, IPs, CNPJs, CPFs, telefones, cripto, hashes, CVEs, MACs, JWTs, GPS) de textos, logs ou cabeçalhos RFC-822.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "raw_text": {"type": "string", "description": "Texto bruto, log ou cabeçalhos de e-mail."},
                "source_label": {"type": "string", "description": "Rótulo opcional da fonte.", "default": "Lote MCP"},
            },
            "required": ["raw_text"],
        },
    },
    {
        "name": "argos_analyze_file",
        "description": "Analisa forensicamente um arquivo local (Imagem EXIF/GPS, PDF, DOCX/XLSX/PPTX, EML, Áudio/Vídeo, ZIP/APK, SQLite, JSON/HAR/CSV, PE/ELF) extraindo metadados, alertas e IOCs.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "file_path": {"type": "string", "description": "Caminho absoluto do arquivo local para análise estática segura."},
                "check_hash_intel": {"type": "boolean", "description": "Consultar SHA-256 em CIRCL/MalwareBazaar/ThreatFox.", "default": True},
            },
            "required": ["file_path"],
        },
    },
    {
        "name": "argos_archive_lookup",
        "description": "Consulta a Wayback Machine (Internet Archive CDX) para obter histórico cronológico de snapshots de páginas ou bios apagadas.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "url": {"type": "string", "description": "URL alvo para consulta histórica."},
                "limit": {"type": "integer", "description": "Limite de snapshots retornados.", "default": 12},
            },
            "required": ["url"],
        },
    },
    {
        "name": "argos_analyze_trackers",
        "description": "Disseca o HTML de um site e extrai IDs de rastreamento (Google Analytics UA/GA4, GTM, FB Pixel, AdSense) para provar autoria compartilhada entre sites.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "url": {"type": "string", "description": "URL do site para extração de rastreadores."},
            },
            "required": ["url"],
        },
    },
    {
        "name": "argos_generate_dossier",
        "description": "Gera um Dossiê OSINT 360° consolidado unindo Pegada Digital, Dorking, Bio Links e Grafo de Vínculos Estruturado.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "target": {"type": "string", "description": "Nome de usuário ou marca alvo da investigação."},
                "bio_url": {"type": "string", "description": "URL opcional de bio agregadora."},
                "include_reputation": {"type": "boolean", "description": "Incluir dorking de reputação/reclamações.", "default": True},
                "include_press": {"type": "boolean", "description": "Incluir menções em notícias e imprensa.", "default": True},
                "include_media_kit": {"type": "boolean", "description": "Incluir busca de mídia kits/tarifários.", "default": True},
            },
            "required": ["target"],
        },
    },
]


async def handle_tool_call(name: str, arguments: dict[str, Any]) -> dict[str, Any]:
    """Executa a ferramenta solicitada e formata a resposta para o AGY."""
    logger.info(f"Invocando ferramenta MCP: '{name}' com argumentos: {list(arguments.keys())}")

    if name == "argos_omni_investigate":
        return await OsintCollector.omni_investigate(arguments.get("query", ""))

    elif name == "argos_scan_footprint":
        username = arguments.get("username", "")
        limit = arguments.get("limit_targets", 50)
        cats = arguments.get("categories")
        return await OsintCollector.scan_username_footprint(username, limit_targets=limit, categories=cats)

    elif name == "argos_dork_search":
        query = arguments.get("query", "")
        preset = arguments.get("preset", "reputation")
        max_r = arguments.get("max_results", 15)
        custom = arguments.get("custom_dork")
        results = await OsintCollector.search_dork(query, preset=preset, max_results=max_r, custom_dork=custom)
        return {
            "query": query,
            "preset": preset,
            "dork_used": custom or OsintCollector.build_dork(query, preset),
            "total_found": len(results),
            "results": results,
        }

    elif name == "argos_resolve_bio":
        return await OsintCollector.resolve_bio_url(arguments.get("bio_url", ""))

    elif name == "argos_inspect_domain":
        return await OsintCollector.inspect_domain(arguments.get("domain", ""))

    elif name == "argos_subdomain_enum":
        return await OsintCollector.enumerate_subdomains(arguments.get("domain", ""), limit=arguments.get("limit", 40))

    elif name == "argos_email_footprint":
        return await OsintCollector.scan_email_footprint(arguments.get("email", ""))

    elif name == "argos_corporate_br":
        return await OsintCollector.scan_br_corporate_intel(arguments.get("cnpj", ""))

    elif name == "argos_phone_footprint":
        return await OsintCollector.scan_phone_footprint(arguments.get("phone", ""))

    elif name == "argos_crypto_lookup":
        return await lookup_crypto_wallet(arguments.get("address", ""))

    elif name == "argos_hash_intel":
        return await lookup_file_hash_intel(arguments.get("file_hash", ""))

    elif name == "argos_cve_intel":
        return await lookup_cve_intel(arguments.get("cve_id", ""))

    elif name == "argos_geo_lookup":
        q = str(arguments.get("query", "")).strip()
        import re as _re
        m = _re.match(r"^\s*(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)\s*$", q)
        if m:
            return await lookup_coordinates(float(m.group(1)), float(m.group(2)))
        return await lookup_cep_br(q)

    elif name == "argos_asn_cidr":
        return await lookup_asn_or_cidr(arguments.get("resource", ""))

    elif name == "argos_extract_iocs":
        return analyze_bulk_text(
            arguments.get("raw_text", ""),
            source_label=arguments.get("source_label", "Lote MCP"),
        )

    elif name == "argos_analyze_file":
        fpath = Path(arguments.get("file_path", ""))
        if not fpath.is_file():
            raise ValueError(f"Arquivo não encontrado: {fpath}")
        data = fpath.read_bytes()
        return await analyze_uploaded_file(
            data=data,
            filename=fpath.name,
            check_hash_threat_intel=bool(arguments.get("check_hash_intel", True)),
        )

    elif name == "argos_archive_lookup":
        return await OsintCollector.query_wayback_snapshots(arguments.get("url", ""), limit=arguments.get("limit", 12))

    elif name == "argos_analyze_trackers":
        url = arguments.get("url", "")
        bio_res = await OsintCollector.resolve_bio_url(url)
        return {"url": url, "trackers": bio_res.get("trackers", {})}

    elif name == "argos_generate_dossier":
        return await OsintCollector.generate_dossier(
            username_or_brand=arguments.get("target", ""),
            bio_url=arguments.get("bio_url"),
            include_reputation=arguments.get("include_reputation", True),
            include_press=arguments.get("include_press", True),
            include_media_kit=arguments.get("include_media_kit", True),
        )

    else:
        raise ValueError(f"Ferramenta desconhecida: '{name}'")


async def main():
    """Loop principal de escuta JSON-RPC 2.0 via standard input (MCP stdio protocol)."""
    logger.info(f"Iniciando Servidor MCP '{SERVER_NAME}' v{SERVER_VERSION}...")

    while True:
        line = await asyncio.to_thread(sys.stdin.readline)
        if not line:
            break

        line = line.strip()
        if not line:
            continue

        try:
            req = json.loads(line)
        except Exception as e:
            logger.error(f"Erro ao parsear JSON-RPC: {e}")
            continue

        msg_id = req.get("id")
        method = req.get("method")
        params = req.get("params", {})

        resp: dict[str, Any] = {"jsonrpc": "2.0", "id": msg_id}

        try:
            if method == "initialize":
                resp["result"] = {
                    "protocolVersion": "2024-11-05",
                    "serverInfo": {
                        "name": SERVER_NAME,
                        "version": SERVER_VERSION,
                    },
                    "capabilities": {
                        "tools": {"listChanged": False},
                        "resources": {"subscribe": False, "listChanged": False},
                    },
                }

            elif method == "notifications/initialized":
                continue

            elif method == "ping":
                resp["result"] = {}

            elif method == "tools/list":
                resp["result"] = {"tools": TOOLS_CATALOG}

            elif method == "tools/call":
                tool_name = params.get("name", "")
                args = params.get("arguments", {})
                tool_result = await handle_tool_call(tool_name, args)
                resp["result"] = {
                    "content": [
                        {
                            "type": "text",
                            "text": json.dumps(tool_result, ensure_ascii=False, indent=2),
                        }
                    ]
                }

            elif method == "resources/list":
                resp["result"] = {
                    "resources": [
                        {
                            "uri": "argos://platforms/catalog",
                            "name": "Catálogo de Plataformas Monitoradas",
                            "mimeType": "application/json",
                            "description": "Lista de plataformas mapeadas pelo Argos OSINT.",
                        }
                    ]
                }

            elif method == "resources/read":
                uri = params.get("uri", "")
                if uri == "argos://platforms/catalog":
                    resp["result"] = {
                        "contents": [
                            {
                                "uri": uri,
                                "mimeType": "application/json",
                                "text": json.dumps(ARGOS_USERNAME_TARGETS, ensure_ascii=False, indent=2),
                            }
                        ]
                    }
                else:
                    resp["error"] = {"code": -32602, "message": f"Recurso não encontrado: {uri}"}

            else:
                resp["error"] = {"code": -32601, "message": f"Método não suportado: {method}"}

        except Exception as exc:
            logger.error(f"Erro ao processar método '{method}': {exc}", exc_info=True)
            resp["error"] = {"code": -32603, "message": str(exc)}

        out_line = json.dumps(resp, ensure_ascii=False) + "\n"
        sys.stdout.write(out_line)
        sys.stdout.flush()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except (KeyboardInterrupt, SystemExit):
        pass
