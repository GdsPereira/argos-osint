"""Argos OSINT — Multi-Format Entity Intelligence Resolvers (100% Open Source).

Módulo especializado para enriquecimento passivo e decodificação forense de todos os
formatos de entidades investigativas:
- DNS Completo (A, AAAA, MX, NS, TXT, CNAME, SOA, CAA) + Postura SPF/DMARC/Provedor
- HTTP Security Headers & Tech Stack Fingerprinting
- RDAP Global (IANA/rdap.org) para domínios e IPs + GeoIP / ASN / BGP / CIDR
- Carteiras Cripto (BTC, ETH/EVM, TRX, SOL) via APIs públicas / RPC
- Hashes de Arquivo (MD5, SHA-1, SHA-256) via CIRCL Hashlookup, MalwareBazaar & ThreatFox
- Vulnerabilidades CVE (CIRCL/NVD + FIRST EPSS + CISA KEV)
- Geointeligência (Coordenadas Lat/Lon Nominatim + CEP BR BrasilAPI/ViaCEP + Links GEOINT)
- Decodificadores Técnicos (MAC OUI, JWT Offline, CPF Dígito Verificador/Região Fiscal, Telefone Global)
- E-mail Avançado (MX, SPF/DMARC, Descartável, Gravatar, GitHub, Keybase, OpenPGP)
"""
from __future__ import annotations

import asyncio
import base64
import hashlib
import ipaddress
import json
import logging
import os
import re
import socket
import urllib.parse
from datetime import datetime, timezone
from typing import Any, Optional

import httpx

logger = logging.getLogger("argos_osint.entity_intel")

DEFAULT_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    ),
    "Accept": "application/json, text/html, */*;q=0.8",
    "Accept-Language": "pt-BR,pt;q=0.9,en-US;q=0.8,en;q=0.7",
}

DISPOSABLE_EMAIL_DOMAINS: set[str] = {
    "mailinator.com", "guerrillamail.com", "guerrillamail.org", "10minutemail.com",
    "temp-mail.org", "tempmail.com", "throwawaymail.com", "yopmail.com",
    "yopmail.fr", "sharklasers.com", "getnada.com", "maildrop.cc", "dispostable.com",
    "trashmail.com", "fakeinbox.com", "mohmal.com", "emailondeck.com", "burnermail.io",
    "tempail.com", "minuteinbox.com", "tempr.email", "getairmail.com", "mytemp.email",
    "mailnesia.com", "mintemail.com", "spamgourmet.com", "grr.la", "pokemail.net",
    "crazymailing.com", "inboxbear.com", "harakirimail.com", "tempmailo.com",
    "emailfake.com", "generator.email", "guerillamail.net", "mailcatch.com",
    "discard.email", "dropmail.me", "nada.email", "moakt.com", "tmail.ws",
    "tmpmail.org", "tmpmail.net", "1secmail.com", "1secmail.org", "1secmail.net",
}

CPF_FISCAL_REGIONS: dict[str, str] = {
    "0": "Rio Grande do Sul (RS)",
    "1": "DF, GO, MS, MT, TO",
    "2": "AC, AM, AP, PA, RO, RR",
    "3": "CE, MA, PI",
    "4": "AL, PB, PE, RN",
    "5": "BA, SE",
    "6": "Minas Gerais (MG)",
    "7": "Espírito Santo (ES) e Rio de Janeiro (RJ)",
    "8": "São Paulo (SP)",
    "9": "Paraná (PR) e Santa Catarina (SC)",
}

COMMON_OUI_VENDORS: dict[str, str] = {
    "00:00:0C": "Cisco Systems",
    "00:0C:29": "VMware, Inc.",
    "00:1A:11": "Google, Inc.",
    "00:1B:63": "Apple, Inc.",
    "00:50:56": "VMware, Inc.",
    "08:00:27": "Oracle VirtualBox",
    "18:65:90": "Apple, Inc.",
    "28:CF:E9": "Apple, Inc.",
    "3C:22:FB": "Apple, Inc.",
    "44:38:39": "Cumulus Networks",
    "52:54:00": "QEMU / KVM Virtual NIC",
    "70:85:C2": "ASRock Incorporation",
    "AC:DE:48": "Private / IEEE Test",
    "B8:27:EB": "Raspberry Pi Foundation",
    "DC:A6:32": "Raspberry Pi Trading Ltd",
    "E4:5F:01": "Raspberry Pi Trading Ltd",
    "F0:18:98": "Apple, Inc.",
    "FC:FB:FB": "Cisco Systems",
}


def is_safe_url_strict(url: str, resolve_dns: bool = False, fail_closed_dns: bool = False) -> bool:
    """Validação SSRF (OWASP A10) bloqueando esquemas inválidos, IPs privados/reservados
    (incluindo representações alternativas hex/octal/dword/IPv4-mapped) e, opcionalmente,
    resolução DNS que aponte para redes internas/cloud metadata.
    """
    try:
        parsed = urllib.parse.urlparse((url or "").strip())
        if parsed.scheme not in ("http", "https"):
            return False

        hostname = (parsed.hostname or "").lower().strip().rstrip(".")
        if not hostname or hostname in {"localhost", "127.0.0.1", "0.0.0.0", "::1", "metadata.google.internal"}:
            return False

        if hostname.endswith(".local") or hostname.endswith(".internal") or hostname.endswith(".localhost"):
            return False

        def _is_forbidden_ip(ip_str: str) -> bool:
            ip = ipaddress.ip_address(ip_str)
            if isinstance(ip, ipaddress.IPv6Address) and ip.ipv4_mapped is not None:
                ip = ip.ipv4_mapped
            return bool(
                ip.is_private
                or ip.is_loopback
                or ip.is_link_local
                or ip.is_reserved
                or ip.is_multicast
                or ip.is_unspecified
            )

        # 1. Verifica IPv4/IPv6 padrão
        try:
            if _is_forbidden_ip(hostname):
                return False
            return True
        except ValueError:
            pass

        # 2. Bloqueia representações alternativas de IPv4 (hex 0x7f.0.0.1, octal 0177.0.0.1,
        #    dword 2130706433, shorthand 127.1) aceitas por socket.inet_aton / resolvers C
        try:
            packed = socket.inet_aton(hostname)
            canonical = str(ipaddress.IPv4Address(packed))
            if _is_forbidden_ip(canonical):
                return False
            # Mesmo se público, rejeita literais não-canônicos (hex/octal/dword) por defesa em profundidade
            if hostname != canonical:
                return False
            return True
        except OSError:
            pass

        if resolve_dns:
            try:
                infos = socket.getaddrinfo(hostname, None)
                if not infos and fail_closed_dns:
                    return False
                for info in infos:
                    resolved_ip = info[4][0]
                    if _is_forbidden_ip(resolved_ip):
                        return False
            except Exception:
                if fail_closed_dns:
                    return False

        return True
    except Exception:
        return False


def validate_cpf(cpf_raw: str) -> dict[str, Any]:
    """Valida CPF brasileiro matematicamente (Módulo 11) e identifica a Região Fiscal (9º dígito)."""
    digits = re.sub(r"\D", "", cpf_raw or "")
    if len(digits) != 11:
        return {"valid": False, "cpf": digits, "formatted": cpf_raw, "reason": "CPF deve possuir 11 dígitos."}

    formatted = f"{digits[:3]}.{digits[3:6]}.{digits[6:9]}-{digits[9:11]}"
    if digits == digits[0] * 11:
        return {
            "valid": False,
            "cpf": digits,
            "formatted": formatted,
            "fiscal_region": CPF_FISCAL_REGIONS.get(digits[8], "Desconhecida"),
            "reason": "Sequência repetida inválida.",
        }

    def _calc_digit(base: str) -> str:
        weight = len(base) + 1
        total = sum(int(ch) * (weight - idx) for idx, ch in enumerate(base))
        rem = (total * 10) % 11
        return "0" if rem == 10 else str(rem)

    d1 = _calc_digit(digits[:9])
    d2 = _calc_digit(digits[:9] + d1)
    is_valid = digits[9] == d1 and digits[10] == d2
    return {
        "valid": is_valid,
        "cpf": digits,
        "formatted": formatted,
        "masked": f"***.{digits[3:6]}.{digits[6:9]}-**",
        "fiscal_region_digit": digits[8],
        "fiscal_region": CPF_FISCAL_REGIONS.get(digits[8], "Desconhecida"),
        "reason": "Dígitos verificadores válidos (Receita Federal)." if is_valid else "Dígito verificador inválido.",
    }


def validate_cnpj_digits(cnpj_raw: str) -> bool:
    """Valida os dois dígitos verificadores de um CNPJ brasileiro (14 dígitos)."""
    digits = re.sub(r"\D", "", cnpj_raw or "")
    if len(digits) != 14 or digits == digits[0] * 14:
        return False
    w1 = [5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2]
    w2 = [6] + w1
    r1 = sum(int(d) * w for d, w in zip(digits[:12], w1)) % 11
    d1 = 0 if r1 < 2 else 11 - r1
    r2 = sum(int(d) * w for d, w in zip(digits[:13], w2)) % 11
    d2 = 0 if r2 < 2 else 11 - r2
    return digits[12] == str(d1) and digits[13] == str(d2)


# =============================================================================
# 1. DNS Completo + Postura de E-mail (SPF / DMARC / Provedor)
# =============================================================================

async def resolve_full_dns(domain: str) -> dict[str, Any]:
    """Resolve registros DNS completos (A, AAAA, MX, NS, TXT, CNAME, SOA, CAA) via dnspython
    com fallback para socket e análise automática de SPF, DMARC e provedor de e-mail.
    """
    clean = re.sub(r"^https?://", "", (domain or "").strip().lower()).split("/")[0].split(":")[0]
    if not clean or "." not in clean:
        return {"A": [], "AAAA": [], "MX": [], "NS": [], "TXT": [], "CNAME": [], "CAA": [], "email_security": {}}

    def _query_sync() -> dict[str, Any]:
        records: dict[str, list[str]] = {
            "A": [],
            "AAAA": [],
            "MX": [],
            "NS": [],
            "TXT": [],
            "CNAME": [],
            "SOA": [],
            "CAA": [],
        }
        dmarc_records: list[str] = []

        try:
            import dns.resolver  # type: ignore

            resolver = dns.resolver.Resolver()
            resolver.lifetime = 3.5
            resolver.timeout = 2.0

            for rtype in ("A", "AAAA", "MX", "NS", "TXT", "CNAME", "SOA", "CAA"):
                try:
                    answers = resolver.resolve(clean, rtype)
                    if rtype == "MX":
                        records[rtype] = sorted(
                            {f"{r.preference} {str(r.exchange).rstrip('.')}" for r in answers}
                        )[:15]
                    elif rtype == "TXT":
                        records[rtype] = [
                            "".join(
                                part.decode("utf-8", errors="ignore") if isinstance(part, bytes) else str(part)
                                for part in getattr(r, "strings", [str(r)])
                            ).strip('"')
                            for r in answers
                        ][:20]
                    else:
                        records[rtype] = sorted({str(r).rstrip(".") for r in answers})[:15]
                except Exception:
                    pass

            # DMARC (_dmarc.<domain>)
            try:
                dmarc_ans = resolver.resolve(f"_dmarc.{clean}", "TXT")
                for r in dmarc_ans:
                    txt = "".join(
                        part.decode("utf-8", errors="ignore") if isinstance(part, bytes) else str(part)
                        for part in getattr(r, "strings", [str(r)])
                    ).strip('"')
                    if "v=dmarc1" in txt.lower():
                        dmarc_records.append(txt)
            except Exception:
                pass
        except ImportError:
            pass

        # Fallback socket se A ainda estiver vazio
        if not records["A"]:
            try:
                ip_info = socket.getaddrinfo(clean, None, socket.AF_INET)
                records["A"] = sorted({info[4][0] for info in ip_info})[:10]
            except Exception:
                pass

        spf_record = next((t for t in records["TXT"] if t.lower().startswith("v=spf1")), None)
        dmarc_record = dmarc_records[0] if dmarc_records else None

        # Infere provedor de e-mail a partir dos registros MX
        mx_joined = " ".join(records["MX"]).lower()
        mail_provider = "Custom / Desconhecido"
        if "google.com" in mx_joined or "googlemail.com" in mx_joined:
            mail_provider = "Google Workspace"
        elif "outlook.com" in mx_joined or "protection.outlook.com" in mx_joined:
            mail_provider = "Microsoft 365 / Exchange Online"
        elif "protonmail.ch" in mx_joined:
            mail_provider = "Proton Mail"
        elif "zoho." in mx_joined:
            mail_provider = "Zoho Mail"
        elif "amazonses" in mx_joined or "awsdns" in mx_joined:
            mail_provider = "Amazon SES"
        elif "mailgun" in mx_joined:
            mail_provider = "Mailgun"
        elif "cloudflare" in mx_joined:
            mail_provider = "Cloudflare Email Routing"
        elif "locaweb" in mx_joined:
            mail_provider = "Locaweb (BR)"
        elif "kinghost" in mx_joined:
            mail_provider = "KingHost (BR)"
        elif "uolhost" in mx_joined or "uol.com.br" in mx_joined:
            mail_provider = "UOL Host (BR)"
        elif not records["MX"]:
            mail_provider = "Sem MX configurado"

        # Detecta verificações de terceiros em TXT (Google, MS, Meta, Stripe, Atlassian, etc.)
        txt_verifications: list[str] = []
        for t in records["TXT"]:
            tl = t.lower()
            for prefix, label in [
                ("google-site-verification=", "Google Search Console"),
                ("ms=", "Microsoft 365"),
                ("facebook-domain-verification=", "Meta / Facebook Business"),
                ("apple-domain-verification=", "Apple Business"),
                ("atlassian-domain-verification=", "Atlassian / Jira"),
                ("stripe-verification=", "Stripe"),
                ("docusign=", "DocuSign"),
                ("slack-domain-verification=", "Slack"),
                ("adobe-idp-site-verification=", "Adobe Enterprise"),
                ("hubspot-developer-verification=", "HubSpot"),
                ("openai-domain-verification=", "OpenAI"),
            ]:
                if prefix in tl:
                    txt_verifications.append(label)

        dmarc_policy = "none/missing"
        if dmarc_record:
            pm = re.search(r"\bp=(reject|quarantine|none)\b", dmarc_record, re.I)
            dmarc_policy = pm.group(1).lower() if pm else "present"

        return {
            **records,
            "email_security": {
                "has_spf": bool(spf_record),
                "spf_record": spf_record,
                "has_dmarc": bool(dmarc_record),
                "dmarc_record": dmarc_record,
                "dmarc_policy": dmarc_policy,
                "spoofing_risk": "LOW" if dmarc_policy in ("reject", "quarantine") else ("MEDIUM" if spf_record else "HIGH"),
                "mail_provider": mail_provider,
                "saas_verifications": sorted(set(txt_verifications)),
            },
        }

    return await asyncio.to_thread(_query_sync)


async def reverse_dns_lookup(ip: str) -> Optional[str]:
    """Resolve registro PTR (Reverse DNS) para IPv4/IPv6."""
    def _ptr_sync() -> Optional[str]:
        try:
            host, _, _ = socket.gethostbyaddr(ip)
            return host
        except Exception:
            return None

    return await asyncio.to_thread(_ptr_sync)


# =============================================================================
# 2. HTTP Security Headers & Tech Stack Fingerprinting
# =============================================================================

async def inspect_http_security(url_or_domain: str) -> dict[str, Any]:
    """Audita cabeçalhos de segurança HTTP (OWASP), cadeia de redirecionamento e
    fingerprinting passivo de tecnologias/stack web.
    """
    target = url_or_domain.strip()
    if not re.match(r"^https?://", target, re.I):
        target = f"https://{target}"

    if not is_safe_url_strict(target):
        return {"status": "blocked_ssrf", "error": "URL bloqueada por política SSRF."}

    try:
        async with httpx.AsyncClient(timeout=8.0, follow_redirects=True, verify=False) as client:
            resp = await client.get(target, headers=DEFAULT_HEADERS)
            headers = {k.lower(): v for k, v in resp.headers.items()}
            html = resp.text[:60000] if "text/html" in headers.get("content-type", "").lower() else ""

        sec_headers = {
            "strict-transport-security": headers.get("strict-transport-security"),
            "content-security-policy": headers.get("content-security-policy"),
            "x-frame-options": headers.get("x-frame-options"),
            "x-content-type-options": headers.get("x-content-type-options"),
            "referrer-policy": headers.get("referrer-policy"),
            "permissions-policy": headers.get("permissions-policy"),
        }
        present_count = sum(1 for v in sec_headers.values() if v)
        score = int(round((present_count / len(sec_headers)) * 100))
        grade = "A" if score >= 85 else ("B" if score >= 65 else ("C" if score >= 45 else ("D" if score >= 25 else "F")))

        # Fingerprinting passivo de stack / tecnologias
        tech: set[str] = set()
        server_hdr = headers.get("server", "")
        powered_by = headers.get("x-powered-by", "")
        if server_hdr:
            tech.add(f"Server: {server_hdr}")
        if powered_by:
            tech.add(f"Powered-By: {powered_by}")
        if "cf-ray" in headers or "cloudflare" in server_hdr.lower():
            tech.add("Cloudflare CDN/WAF")
        if "x-amz-cf-id" in headers or "cloudfront" in headers.get("via", "").lower():
            tech.add("AWS CloudFront")
        if "x-vercel-id" in headers:
            tech.add("Vercel")
        if "x-nf-request-id" in headers:
            tech.add("Netlify")
        if "x-shopify-stage" in headers or "cdn.shopify.com" in html:
            tech.add("Shopify")
        if "wp-content" in html or "wp-includes" in html:
            tech.add("WordPress")
        if "__next_data__" in html.lower() or "/_next/static" in html:
            tech.add("Next.js")
        if "ng-version" in html:
            tech.add("Angular")
        if "data-reactroot" in html or "react-dom" in html.lower():
            tech.add("React")
        if "nuxt" in html.lower() and "__nuxt__" in html.lower():
            tech.add("Nuxt.js")
        if "wixstatic.com" in html:
            tech.add("Wix")
        if "vteximg.com.br" in html or "vtex" in headers.get("x-vtex-cache-status", "").lower():
            tech.add("VTEX")

        redirects = [str(r.url) for r in resp.history] + [str(resp.url)]

        return {
            "status": "success",
            "final_url": str(resp.url),
            "status_code": resp.status_code,
            "redirect_chain": redirects,
            "security_score": score,
            "security_grade": grade,
            "security_headers": {k: bool(v) for k, v in sec_headers.items()},
            "missing_headers": [k for k, v in sec_headers.items() if not v],
            "technologies": sorted(tech)[:20],
        }
    except Exception as exc:
        logger.debug(f"[Argos HttpSec] Falha em '{target}': {exc}")
        return {"status": "error", "error": str(exc), "technologies": [], "security_headers": {}}


# =============================================================================
# 3. RDAP Global (Domínios e IPs) + GeoIP / ASN / CIDR
# =============================================================================

async def lookup_global_rdap(target: str, kind: str = "domain") -> dict[str, Any]:
    """Consulta RDAP oficial via IANA/rdap.org (ou rdap.registro.br para .br)."""
    clean = re.sub(r"^https?://", "", (target or "").strip().lower()).split("/")[0].removeprefix("www.")
    if not clean:
        return {"status": "invalid", "target": clean}

    if kind == "domain" and clean.endswith(".br"):
        rdap_url = f"https://rdap.registro.br/domain/{clean}"
    elif kind == "ip":
        rdap_url = f"https://rdap.org/ip/{clean}"
    else:
        rdap_url = f"https://rdap.org/domain/{clean}"

    try:
        async with httpx.AsyncClient(timeout=8.0, follow_redirects=True, verify=False, headers=DEFAULT_HEADERS) as client:
            resp = await client.get(rdap_url)
            if resp.status_code != 200:
                return {"status": f"http_{resp.status_code}", "target": clean, "domain": clean}
            data = resp.json()

        owner_name = ""
        owner_doc = ""
        owner_email = ""
        registrar = ""

        for ent in data.get("entities") or []:
            roles = ent.get("roles") or []
            for pid in ent.get("publicIds") or []:
                if pid.get("identifier") and not owner_doc:
                    owner_doc = str(pid["identifier"])

            vcard = ent.get("vcardArray")
            fn_val = ""
            em_val = ""
            if isinstance(vcard, list) and len(vcard) > 1:
                for field in vcard[1]:
                    if isinstance(field, list) and len(field) >= 4:
                        if field[0] == "fn":
                            fn_val = str(field[3])
                        elif field[0] == "email":
                            em_val = str(field[3]).lower()

            if "registrar" in roles and fn_val and not registrar:
                registrar = fn_val
            if ("registrant" in roles or "administrative" in roles or not owner_name) and fn_val:
                if "registrar" not in roles or not owner_name:
                    owner_name = fn_val
            if em_val and not owner_email:
                owner_email = em_val

        nameservers = [
            ns.get("ldhName", "").lower()
            for ns in (data.get("nameservers") or [])
            if ns.get("ldhName")
        ]
        events = {
            ev.get("eventAction"): ev.get("eventDate")
            for ev in (data.get("events") or [])
            if ev.get("eventAction")
        }
        doc_digits = re.sub(r"\D", "", owner_doc)

        return {
            "status": "success",
            "kind": kind,
            "domain": clean,
            "handle": data.get("handle") or "",
            "name": data.get("name") or clean,
            "country": data.get("country") or "",
            "registrar": registrar,
            "owner_name": owner_name or data.get("name") or "",
            "owner_document": owner_doc,
            "owner_cnpj_digits": doc_digits if len(doc_digits) == 14 else "",
            "owner_email": owner_email,
            "nameservers": nameservers[:10],
            "statuses": (data.get("status") or [])[:8],
            "created_at": events.get("registration"),
            "changed_at": events.get("last changed"),
            "expires_at": events.get("expiration"),
            "start_address": data.get("startAddress"),
            "end_address": data.get("endAddress"),
            "ip_version": data.get("ipVersion"),
        }
    except Exception as exc:
        logger.debug(f"[Argos RDAP] Falha para '{clean}': {exc}")
        return {"status": "error", "domain": clean, "error": str(exc)}


async def lookup_ip_geo_asn(ip_str: str) -> dict[str, Any]:
    """Consulta GeoIP, ASN, ISP, Reverse DNS (PTR) e RDAP para endereços IPv4 ou IPv6."""
    clean_ip = (ip_str or "").strip()
    try:
        ip_obj = ipaddress.ip_address(clean_ip)
    except ValueError:
        return {"status": "invalid", "ip": clean_ip, "error": "Endereço IP inválido."}

    if ip_obj.is_private or ip_obj.is_loopback or ip_obj.is_reserved or ip_obj.is_link_local:
        return {
            "status": "private_ip",
            "ip": clean_ip,
            "version": f"IPv{ip_obj.version}",
            "is_private": True,
            "classification": "Rede Privada / Reservada (RFC 1918 / Loopback)",
        }

    ptr_task = reverse_dns_lookup(clean_ip)
    rdap_task = lookup_global_rdap(clean_ip, kind="ip")

    async def _fetch_ipwho() -> dict[str, Any]:
        try:
            async with httpx.AsyncClient(timeout=7.0, verify=False, headers=DEFAULT_HEADERS) as client:
                r = await client.get(f"https://ipwho.is/{urllib.parse.quote(clean_ip)}")
                if r.status_code == 200:
                    d = r.json()
                    if d.get("success", True):
                        conn = d.get("connection") or {}
                        return {
                            "country": d.get("country"),
                            "country_code": d.get("country_code"),
                            "region": d.get("region"),
                            "city": d.get("city"),
                            "latitude": d.get("latitude"),
                            "longitude": d.get("longitude"),
                            "timezone": (d.get("timezone") or {}).get("id"),
                            "asn": f"AS{conn.get('asn')}" if conn.get("asn") else None,
                            "org": conn.get("org") or conn.get("isp"),
                            "isp": conn.get("isp"),
                            "domain": conn.get("domain"),
                        }
        except Exception as exc:
            logger.debug(f"[Argos GeoIP] ipwho.is falhou para {clean_ip}: {exc}")
        return {}

    ptr_res, rdap_res, geo_res = await asyncio.gather(ptr_task, rdap_task, _fetch_ipwho(), return_exceptions=True)
    geo = geo_res if isinstance(geo_res, dict) else {}
    rdap = rdap_res if isinstance(rdap_res, dict) else {}
    ptr = ptr_res if isinstance(ptr_res, str) else None

    lat = geo.get("latitude")
    lon = geo.get("longitude")
    return {
        "status": "success",
        "ip": clean_ip,
        "version": f"IPv{ip_obj.version}",
        "is_private": False,
        "reverse_dns": ptr,
        "country": geo.get("country") or rdap.get("country") or "",
        "country_code": geo.get("country_code") or rdap.get("country") or "",
        "region": geo.get("region") or "",
        "city": geo.get("city") or "",
        "latitude": lat,
        "longitude": lon,
        "timezone": geo.get("timezone") or "",
        "asn": geo.get("asn"),
        "org": geo.get("org") or rdap.get("owner_name") or "",
        "isp": geo.get("isp") or "",
        "org_domain": geo.get("domain") or "",
        "network_range": (
            f"{rdap.get('start_address')} - {rdap.get('end_address')}"
            if rdap.get("start_address") and rdap.get("end_address")
            else None
        ),
        "rdap_handle": rdap.get("handle"),
        "maps_url": f"https://www.openstreetmap.org/?mlat={lat}&mlon={lon}#map=11/{lat}/{lon}" if lat and lon else None,
        "external_links": {
            "shodan": f"https://www.shodan.io/host/{clean_ip}",
            "censys": f"https://search.censys.io/hosts/{clean_ip}",
            "virustotal": f"https://www.virustotal.com/gui/ip-address/{clean_ip}",
            "abuseipdb": f"https://www.abuseipdb.com/check/{clean_ip}",
            "bgpview": f"https://bgp.he.net/ip/{clean_ip}",
        },
    }


async def lookup_asn_or_cidr(query: str) -> dict[str, Any]:
    """Investiga Autonomous Systems (AS15169) ou blocos CIDR (8.8.8.0/24) via RIPEstat Open API."""
    q = (query or "").strip().upper()
    asn_match = re.match(r"^AS(\d{1,10})$", q)

    if asn_match:
        asn_num = asn_match.group(1)
        asn_tag = f"AS{asn_num}"
        holder = ""
        announced_prefixes: list[str] = []
        block_desc = ""
        try:
            async with httpx.AsyncClient(timeout=8.0, verify=False, headers=DEFAULT_HEADERS) as client:
                ov_resp, pf_resp = await asyncio.gather(
                    client.get(f"https://stat.ripe.net/data/as-overview/data.json?resource={asn_tag}"),
                    client.get(f"https://stat.ripe.net/data/announced-prefixes/data.json?resource={asn_tag}"),
                    return_exceptions=True,
                )
                if isinstance(ov_resp, httpx.Response) and ov_resp.status_code == 200:
                    ov = ov_resp.json().get("data") or {}
                    holder = ov.get("holder") or ""
                    block_desc = (ov.get("block") or {}).get("desc") or ""
                if isinstance(pf_resp, httpx.Response) and pf_resp.status_code == 200:
                    pfs = (pf_resp.json().get("data") or {}).get("prefixes") or []
                    announced_prefixes = [p.get("prefix") for p in pfs if p.get("prefix")][:30]
        except Exception as exc:
            logger.debug(f"[Argos ASN] Erro RIPEstat para {asn_tag}: {exc}")

        return {
            "status": "success",
            "kind": "asn",
            "resource": asn_tag,
            "asn_number": int(asn_num),
            "holder": holder or "Não identificado",
            "rir_block": block_desc,
            "announced_prefixes": announced_prefixes,
            "total_prefixes_returned": len(announced_prefixes),
            "external_links": {
                "he_bgp": f"https://bgp.he.net/{asn_tag}",
                "peeringdb": f"https://www.peeringdb.com/asn/{asn_num}",
                "ripestat": f"https://stat.ripe.net/{asn_tag}",
            },
        }

    # CIDR
    try:
        net = ipaddress.ip_network(query.strip(), strict=False)
    except ValueError:
        return {"status": "invalid", "resource": query, "error": "ASN ou CIDR inválido."}

    origin_asns: list[str] = []
    holder = ""
    try:
        async with httpx.AsyncClient(timeout=8.0, verify=False, headers=DEFAULT_HEADERS) as client:
            r = await client.get(f"https://stat.ripe.net/data/prefix-overview/data.json?resource={urllib.parse.quote(str(net))}")
            if r.status_code == 200:
                d = r.json().get("data") or {}
                for a in d.get("asns") or []:
                    if a.get("asn"):
                        origin_asns.append(f"AS{a['asn']}")
                    if a.get("holder") and not holder:
                        holder = a["holder"]
    except Exception:
        pass

    return {
        "status": "success",
        "kind": "cidr",
        "resource": str(net),
        "version": f"IPv{net.version}",
        "network_address": str(net.network_address),
        "broadcast_address": str(net.broadcast_address),
        "netmask": str(net.netmask),
        "prefix_length": net.prefixlen,
        "total_addresses": net.num_addresses,
        "is_private": net.is_private,
        "origin_asns": origin_asns,
        "holder": holder,
        "external_links": {
            "ripestat": f"https://stat.ripe.net/{urllib.parse.quote(str(net))}",
            "shodan": f"https://www.shodan.io/search?query=net%3A{urllib.parse.quote(str(net))}",
        },
    }


# =============================================================================
# 4. Inteligência de Carteiras Cripto (BTC, ETH/EVM, TRX, SOL)
# =============================================================================

async def lookup_crypto_wallet(address: str) -> dict[str, Any]:
    """Detecta blockchain e consulta saldo, transações e tipo de endereço (EOA/Contrato)
    em APIs públicas e RPCs open-source sem necessidade de API key.
    """
    addr = (address or "").strip()
    if addr.lower().startswith("sol:"):
        addr = addr[4:].strip()
        chain = "solana"
    elif re.match(r"^0x[a-fA-F0-9]{40}$", addr):
        chain = "ethereum"
    elif re.match(r"^(?:1[a-km-zA-HJ-NP-Z1-9]{25,34}|3[a-km-zA-HJ-NP-Z1-9]{25,34}|bc1[ac-hj-np-z02-9]{11,71})$", addr):
        chain = "bitcoin"
    elif re.match(r"^T[1-9A-HJ-NP-Za-km-z]{33}$", addr):
        chain = "tron"
    else:
        return {"status": "invalid", "address": addr, "error": "Formato de carteira cripto não reconhecido."}

    result: dict[str, Any] = {
        "status": "success",
        "blockchain": chain,
        "address": addr,
        "balance": None,
        "unit": "",
        "tx_count": None,
        "is_contract": False,
        "recent_txs": [],
        "external_links": {},
    }

    try:
        async with httpx.AsyncClient(timeout=8.0, verify=False, headers=DEFAULT_HEADERS) as client:
            if chain == "bitcoin":
                result["unit"] = "BTC"
                result["external_links"] = {
                    "mempool": f"https://mempool.space/address/{addr}",
                    "blockstream": f"https://blockstream.info/address/{addr}",
                    "blockchain_com": f"https://www.blockchain.com/explorer/addresses/btc/{addr}",
                    "oxt": f"https://oxt.me/address/{addr}",
                }
                resp = await client.get(f"https://mempool.space/api/address/{addr}")
                if resp.status_code == 200:
                    d = resp.json()
                    cs = d.get("chain_stats") or {}
                    funded = int(cs.get("funded_txo_sum") or 0)
                    spent = int(cs.get("spent_txo_sum") or 0)
                    bal_sats = funded - spent
                    result["balance"] = round(bal_sats / 1e8, 8)
                    result["balance_sats"] = bal_sats
                    result["total_received_btc"] = round(funded / 1e8, 8)
                    result["total_sent_btc"] = round(spent / 1e8, 8)
                    result["tx_count"] = int(cs.get("tx_count") or 0)

                tx_resp = await client.get(f"https://mempool.space/api/address/{addr}/txs")
                if tx_resp.status_code == 200:
                    txs = tx_resp.json()
                    if isinstance(txs, list):
                        result["recent_txs"] = [
                            {
                                "txid": t.get("txid"),
                                "confirmed": bool((t.get("status") or {}).get("confirmed")),
                                "block_time": (t.get("status") or {}).get("block_time"),
                                "fee_sats": t.get("fee"),
                            }
                            for t in txs[:8]
                        ]

            elif chain == "ethereum":
                result["unit"] = "ETH"
                result["external_links"] = {
                    "etherscan": f"https://etherscan.io/address/{addr}",
                    "blockscan_multichain": f"https://blockscan.com/address/{addr}",
                    "arkham": f"https://platform.arkhamintelligence.com/explorer/address/{addr}",
                    "debank": f"https://debank.com/profile/{addr}",
                }
                rpc_urls = ["https://ethereum-rpc.publicnode.com", "https://cloudflare-eth.com"]
                batch_payload = [
                    {"jsonrpc": "2.0", "id": 1, "method": "eth_getBalance", "params": [addr, "latest"]},
                    {"jsonrpc": "2.0", "id": 2, "method": "eth_getTransactionCount", "params": [addr, "latest"]},
                    {"jsonrpc": "2.0", "id": 3, "method": "eth_getCode", "params": [addr, "latest"]},
                ]
                for rpc in rpc_urls:
                    try:
                        r = await client.post(rpc, json=batch_payload)
                        if r.status_code == 200:
                            items = r.json()
                            if isinstance(items, list):
                                by_id = {it.get("id"): it.get("result") for it in items if isinstance(it, dict)}
                                if by_id.get(1):
                                    wei = int(by_id[1], 16)
                                    result["balance"] = round(wei / 1e18, 6)
                                if by_id.get(2):
                                    result["tx_count"] = int(by_id[2], 16)
                                if by_id.get(3):
                                    result["is_contract"] = by_id[3] not in ("0x", "0x0", "")
                                break
                    except Exception:
                        continue

            elif chain == "tron":
                result["unit"] = "TRX"
                result["external_links"] = {
                    "tronscan": f"https://tronscan.org/#/address/{addr}",
                    "oklink": f"https://www.oklink.com/trx/address/{addr}",
                }
                r = await client.get(f"https://api.trongrid.io/v1/accounts/{addr}")
                if r.status_code == 200:
                    arr = r.json().get("data") or []
                    if arr:
                        acc = arr[0]
                        result["balance"] = round(int(acc.get("balance") or 0) / 1e6, 6)
                        result["trc20_tokens_count"] = len(acc.get("trc20") or [])
                        result["create_time"] = acc.get("create_time")

            elif chain == "solana":
                result["unit"] = "SOL"
                result["external_links"] = {
                    "solscan": f"https://solscan.io/account/{addr}",
                    "solana_fm": f"https://solana.fm/address/{addr}",
                }
                r = await client.post(
                    "https://api.mainnet-beta.solana.com",
                    json={"jsonrpc": "2.0", "id": 1, "method": "getBalance", "params": [addr]},
                )
                if r.status_code == 200:
                    val = ((r.json().get("result") or {}).get("value"))
                    if val is not None:
                        result["balance"] = round(int(val) / 1e9, 6)
    except Exception as exc:
        logger.debug(f"[Argos Crypto] Falha ao consultar {chain}/{addr}: {exc}")
        result["warning"] = f"Consulta on-chain indisponível no momento ({exc}); links de exploradores preservados."

    return result


# =============================================================================
# 5. Inteligência de Hashes de Arquivo / Malware (CIRCL, MalwareBazaar, ThreatFox)
# =============================================================================

async def lookup_file_hash_intel(file_hash: str) -> dict[str, Any]:
    """Classifica hashes MD5, SHA-1 ou SHA-256 usando fontes abertas de Threat Intel:
    CIRCL Hashlookup (NSRL), MalwareBazaar (abuse.ch) e ThreatFox (abuse.ch).
    """
    h = (file_hash or "").strip().lower()
    algo_map = {32: "md5", 40: "sha1", 64: "sha256"}
    algo = algo_map.get(len(h))
    if not algo or not re.match(r"^[a-f0-9]+$", h):
        return {"status": "invalid", "hash": h, "error": "Hash deve ser MD5 (32), SHA-1 (40) ou SHA-256 (64) hexadecimal."}

    verdict = "UNKNOWN"
    known_good: Optional[dict[str, Any]] = None
    malware_sample: Optional[dict[str, Any]] = None
    threatfox_iocs: list[dict[str, Any]] = []

    async with httpx.AsyncClient(timeout=8.0, verify=False, headers=DEFAULT_HEADERS) as client:
        async def _circl() -> Optional[dict[str, Any]]:
            try:
                r = await client.get(f"https://hashlookup.circl.lu/lookup/{algo}/{h}")
                if r.status_code == 200:
                    d = r.json()
                    if d.get("FileName") or d.get("ProductName"):
                        return {
                            "file_name": d.get("FileName"),
                            "product_name": (d.get("ProductCode") or {}).get("ProductName") if isinstance(d.get("ProductCode"), dict) else d.get("ProductName"),
                            "source": d.get("source") or "CIRCL NSRL",
                            "trust_score": d.get("hashlookup:trust"),
                        }
            except Exception:
                pass
            return None

        async def _malwarebazaar() -> Optional[dict[str, Any]]:
            try:
                r = await client.post("https://mb-api.abuse.ch/api/v1/", data={"query": "get_info", "hash": h})
                if r.status_code == 200:
                    d = r.json()
                    if d.get("query_status") == "ok" and d.get("data"):
                        s = d["data"][0]
                        return {
                            "sha256": s.get("sha256_hash"),
                            "md5": s.get("md5_hash"),
                            "file_name": s.get("file_name"),
                            "file_type": s.get("file_type_mime") or s.get("file_type"),
                            "signature": s.get("signature"),
                            "first_seen": s.get("first_seen"),
                            "delivery_method": s.get("delivery_method"),
                            "tags": s.get("tags") or [],
                            "reporter": s.get("reporter"),
                        }
            except Exception:
                pass
            return None

        async def _threatfox() -> list[dict[str, Any]]:
            try:
                r = await client.post("https://threatfox-api.abuse.ch/api/v1/", json={"query": "search_hash", "hash": h})
                if r.status_code == 200:
                    d = r.json()
                    if d.get("query_status") == "ok" and isinstance(d.get("data"), list):
                        return [
                            {
                                "ioc": it.get("ioc"),
                                "threat_type": it.get("threat_type_desc") or it.get("threat_type"),
                                "malware": it.get("malware_printable") or it.get("malware"),
                                "confidence": it.get("confidence_level"),
                                "first_seen": it.get("first_seen"),
                                "tags": it.get("tags") or [],
                            }
                            for it in d["data"][:8]
                        ]
            except Exception:
                pass
            return []

        c_res, mb_res, tf_res = await asyncio.gather(_circl(), _malwarebazaar(), _threatfox(), return_exceptions=True)
        if isinstance(c_res, dict):
            known_good = c_res
        if isinstance(mb_res, dict):
            malware_sample = mb_res
        if isinstance(tf_res, list):
            threatfox_iocs = tf_res

    if malware_sample or threatfox_iocs:
        verdict = "MALICIOUS"
    elif known_good:
        verdict = "KNOWN_GOOD"

    return {
        "status": "success",
        "hash": h,
        "algorithm": algo.upper(),
        "verdict": verdict,
        "known_good": known_good,
        "malware_bazaar": malware_sample,
        "threatfox_iocs": threatfox_iocs,
        "external_links": {
            "virustotal": f"https://www.virustotal.com/gui/file/{h}",
            "malwarebazaar": f"https://bazaar.abuse.ch/sample/{h}/",
            "hybrid_analysis": f"https://www.hybrid-analysis.com/search?query={h}",
            "circl_hashlookup": f"https://hashlookup.circl.lu/lookup/{algo}/{h}",
        },
    }


# =============================================================================
# 6. Inteligência de Vulnerabilidades CVE (CIRCL/NVD + EPSS)
# =============================================================================

async def lookup_cve_intel(cve_raw: str) -> dict[str, Any]:
    """Consulta metadados oficiais de CVE (descrição, CVSS, CWE, referências) + FIRST EPSS."""
    cve_id = (cve_raw or "").strip().upper()
    if not re.match(r"^CVE-\d{4}-\d{4,7}$", cve_id):
        return {"status": "invalid", "cve": cve_id, "error": "Formato CVE inválido (ex: CVE-2024-3094)."}

    summary = ""
    cvss_score: Optional[float] = None
    severity = "UNKNOWN"
    cwe = ""
    published = ""
    references: list[str] = []
    epss_score: Optional[float] = None
    epss_percentile: Optional[float] = None

    async with httpx.AsyncClient(timeout=9.0, verify=False, headers=DEFAULT_HEADERS) as client:
        async def _nvd_or_circl() -> None:
            nonlocal summary, cvss_score, severity, cwe, published, references
            # 1. CIRCL CVE API (rápido e aberto)
            try:
                r = await client.get(f"https://cve.circl.lu/api/cve/{cve_id}")
                if r.status_code == 200:
                    d = r.json()
                    if isinstance(d, dict):
                        # CVE 5.0 JSON (cna) ou legado
                        cna = ((d.get("containers") or {}).get("cna")) or {}
                        descs = cna.get("descriptions") or []
                        if descs:
                            summary = descs[0].get("value") or ""
                        elif d.get("summary"):
                            summary = d["summary"]

                        metrics = cna.get("metrics") or []
                        for m in metrics:
                            for key in ("cvssV3_1", "cvssV3_0", "cvssV4_0", "cvssV2_0"):
                                if key in m and isinstance(m[key], dict):
                                    cvss_score = m[key].get("baseScore")
                                    severity = m[key].get("baseSeverity") or severity
                                    break
                            if cvss_score is not None:
                                break
                        if cvss_score is None and d.get("cvss") is not None:
                            cvss_score = float(d["cvss"])

                        pt = cna.get("problemTypes") or []
                        if pt and pt[0].get("descriptions"):
                            cwe = pt[0]["descriptions"][0].get("cweId") or pt[0]["descriptions"][0].get("description") or ""
                        elif d.get("cwe"):
                            cwe = str(d["cwe"])

                        published = (d.get("cveMetadata") or {}).get("datePublished") or d.get("Published") or ""
                        refs = cna.get("references") or d.get("references") or []
                        for ref in refs[:10]:
                            if isinstance(ref, dict) and ref.get("url"):
                                references.append(ref["url"])
                            elif isinstance(ref, str):
                                references.append(ref)
                        if summary:
                            return
            except Exception:
                pass

            # 2. Fallback NVD 2.0 API
            try:
                r2 = await client.get(f"https://services.nvd.nist.gov/rest/json/cves/2.0?cveId={cve_id}")
                if r2.status_code == 200:
                    vulns = r2.json().get("vulnerabilities") or []
                    if vulns:
                        cve_obj = vulns[0].get("cve") or {}
                        descs = cve_obj.get("descriptions") or []
                        if descs:
                            summary = descs[0].get("value") or ""
                        published = cve_obj.get("published") or ""
                        m = cve_obj.get("metrics") or {}
                        for k in ("cvssMetricV31", "cvssMetricV30", "cvssMetricV2"):
                            if m.get(k):
                                cd = m[k][0].get("cvssData") or {}
                                cvss_score = cd.get("baseScore")
                                severity = cd.get("baseSeverity") or m[k][0].get("baseSeverity") or severity
                                break
                        for ref in (cve_obj.get("references") or [])[:10]:
                            if ref.get("url"):
                                references.append(ref["url"])
            except Exception:
                pass

        async def _epss() -> None:
            nonlocal epss_score, epss_percentile
            try:
                r = await client.get(f"https://api.first.org/data/v1/epss?cve={cve_id}")
                if r.status_code == 200:
                    arr = r.json().get("data") or []
                    if arr:
                        epss_score = round(float(arr[0].get("epss", 0)) * 100, 2)
                        epss_percentile = round(float(arr[0].get("percentile", 0)) * 100, 2)
            except Exception:
                pass

        await asyncio.gather(_nvd_or_circl(), _epss(), return_exceptions=True)

    if severity == "UNKNOWN" and cvss_score is not None:
        severity = "CRITICAL" if cvss_score >= 9.0 else ("HIGH" if cvss_score >= 7.0 else ("MEDIUM" if cvss_score >= 4.0 else "LOW"))

    return {
        "status": "success",
        "cve": cve_id,
        "summary": summary or "Detalhes completos disponíveis na NVD / MITRE.",
        "cvss_score": cvss_score,
        "severity": severity,
        "cwe": cwe,
        "published": published,
        "epss_probability_pct": epss_score,
        "epss_percentile": epss_percentile,
        "references": references[:10],
        "external_links": {
            "nvd": f"https://nvd.nist.gov/vuln/detail/{cve_id}",
            "mitre": f"https://cve.mitre.org/cgi-bin/cvename.cgi?name={cve_id}",
            "github_poc": f"https://github.com/search?q={cve_id}&type=repositories",
            "exploit_db": f"https://www.exploit-db.com/search?cve={cve_id.replace('CVE-', '')}",
        },
    }


# =============================================================================
# 7. Geointeligência (Coordenadas GPS & CEP Brasileiro)
# =============================================================================

def build_geoint_links(lat: float, lon: float) -> dict[str, str]:
    """Gera links diretos de satélite, Street View, sombras solares (SunCalc) e mapas abertos."""
    return {
        "openstreetmap": f"https://www.openstreetmap.org/?mlat={lat}&mlon={lon}#map=16/{lat}/{lon}",
        "google_maps": f"https://www.google.com/maps/search/?api=1&query={lat},{lon}",
        "google_satellite": f"https://www.google.com/maps/@{lat},{lon},18z/data=!3m1!1e3",
        "google_streetview": f"https://www.google.com/maps/@?api=1&map_action=pano&viewpoint={lat},{lon}",
        "suncalc": f"https://www.suncalc.org/#/{lat},{lon},16/null/null/1/0",
        "mapillary": f"https://www.mapillary.com/app/?lat={lat}&lng={lon}&z=16",
        "wikimapia": f"https://wikimapia.org/#lang=pt&lat={lat}&lon={lon}&z=16&m=w",
    }


async def lookup_coordinates(lat: float, lon: float) -> dict[str, Any]:
    """Geocodificação reversa via OpenStreetMap Nominatim + Links GEOINT."""
    if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
        return {"status": "invalid", "error": "Coordenadas fora do intervalo geográfico (-90..90, -180..180)."}

    display_name = ""
    address_parts: dict[str, Any] = {}
    try:
        async with httpx.AsyncClient(timeout=8.0, verify=False, headers={
            "User-Agent": "ArgosOSINT/2.0 (Open-Source Geospatial Investigator)",
            "Accept": "application/json",
        }) as client:
            r = await client.get(
                f"https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat={lat}&lon={lon}&addressdetails=1"
            )
            if r.status_code == 200:
                d = r.json()
                display_name = d.get("display_name") or ""
                address_parts = d.get("address") or {}
    except Exception as exc:
        logger.debug(f"[Argos GEOINT] Nominatim falhou: {exc}")

    return {
        "status": "success",
        "kind": "coordinates",
        "latitude": round(lat, 6),
        "longitude": round(lon, 6),
        "formatted_coords": f"{lat:.6f}, {lon:.6f}",
        "display_name": display_name,
        "city": address_parts.get("city") or address_parts.get("town") or address_parts.get("municipality") or "",
        "state": address_parts.get("state") or "",
        "country": address_parts.get("country") or "",
        "postcode": address_parts.get("postcode") or "",
        "road": address_parts.get("road") or "",
        "suburb": address_parts.get("suburb") or address_parts.get("neighbourhood") or "",
        "geoint_links": build_geoint_links(lat, lon),
    }


async def lookup_cep_br(cep_raw: str) -> dict[str, Any]:
    """Consulta CEP brasileiro via BrasilAPI v2 (com coordenadas) e fallback ViaCEP."""
    digits = re.sub(r"\D", "", cep_raw or "")
    if len(digits) != 8:
        return {"status": "invalid", "cep": cep_raw, "error": "CEP deve conter 8 dígitos."}

    fmt_cep = f"{digits[:5]}-{digits[5:]}"
    try:
        async with httpx.AsyncClient(timeout=8.0, verify=False, headers=DEFAULT_HEADERS) as client:
            r = await client.get(f"https://brasilapi.com.br/api/cep/v2/{digits}")
            if r.status_code == 200:
                d = r.json()
                coords = (d.get("location") or {}).get("coordinates") or {}
                lat = float(coords["latitude"]) if coords.get("latitude") else None
                lon = float(coords["longitude"]) if coords.get("longitude") else None
                full = ", ".join(filter(None, [d.get("street"), d.get("neighborhood"), f"{d.get('city')}-{d.get('state')}", fmt_cep]))
                return {
                    "status": "success",
                    "kind": "cep",
                    "source": "BrasilAPI v2",
                    "cep": fmt_cep,
                    "road": d.get("street") or "",
                    "suburb": d.get("neighborhood") or "",
                    "city": d.get("city") or "",
                    "state": d.get("state") or "",
                    "country": "Brasil",
                    "display_name": full,
                    "latitude": lat,
                    "longitude": lon,
                    "geoint_links": build_geoint_links(lat, lon) if lat is not None and lon is not None else {
                        "google_maps": f"https://www.google.com/maps/search/?api=1&query={urllib.parse.quote(full)}",
                        "openstreetmap": f"https://www.openstreetmap.org/search?query={urllib.parse.quote(full)}",
                    },
                }

            r2 = await client.get(f"https://viacep.com.br/ws/{digits}/json/")
            if r2.status_code == 200:
                d2 = r2.json()
                if not d2.get("erro"):
                    full = ", ".join(filter(None, [d2.get("logradouro"), d2.get("bairro"), f"{d2.get('localidade')}-{d2.get('uf')}", fmt_cep]))
                    return {
                        "status": "success",
                        "kind": "cep",
                        "source": "ViaCEP",
                        "cep": fmt_cep,
                        "road": d2.get("logradouro") or "",
                        "suburb": d2.get("bairro") or "",
                        "city": d2.get("localidade") or "",
                        "state": d2.get("uf") or "",
                        "ddd": d2.get("ddd") or "",
                        "ibge": d2.get("ibge") or "",
                        "country": "Brasil",
                        "display_name": full,
                        "geoint_links": {
                            "google_maps": f"https://www.google.com/maps/search/?api=1&query={urllib.parse.quote(full)}",
                            "openstreetmap": f"https://www.openstreetmap.org/search?query={urllib.parse.quote(full)}",
                        },
                    }
    except Exception as exc:
        logger.debug(f"[Argos CEP] Erro ao consultar CEP {fmt_cep}: {exc}")
        return {"status": "error", "cep": fmt_cep, "error": str(exc)}

    return {"status": "not_found", "cep": fmt_cep}


# =============================================================================
# 8. Decodificadores Técnicos (MAC OUI, JWT Offline, Telefone Internacional)
# =============================================================================

async def lookup_mac_address(mac_raw: str) -> dict[str, Any]:
    """Analisa endereço MAC (Unicast/Multicast, Local/Randomized, Fabricante OUI)."""
    hex_digits = re.sub(r"[^0-9a-fA-F]", "", mac_raw or "").upper()
    if len(hex_digits) != 12:
        return {"status": "invalid", "mac": mac_raw, "error": "Endereço MAC inválido."}

    colon_mac = ":".join(hex_digits[i:i + 2] for i in range(0, 12, 2))
    oui = colon_mac[:8]
    first_byte = int(hex_digits[:2], 16)
    is_multicast = bool(first_byte & 0x01)
    is_locally_administered = bool(first_byte & 0x02)

    vendor = COMMON_OUI_VENDORS.get(oui, "")
    if not vendor and not is_locally_administered:
        try:
            async with httpx.AsyncClient(timeout=5.0, verify=False, headers=DEFAULT_HEADERS) as client:
                r = await client.get(f"https://api.macvendors.com/{urllib.parse.quote(colon_mac)}")
                if r.status_code == 200 and r.text.strip():
                    vendor = r.text.strip()[:120]
        except Exception:
            pass

    if not vendor:
        vendor = "Endereço Aleatório / Privado (iOS/Android/Windows MAC Randomization)" if is_locally_administered else "Fabricante não mapeado (OUI público)"

    return {
        "status": "success",
        "kind": "mac",
        "mac": colon_mac,
        "oui_prefix": oui,
        "vendor": vendor,
        "transmission_type": "Multicast" if is_multicast else "Unicast",
        "administration": "Localmente Administrado (Privado / Randomizado)" if is_locally_administered else "Universalmente Administrado (IEEE OUI)",
        "is_randomized_likely": is_locally_administered,
    }


def decode_jwt_token(token_raw: str) -> dict[str, Any]:
    """Decodifica JWT (JSON Web Token) 100% offline para auditoria de claims, expiração e riscos OPSEC."""
    tok = (token_raw or "").strip()
    parts = tok.split(".")
    if len(parts) != 3:
        return {"status": "invalid", "error": "Token JWT deve conter 3 segmentos (header.payload.signature)."}

    def _b64json(seg: str) -> dict[str, Any]:
        padded = seg + "=" * (-len(seg) % 4)
        raw = base64.urlsafe_b64decode(padded.encode("ascii"))
        return json.loads(raw.decode("utf-8"))

    try:
        header = _b64json(parts[0])
        payload = _b64json(parts[1])
    except Exception as exc:
        return {"status": "invalid", "error": f"Falha ao decodificar JWT: {exc}"}

    warnings: list[str] = []
    alg = str(header.get("alg") or "")
    if alg.lower() == "none" or not parts[2]:
        warnings.append("CRÍTICO: Algoritmo 'none' ou assinatura ausente (risco de forjamento de token).")
    if alg.upper().startswith("HS"):
        warnings.append(f"Assinatura simétrica ({alg}): suscetível a brute-force offline se o segredo for fraco.")

    now_ts = datetime.now(timezone.utc).timestamp()
    exp_ts = payload.get("exp")
    iat_ts = payload.get("iat")
    is_expired = None
    exp_iso = None
    iat_iso = None
    if isinstance(exp_ts, (int, float)):
        is_expired = now_ts > exp_ts
        exp_iso = datetime.fromtimestamp(exp_ts, tz=timezone.utc).isoformat()
    if isinstance(iat_ts, (int, float)):
        iat_iso = datetime.fromtimestamp(iat_ts, tz=timezone.utc).isoformat()

    sensitive_keys = [k for k in payload.keys() if k.lower() in {"email", "phone", "cpf", "cnpj", "password", "secret", "admin", "role", "roles", "scope", "scopes", "permissions", "ip"}]
    if sensitive_keys:
        warnings.append(f"Claims sensíveis/PII expostas no payload (Base64 sem criptografia): {', '.join(sensitive_keys)}")

    # Extrai entidades pivotáveis do payload (email, iss, sub)
    pivots: list[str] = []
    for k in ("email", "iss", "sub", "upn", "preferred_username"):
        v = payload.get(k)
        if isinstance(v, str) and len(v.strip()) >= 3:
            pivots.append(v.strip())

    return {
        "status": "success",
        "kind": "jwt",
        "algorithm": alg,
        "token_type": header.get("typ", "JWT"),
        "kid": header.get("kid"),
        "header": header,
        "payload": payload,
        "has_signature": bool(parts[2]),
        "issued_at": iat_iso,
        "expires_at": exp_iso,
        "is_expired": is_expired,
        "security_warnings": warnings,
        "extracted_pivots": sorted(set(pivots)),
    }


def enrich_phone_global(phone_raw: str) -> dict[str, Any]:
    """Parser global de números telefônicos com suporte a lib `phonenumbers` (E.164, país, operadora, fuso, tipo)."""
    try:
        import phonenumbers  # type: ignore
        from phonenumbers import carrier, geocoder, timezone as pn_tz, PhoneNumberType

        default_region = None if (phone_raw or "").strip().startswith("+") else "BR"
        parsed = phonenumbers.parse(phone_raw, default_region)
        if not phonenumbers.is_possible_number(parsed):
            return {}

        is_valid = phonenumbers.is_valid_number(parsed)
        e164 = phonenumbers.format_number(parsed, phonenumbers.PhoneNumberFormat.E164)
        intl = phonenumbers.format_number(parsed, phonenumbers.PhoneNumberFormat.INTERNATIONAL)
        nat = phonenumbers.format_number(parsed, phonenumbers.PhoneNumberFormat.NATIONAL)
        region_code = phonenumbers.region_code_for_number(parsed) or ""
        geo_desc = geocoder.description_for_number(parsed, "pt") or geocoder.description_for_number(parsed, "en") or ""
        carrier_name = carrier.name_for_number(parsed, "pt") or carrier.name_for_number(parsed, "en") or ""
        tzs = list(pn_tz.time_zones_for_number(parsed) or [])

        num_type = phonenumbers.number_type(parsed)
        type_labels = {
            PhoneNumberType.MOBILE: "Móvel (Celular / WhatsApp)",
            PhoneNumberType.FIXED_LINE: "Fixo / Comercial",
            PhoneNumberType.FIXED_LINE_OR_MOBILE: "Fixo ou Móvel",
            PhoneNumberType.VOIP: "VoIP / Virtual",
            PhoneNumberType.TOLL_FREE: "0800 / Gratuito",
            PhoneNumberType.PREMIUM_RATE: "Tarifa Premium",
            PhoneNumberType.SHARED_COST: "Custo Compartilhado",
        }
        return {
            "e164": e164,
            "international": intl,
            "national": nat,
            "country_code": str(parsed.country_code),
            "region_code": region_code,
            "geo_description": geo_desc,
            "carrier": carrier_name,
            "timezones": tzs,
            "line_type": type_labels.get(num_type, "Desconhecido"),
            "is_mobile": num_type in (PhoneNumberType.MOBILE, PhoneNumberType.FIXED_LINE_OR_MOBILE),
            "is_valid": is_valid,
        }
    except Exception:
        return {}


# =============================================================================
# 9. Enriquecimento Avançado de E-mail (MX/SPF/DMARC, Descartável, Keybase, OpenPGP)
# =============================================================================

async def enrich_email_passive(email: str) -> dict[str, Any]:
    """Executa verificações passivas complementares de e-mail: domínio descartável,
    MX/Provedor, SPF/DMARC, Keybase e chaves públicas OpenPGP.
    """
    clean = (email or "").strip().lower()
    if "@" not in clean:
        return {}
    local_part, domain = clean.split("@", 1)
    is_disposable = domain in DISPOSABLE_EMAIL_DOMAINS

    dns_task = resolve_full_dns(domain)

    async def _check_extra_services() -> list[dict[str, Any]]:
        extra: list[dict[str, Any]] = []
        async with httpx.AsyncClient(timeout=6.0, verify=False, headers=DEFAULT_HEADERS) as client:
            # OpenPGP Keyserver (keys.openpgp.org)
            try:
                r_pgp = await client.get(f"https://keys.openpgp.org/vks/v1/by-email/{urllib.parse.quote(clean)}")
                has_pgp = r_pgp.status_code == 200 and "BEGIN PGP PUBLIC KEY" in r_pgp.text
                extra.append({
                    "service": "OpenPGP Keyserver",
                    "category": "crypto_identity",
                    "exists": has_pgp,
                    "url": f"https://keys.openpgp.org/search?q={urllib.parse.quote(clean)}" if has_pgp else None,
                    "indicator": "Chave pública PGP indexada (evidência de identidade técnica)" if has_pgp else "Nenhuma chave PGP pública",
                })
            except Exception:
                pass

            # Keybase lookup by username hint
            try:
                r_kb = await client.get(f"https://keybase.io/_/api/1.0/user/lookup.json?usernames={urllib.parse.quote(local_part)}")
                kb_found = False
                if r_kb.status_code == 200:
                    them = r_kb.json().get("them") or []
                    kb_found = bool(them and them[0] is not None)
                extra.append({
                    "service": "Keybase Identity",
                    "category": "crypto_identity",
                    "exists": kb_found,
                    "url": f"https://keybase.io/{local_part}" if kb_found else None,
                    "indicator": f"Perfil criptográfico Keybase correlacionado (@{local_part})" if kb_found else "Sem correspondência direta",
                })
            except Exception:
                pass
        return extra

    dns_res, extra_services = await asyncio.gather(dns_task, _check_extra_services(), return_exceptions=True)
    dns_info = dns_res if isinstance(dns_res, dict) else {}
    sec = dns_info.get("email_security") or {}
    mx_records = dns_info.get("MX") or []

    return {
        "domain": domain,
        "is_disposable": is_disposable,
        "has_valid_mx": bool(mx_records),
        "mx_records": mx_records[:6],
        "mail_provider": sec.get("mail_provider") or "Desconhecido",
        "email_security": sec,
        "extra_services": extra_services if isinstance(extra_services, list) else [],
    }


# =============================================================================
# 10. Motor Profundo de Data Breaches, Leaks, Combos & Senhas (k-Anonymity)
# =============================================================================

DATA_CLASS_TRANSLATIONS: dict[str, str] = {
    "email addresses": "E-mails",
    "emails": "E-mails",
    "email": "E-mails",
    "passwords": "Senhas",
    "password": "Senhas",
    "usernames": "Usernames",
    "username": "Usernames",
    "names": "Nomes Completos",
    "name": "Nomes Completos",
    "phone numbers": "Telefones",
    "phone": "Telefones",
    "ip addresses": "Endereços IP",
    "ip": "Endereços IP",
    "physical addresses": "Endereços Físicos",
    "address": "Endereços Físicos",
    "dates of birth": "Datas de Nascimento",
    "dob": "Datas de Nascimento",
    "geographic locations": "Geolocalização",
    "employers": "Empregadores",
    "job titles": "Cargos",
    "social media profiles": "Perfis Sociais",
    "government issued ids": "Documentos Oficiais (CPF/RG)",
    "credit cards": "Cartões de Crédito",
    "security questions and answers": "Perguntas de Segurança",
    "user website urls": "URLs / Sites",
    "device information": "Dados de Dispositivo",
    "browser user agent details": "User-Agent",
}


def _translate_data_classes(raw_classes: list[str]) -> list[str]:
    out: list[str] = []
    for item in raw_classes:
        clean = str(item or "").strip()
        if not clean:
            continue
        mapped = DATA_CLASS_TRANSLATIONS.get(clean.lower(), clean)
        if mapped not in out:
            out.append(mapped)
    return out


def _mask_secret(secret: str) -> str:
    """Mascara senhas/credenciais vazadas em combos (OWASP / AppSec rule)."""
    s = str(secret or "").strip()
    if not s:
        return "***"
    if len(s) <= 3:
        return s[0] + "***"
    return f"{s[:2]}{'*' * min(len(s) - 3, 6)}{s[-1]}"


def build_breach_verification_portals(target: str, entity_type: str) -> list[dict[str, str]]:
    """Retorna guias acionáveis e links diretos para plataformas especializadas de Data Breach."""
    q_enc = urllib.parse.quote(target)
    dork_leak = urllib.parse.quote(f'"{target}" ("leak" OR "breach" OR "vazamento" OR "dump" OR "combo" OR site:pastebin.com)')
    gh_leak = urllib.parse.quote(f'"{target}"')
    portals = [
        {
            "name": "Have I Been Pwned (HIBP)",
            "category": "Base Global de Breaches",
            "url": f"https://haveibeenpwned.com/account/{q_enc}" if entity_type == "email" else "https://haveibeenpwned.com/",
            "how_to_use": "Referência mundial de incidentes corporativos verificados (Troy Hunt). Confirma exposição em grandes vazamentos e pastes.",
        },
        {
            "name": "Intelligence X (IntelX)",
            "category": "Darknet, Tor, Pastes & Stealer Logs",
            "url": f"https://intelx.io/?s={q_enc}",
            "how_to_use": "Pesquisa direta em arquivos históricos da darknet, buckets S3 expostos, logs de infostealers, dumps SQL e Pastebin.",
        },
        {
            "name": "HudsonRock Cavalier",
            "category": "Infostealer Malware Infections",
            "url": "https://www.hudsonrock.com/threat-intelligence-cybercrime-tools",
            "how_to_use": "Verifica se o computador do usuário/empresa foi infectado por malwares ladrões de sessão (RedLine, Lumma, Raccoon).",
        },
        {
            "name": "DeHashed",
            "category": "Motor de Credenciais & Combos",
            "url": f"https://dehashed.com/search?query={q_enc}",
            "how_to_use": "Busca cruzada por e-mail, username, IP, telefone, nome ou hash para localizar registros correlacionados.",
        },
        {
            "name": "LeakCheck",
            "category": "Indexador de Vazamentos",
            "url": "https://leakcheck.io/",
            "how_to_use": "Consulta rápida de e-mails, nomes de usuário e domínios corporativos vazados com data da origem.",
        },
        {
            "name": "GitHub Code & Commits Leak",
            "category": "Segredos & Credenciais em Código",
            "url": f"https://github.com/search?q={gh_leak}&type=code",
            "how_to_use": "Localiza chaves `.env`, senhas hardcoded, dumps de configuração e commits públicos contendo o alvo.",
        },
        {
            "name": "Google / DuckDuckGo Leak Dork",
            "category": "Dorking de Dumps & Pastes",
            "url": f"https://duckduckgo.com/?q={dork_leak}",
            "how_to_use": "Operador booleano avançado para encontrar menções em listas de vazamentos, fóruns e repositórios abertos.",
        },
    ]
    return portals


async def lookup_data_breaches_deep(target: str, entity_type: str = "email") -> dict[str, Any]:
    """Auditoria profunda multi-fonte de Data Breaches, Infostealers e Combo-Lists:
    1. XposedOrNot Breach Analytics (detalhes ricos por incidente: onde, quando, o que vazou, risco de senha)
    2. LeakCheck Public API (fontes e campos expostos para e-mail e username)
    3. HudsonRock Cavalier v2 (logs de máquinas infectadas por Infostealers)
    4. ProxyNova COMB Index (amostras mascaradas de combo-lists públicas)
    Retorna sempre a trilha completa de fontes auditadas e portais de verificação.
    """
    clean_target = (target or "").strip().lower().lstrip("@")
    portals = build_breach_verification_portals(clean_target, entity_type)
    if not clean_target:
        return {
            "target": clean_target,
            "entity_type": entity_type,
            "risk_level": "LOW",
            "risk_score": 0,
            "breaches_found": 0,
            "breaches": [],
            "breach_details": [],
            "exposed_data_classes": [],
            "stealers_found": 0,
            "stealers": [],
            "combo_exposures_count": 0,
            "combo_samples": [],
            "sources_audited": [],
            "verification_portals": portals,
        }

    breach_map: dict[str, dict[str, Any]] = {}
    all_data_classes: set[str] = set()
    stealers: list[dict[str, Any]] = []
    domain_stealer_intel: Optional[dict[str, Any]] = None
    domain_stealer_total = 0
    combo_samples: list[dict[str, str]] = []
    combo_total = 0
    sources_audited: list[dict[str, Any]] = []

    async with httpx.AsyncClient(timeout=9.0, verify=False, headers=DEFAULT_HEADERS) as client:
        # 1. XposedOrNot Breach Analytics (para e-mail)
        async def _check_xon() -> None:
            if entity_type != "email":
                return
            xon_api_url = f"https://api.xposedornot.com/v1/breach-analytics?email={urllib.parse.quote(clean_target)}"
            xon_portal = f"https://xposedornot.com/"
            try:
                r = await client.get(xon_api_url)
                if r.status_code == 200:
                    data = r.json() or {}
                    details_list = ((data.get("ExposedBreaches") or {}).get("breaches_details")) or []
                    if isinstance(details_list, list) and details_list:
                        for b in details_list[:35]:
                            if not isinstance(b, dict):
                                continue
                            b_name = str(b.get("breach") or "Incidente Desconhecido").strip()
                            raw_dc = str(b.get("xposed_data") or "").replace(",", ";").split(";")
                            dc_clean = _translate_data_classes(raw_dc)
                            all_data_classes.update(dc_clean)
                            pwd_risk = str(b.get("password_risk") or "unknown").lower()
                            breach_map[b_name.lower()] = {
                                "name": b_name,
                                "domain": b.get("domain") or "",
                                "industry": b.get("industry") or "Digital Service",
                                "date": str(b.get("xposed_date") or ""),
                                "records_count": int(b.get("xposed_records") or 0),
                                "data_classes": dc_clean,
                                "password_risk": pwd_risk,
                                "description": str(b.get("details") or "")[:360],
                                "source_engine": "XposedOrNot Analytics",
                            }
                        sources_audited.append({
                            "engine": "XposedOrNot Breach Analytics",
                            "status": "hit",
                            "hits": len(details_list),
                            "detail": f"{len(details_list)} incidente(s) detalhado(s) localizado(s)",
                            "proof_url": xon_api_url,
                            "portal_url": xon_portal,
                        })
                        return
                    sources_audited.append({
                        "engine": "XposedOrNot Breach Analytics",
                        "status": "clean",
                        "hits": 0,
                        "detail": "Nenhum registro encontrado nesta base",
                        "proof_url": xon_api_url,
                        "portal_url": xon_portal,
                    })
                    return
                elif r.status_code == 404:
                    sources_audited.append({
                        "engine": "XposedOrNot Breach Analytics",
                        "status": "clean",
                        "hits": 0,
                        "detail": "E-mail não consta nos vazamentos indexados",
                        "proof_url": xon_api_url,
                        "portal_url": xon_portal,
                    })
                    return

                # Fallback para /v1/check-email
                xon_fb_url = f"https://api.xposedornot.com/v1/check-email/{urllib.parse.quote(clean_target)}"
                r2 = await client.get(xon_fb_url)
                if r2.status_code == 200:
                    raw_b = (r2.json() or {}).get("breaches") or []
                    names: list[str] = []
                    for entry in raw_b:
                        if isinstance(entry, list):
                            names.extend(str(x) for x in entry if x)
                        elif isinstance(entry, str):
                            names.append(entry)
                    for n in names[:30]:
                        breach_map.setdefault(n.lower(), {
                            "name": n,
                            "domain": "",
                            "industry": "",
                            "date": "",
                            "records_count": 0,
                            "data_classes": ["E-mails"],
                            "password_risk": "unknown",
                            "description": f"Conta exposta no incidente '{n}' catalogado pelo XposedOrNot.",
                            "source_engine": "XposedOrNot",
                        })
                    sources_audited.append({
                        "engine": "XposedOrNot",
                        "status": "hit" if names else "clean",
                        "hits": len(names),
                        "detail": f"{len(names)} vazamento(s) listado(s)",
                        "proof_url": xon_fb_url,
                        "portal_url": xon_portal,
                    })
                else:
                    sources_audited.append({
                        "engine": "XposedOrNot",
                        "status": "clean" if r2.status_code == 404 else "unavailable",
                        "hits": 0,
                        "detail": "Sem registros públicos" if r2.status_code == 404 else f"HTTP {r2.status_code}",
                        "proof_url": xon_fb_url,
                        "portal_url": xon_portal,
                    })
            except Exception as exc:
                sources_audited.append({
                    "engine": "XposedOrNot Breach Analytics",
                    "status": "unavailable",
                    "hits": 0,
                    "detail": f"Timeout/indisponível ({type(exc).__name__})",
                    "proof_url": xon_api_url,
                    "portal_url": xon_portal,
                })

        # 2. LeakCheck Public API (funciona para e-mail e username sem chave!)
        async def _check_leakcheck() -> None:
            if entity_type not in ("email", "username", "phone"):
                return
            lc_api_url = f"https://leakcheck.io/api/public?check={urllib.parse.quote(clean_target)}"
            lc_portal = "https://leakcheck.io/"
            try:
                r = await client.get(lc_api_url)
                if r.status_code == 200:
                    d = r.json() or {}
                    if d.get("success") and int(d.get("found") or 0) > 0:
                        fields_tr = _translate_data_classes(d.get("fields") or [])
                        all_data_classes.update(fields_tr)
                        srcs = d.get("sources") or []
                        for s in srcs[:30]:
                            if not isinstance(s, dict):
                                continue
                            s_name = str(s.get("name") or "Vazamento Indexado").strip()
                            s_date = str(s.get("date") or "")
                            key = s_name.lower()
                            if key in breach_map:
                                existing = breach_map[key]
                                if not existing.get("date") and s_date:
                                    existing["date"] = s_date
                                merged_dc = list(dict.fromkeys((existing.get("data_classes") or []) + fields_tr))
                                existing["data_classes"] = merged_dc
                            else:
                                breach_map[key] = {
                                    "name": s_name,
                                    "domain": s_name if "." in s_name and " " not in s_name else "",
                                    "industry": "Credenciais / Base Vazada",
                                    "date": s_date,
                                    "records_count": 0,
                                    "data_classes": fields_tr or ["Credenciais"],
                                    "password_risk": "exposed" if "Senhas" in fields_tr else "unknown",
                                    "description": f"Exposição confirmada na fonte '{s_name}' ({s_date or 'data não informada'}).",
                                    "source_engine": "LeakCheck Public",
                                }
                        sources_audited.append({
                            "engine": "LeakCheck Public Index",
                            "status": "hit",
                            "hits": int(d.get("found") or len(srcs)),
                            "detail": f"{int(d.get('found') or len(srcs))} ocorrência(s) em {len(srcs)} fonte(s)",
                            "proof_url": lc_api_url,
                            "portal_url": lc_portal,
                        })
                    else:
                        sources_audited.append({
                            "engine": "LeakCheck Public Index",
                            "status": "clean",
                            "hits": 0,
                            "detail": "Nenhuma credencial localizada no índice público",
                            "proof_url": lc_api_url,
                            "portal_url": lc_portal,
                        })
                else:
                    sources_audited.append({
                        "engine": "LeakCheck Public Index",
                        "status": "unavailable",
                        "hits": 0,
                        "detail": f"Limite de taxa pública (HTTP {r.status_code})",
                        "proof_url": lc_api_url,
                        "portal_url": lc_portal,
                    })
            except Exception as exc:
                sources_audited.append({
                    "engine": "LeakCheck Public Index",
                    "status": "unavailable",
                    "hits": 0,
                    "detail": f"Indisponível ({type(exc).__name__})",
                    "proof_url": lc_api_url,
                    "portal_url": lc_portal,
                })

        # 3. HudsonRock Cavalier Infostealer Logs (email, username, domain)
        async def _check_hudsonrock() -> None:
            nonlocal domain_stealer_intel, domain_stealer_total
            hr_map = {
                "email": f"https://cavalier.hudsonrock.com/api/json/v2/osint-tools/search-by-email?email={urllib.parse.quote(clean_target)}",
                "username": f"https://cavalier.hudsonrock.com/api/json/v2/osint-tools/search-by-username?username={urllib.parse.quote(clean_target)}",
                "domain": f"https://cavalier.hudsonrock.com/api/json/v2/osint-tools/search-by-domain?domain={urllib.parse.quote(clean_target)}",
            }
            hr_url = hr_map.get(entity_type)
            hr_portal = "https://www.hudsonrock.com/threat-intelligence-cybercrime-tools"
            if not hr_url:
                return
            try:
                r = await client.get(hr_url)
                if r.status_code == 200:
                    hr_data = r.json() or {}
                    raw_st = hr_data.get("stealers")
                    if isinstance(raw_st, list) and raw_st:
                        for st in raw_st[:15]:
                            if isinstance(st, dict):
                                stealers.append({
                                    "computer_name": st.get("computer_name") or "Host Infectado",
                                    "operating_system": st.get("operating_system") or "Windows",
                                    "date_compromised": str(st.get("date_compromised") or ""),
                                    "malware_path": st.get("malware_path") or "Infostealer Malware",
                                    "ip": st.get("ip") or "",
                                    "total_corporate_services": int(st.get("total_corporate_services") or 0),
                                    "total_user_services": int(st.get("total_user_services") or 0),
                                })
                        all_data_classes.update(["Senhas", "Cookies de Sessão", "Infostealer Logs"])
                        sources_audited.append({
                            "engine": "HudsonRock Cavalier (Infostealers)",
                            "status": "hit",
                            "hits": len(stealers),
                            "detail": f"CRÍTICO: {len(stealers)} máquina(s) infectada(s) por malware infostealer",
                            "proof_url": hr_url,
                            "portal_url": hr_portal,
                        })
                    elif isinstance(hr_data, dict) and (hr_data.get("total") or hr_data.get("employees") or hr_data.get("users")):
                        # Resposta rica de Domínio Corporativo (search-by-domain)
                        emp_cnt = int(hr_data.get("employees") or 0)
                        usr_cnt = int(hr_data.get("users") or 0)
                        tp_cnt = int(hr_data.get("third_parties") or 0)
                        total_corp = int(hr_data.get("total") or (emp_cnt + usr_cnt))
                        domain_stealer_total = total_corp

                        data_nested = hr_data.get("data") if isinstance(hr_data.get("data"), dict) else {}
                        emp_urls = [
                            {"url": u.get("url", ""), "occurrence": int(u.get("occurrence") or 0), "type": u.get("type") or "Employee"}
                            for u in (data_nested.get("employees_urls") or [])[:15]
                            if isinstance(u, dict) and u.get("url")
                        ]
                        cli_urls = [
                            {"url": u.get("url", ""), "occurrence": int(u.get("occurrence") or 0), "type": u.get("type") or "Client"}
                            for u in (data_nested.get("clients_urls") or data_nested.get("all_urls") or [])[:12]
                            if isinstance(u, dict) and u.get("url")
                        ]

                        fam_raw = hr_data.get("stealerFamilies") if isinstance(hr_data.get("stealerFamilies"), dict) else {}
                        families = sorted(
                            [{"family": k, "count": int(v)} for k, v in fam_raw.items() if k != "total" and isinstance(v, (int, float)) and v > 0],
                            key=lambda x: x["count"],
                            reverse=True,
                        )[:10]

                        emp_pwd = hr_data.get("employeePasswords") if isinstance(hr_data.get("employeePasswords"), dict) else {}
                        weak_pct = round(
                            float(((emp_pwd.get("too_weak") or {}).get("perc") or 0))
                            + float(((emp_pwd.get("weak") or {}).get("perc") or 0)),
                            1,
                        ) if emp_pwd else None

                        tp_domains = [
                            {"domain": td.get("domain", ""), "occurrence": int(td.get("occurrence") or 0)}
                            for td in (hr_data.get("thirdPartyDomains") or [])[:12]
                            if isinstance(td, dict) and td.get("domain")
                        ]

                        domain_stealer_intel = {
                            "total_compromised": total_corp,
                            "employees_compromised": emp_cnt,
                            "users_compromised": usr_cnt,
                            "third_parties_compromised": tp_cnt,
                            "last_employee_compromised": str(hr_data.get("last_employee_compromised") or "")[:10],
                            "last_user_compromised": str(hr_data.get("last_user_compromised") or "")[:10],
                            "weak_employee_passwords_pct": weak_pct,
                            "employees_urls": emp_urls,
                            "clients_urls": cli_urls,
                            "stealer_families": families,
                            "third_party_domains": tp_domains,
                            "raw_api_proof_url": hr_url,
                        }
                        all_data_classes.update(["Credenciais Corporativas (SSO/VPN)", "Senhas em Infostealers", "Cookies de Sessão"])
                        sources_audited.append({
                            "engine": "HudsonRock Cavalier (Infostealers)",
                            "status": "hit",
                            "hits": total_corp,
                            "detail": f"{total_corp} credenciais ({emp_cnt} funcionários • {usr_cnt} usuários • {tp_cnt} terceiros)",
                            "proof_url": hr_url,
                            "portal_url": hr_portal,
                        })
                    else:
                        sources_audited.append({
                            "engine": "HudsonRock Cavalier (Infostealers)",
                            "status": "clean",
                            "hits": 0,
                            "detail": "Nenhuma infecção por infostealer registrada",
                            "proof_url": hr_url,
                            "portal_url": hr_portal,
                        })
                else:
                    sources_audited.append({
                        "engine": "HudsonRock Cavalier (Infostealers)",
                        "status": "unavailable",
                        "hits": 0,
                        "detail": f"HTTP {r.status_code}",
                        "proof_url": hr_url,
                        "portal_url": hr_portal,
                    })
            except Exception as exc:
                sources_audited.append({
                    "engine": "HudsonRock Cavalier (Infostealers)",
                    "status": "unavailable",
                    "hits": 0,
                    "detail": f"Indisponível ({type(exc).__name__})",
                    "proof_url": hr_url,
                    "portal_url": hr_portal,
                })

        # 4. ProxyNova COMB (Compilation of Many Breaches) — com mascaramento estrito de senha!
        async def _check_comb() -> None:
            nonlocal combo_total
            if entity_type not in ("email", "username", "domain") or len(clean_target) < 4:
                return
            comb_api_url = f"https://api.proxynova.com/combiters?query={urllib.parse.quote(clean_target)}&start=0&limit=12"
            comb_portal = f"https://www.proxynova.com/tools/comb"
            try:
                r = await client.get(comb_api_url)
                if r.status_code == 200:
                    d = r.json() or {}
                    lines = d.get("lines") or []
                    combo_total = int(d.get("count") or len(lines))
                    for ln in lines[:10]:
                        s_ln = str(ln or "").strip()
                        if ":" in s_ln:
                            usr, pwd = s_ln.split(":", 1)
                            combo_samples.append({"identity": usr.strip(), "masked_credential": _mask_secret(pwd)})
                        elif ";" in s_ln:
                            usr, pwd = s_ln.split(";", 1)
                            combo_samples.append({"identity": usr.strip(), "masked_credential": _mask_secret(pwd)})
                    if combo_samples:
                        all_data_classes.update(["E-mails", "Senhas em Combo-Lists"])
                    sources_audited.append({
                        "engine": "COMB Credential Dump Index",
                        "status": "hit" if combo_total > 0 else "clean",
                        "hits": combo_total,
                        "detail": f"{combo_total} registro(s) em listas históricas de credenciais" if combo_total > 0 else "Ausente no índice COMB (3.2B registros)",
                        "proof_url": comb_api_url,
                        "portal_url": comb_portal,
                    })
            except Exception as exc:
                sources_audited.append({
                    "engine": "COMB Credential Dump Index",
                    "status": "unavailable",
                    "hits": 0,
                    "detail": f"Indisponível ({type(exc).__name__})",
                    "proof_url": comb_api_url,
                    "portal_url": comb_portal,
                })

        await asyncio.gather(_check_xon(), _check_leakcheck(), _check_hudsonrock(), _check_comb(), return_exceptions=True)

    breach_details = sorted(
        breach_map.values(),
        key=lambda x: (str(x.get("date") or ""), int(x.get("records_count") or 0)),
        reverse=True,
    )
    breach_names = [b["name"] for b in breach_details]
    effective_stealers_count = len(stealers) if stealers else domain_stealer_total

    # Cálculo de Severidade & Score de Exposição (0..100)
    score = 0
    if stealers or domain_stealer_total > 0:
        score += 60 + min((len(stealers) or max(1, domain_stealer_total // 25)) * 8, 30)
    if breach_details:
        score += 25 + min(len(breach_details) * 8, 45)
    if combo_total > 0:
        score += 30
    if any(c in all_data_classes for c in ("Senhas", "Senhas em Combo-Lists", "Credenciais Corporativas (SSO/VPN)", "Documentos Oficiais (CPF/RG)")):
        score += 15
    score = min(score, 100)

    risk = "LOW"
    if score >= 75 or stealers or domain_stealer_total >= 10:
        risk = "CRITICAL"
    elif score >= 40 or breach_details or combo_total > 0 or domain_stealer_total > 0:
        risk = "HIGH"
    elif score >= 15:
        risk = "MEDIUM"

    return {
        "target": clean_target,
        "entity_type": entity_type,
        "risk_level": risk,
        "risk_score": score,
        "breaches_found": len(breach_details),
        "breaches": breach_names,
        "breach_details": breach_details,
        "exposed_data_classes": sorted(c.strip() for c in all_data_classes if c.strip()),
        "stealers_found": effective_stealers_count,
        "stealers": stealers,
        "domain_stealer_intel": domain_stealer_intel,
        "combo_exposures_count": combo_total,
        "combo_samples": combo_samples,
        "sources_audited": sources_audited,
        "verification_portals": portals,
    }


async def check_pwned_password_kanonymity(password_or_sha1: str) -> dict[str, Any]:
    """Verifica se uma senha (ou hash SHA-1) aparece nos +900M de vazamentos do HaveIBeenPwned
    usando k-Anonymity estrito: APENAS os 5 primeiros caracteres do SHA-1 saem do servidor!
    """
    raw = (password_or_sha1 or "").strip()
    if not raw:
        raise ValueError("Informe uma senha ou hash SHA-1 para auditoria k-Anonymity.")

    if re.match(r"^[a-fA-F0-9]{40}$", raw):
        sha1_full = raw.upper()
        input_mode = "sha1_hash"
    else:
        sha1_full = hashlib.sha1(raw.encode("utf-8")).hexdigest().upper()
        input_mode = "password"

    prefix, suffix = sha1_full[:5], sha1_full[5:]
    exposures = 0
    try:
        async with httpx.AsyncClient(timeout=7.0, verify=False, headers={
            "User-Agent": "ArgosOSINT-kAnonymity-Auditor/2.0",
            "Add-Padding": "true",
        }) as client:
            resp = await client.get(f"https://api.pwnedpasswords.com/range/{prefix}")
            if resp.status_code == 200:
                for line in resp.text.splitlines():
                    if ":" in line:
                        suf, cnt = line.strip().split(":", 1)
                        if suf.upper() == suffix:
                            exposures = int(cnt)
                            break
    except Exception as exc:
        return {
            "status": "error",
            "sha1_prefix_sent": prefix,
            "error": f"Serviço k-Anonymity HIBP indisponível no momento: {exc}",
        }

    return {
        "status": "success",
        "input_mode": input_mode,
        "sha1_prefix_sent": prefix,
        "sha1_masked": f"{prefix}...{sha1_full[-4:]}",
        "is_pwned": exposures > 0,
        "exposures_count": exposures,
        "risk_level": "CRITICAL" if exposures > 100 else ("HIGH" if exposures > 0 else "LOW"),
        "verdict": (
            f"SENHA COMPROMETIDA: Encontrada {exposures:,} vez(es) em vazamentos mundiais (troca imediata recomendada)."
            if exposures > 0
            else "Nenhuma exposição conhecida nos +900 milhões de hashes vazados do HIBP."
        ),
    }
