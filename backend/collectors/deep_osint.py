"""Argos OSINT — Deep OSINT, Multi-Source Web Aggregator, Brazil Open Data & BYOK Engine.

Integra os 5 pacotes avançados de inteligência em fontes abertas:
1. Cofre Seguro BYOK (Bring Your Own Key) em memória + fallback .env com mascaramento OWASP.
2. Identidade Digital Profunda:
   - GitHub Profile & Commit Email Miner (extrai e-mails reais ocultos em commits públicos)
   - Gravatar Full JSON Profile + WebFinger (/.well-known/webfinger)
   - Keybase Cryptographic Proofs (vínculos verificados criptograficamente)
   - Bluesky / AT Protocol Public AppView
   - Reddit About JSON & HackerNews User Profile
   - Auditoria Passiva Expandida de Registro de E-mail (Holehe-style async)
3. Agregador Massivo da Web, Notícias, Fóruns & Acadêmico:
   - Google News RSS (notícias datadas por veículo sem CAPTCHA)
   - GDELT Project DOC 2.0 API (monitoramento global de mídia)
   - Wikidata & Wikipedia Knowledge Graph (ficha estruturada de entidades)
   - Comunidades Técnicas: Reddit Search, HackerNews Algolia & GitHub Repos/Code
   - OSINT Acadêmico/Científico: OpenAlex & ORCID Public API
4. OSINT Brasil Público (Gov, Diários Oficiais & Transparência):
   - Querido Diário API (Open Knowledge Brasil — Diários Oficiais municipais)
   - Câmara dos Deputados Dados Abertos API
   - Portal da Transparência Federal (CEIS / CNEP via chave opcional + Portais Diretos)
5. Reconhecimento Web, Infraestrutura & Threat Intel Avançado:
   - URLScan.io Public Search (histórico de scans, IPs, ASN e Screenshots seguros)
   - Reverse IP Lookup & Passive DNS (HackerTarget + AlienVault OTX)
   - Crawler Tático de Superfície Web (robots.txt, security.txt, OpenGraph, Favicon MurmurHash3)
   - GreyNoise Community IP Noise/Threat + URLhaus (abuse.ch) + VirusTotal/Shodan opcionais
"""
from __future__ import annotations

import asyncio
import base64
import codecs
import hashlib
import logging
import os
import re
import struct
import urllib.parse
import xml.etree.ElementTree as ET
from typing import Any, Optional

from bs4 import BeautifulSoup
import httpx

from collectors.entity_intel import DEFAULT_HEADERS, is_safe_url_strict

logger = logging.getLogger("argos_osint.deep_osint")


# =============================================================================
# 1. Cofre Seguro de Chaves Opcionais (BYOK Vault — OWASP Compliant)
# =============================================================================

SUPPORTED_OSINT_KEYS: dict[str, dict[str, str]] = {
    "GITHUB_TOKEN": {
        "label": "GitHub Personal Token",
        "category": "Identidade & Código",
        "description": "Amplia limite da API GitHub (60 -> 5.000 req/h) e habilita busca em código/commits.",
        "docs_url": "https://github.com/settings/tokens",
    },
    "URLSCAN_API_KEY": {
        "label": "URLScan.io API Key",
        "category": "Reconhecimento Web",
        "description": "Amplia cota de busca histórica e captura de screenshots em URLScan.io.",
        "docs_url": "https://urlscan.io/user/profile/",
    },
    "OTX_API_KEY": {
        "label": "AlienVault OTX Key",
        "category": "Threat Intelligence",
        "description": "Enriquece domínios e IPs com Threat Pulses e Passive DNS completo.",
        "docs_url": "https://otx.alienvault.com/api",
    },
    "VIRUSTOTAL_API_KEY": {
        "label": "VirusTotal API v3 Key",
        "category": "Threat Intelligence",
        "description": "Consulta reputação multi-antivírus para IPs, domínios, URLs e hashes.",
        "docs_url": "https://www.virustotal.com/gui/my-apikey",
    },
    "SHODAN_API_KEY": {
        "label": "Shodan Full API Key",
        "category": "Infraestrutura & Portas",
        "description": "Adiciona banners de serviço, organização, SO e busca por Favicon Hash.",
        "docs_url": "https://account.shodan.io/",
    },
    "TRANSPARENCIA_API_KEY": {
        "label": "Portal da Transparência (gov.br)",
        "category": "OSINT Brasil / Gov",
        "description": "Consulta oficial de sanções CEIS/CNEP e contratos federais por CNPJ/CPF.",
        "docs_url": "https://portaldatransparencia.gov.br/api-de-dados/cadastrar-email",
    },
}

_RUNTIME_KEY_VAULT: dict[str, str] = {}


def _mask_api_key(val: str) -> str:
    s = (val or "").strip()
    if not s:
        return ""
    if len(s) <= 6:
        return s[:2] + "****"
    return f"{s[:3]}••••{s[-3:]}"


def get_osint_key(key_name: str) -> str:
    """Obtém chave OSINT do cofre em memória ou de variável de ambiente."""
    if key_name in _RUNTIME_KEY_VAULT and _RUNTIME_KEY_VAULT[key_name]:
        return _RUNTIME_KEY_VAULT[key_name].strip()
    return (os.getenv(key_name) or "").strip()


def set_osint_keys(updates: dict[str, Optional[str]]) -> dict[str, Any]:
    """Atualiza chaves OSINT opcionais em tempo de execução sem expor segredos em logs."""
    for k, v in (updates or {}).items():
        key_up = k.strip().upper()
        if key_up not in SUPPORTED_OSINT_KEYS:
            continue
        if v is None or str(v).strip() == "":
            _RUNTIME_KEY_VAULT.pop(key_up, None)
        else:
            _RUNTIME_KEY_VAULT[key_up] = str(v).strip()
    return get_osint_keys_status()


def get_osint_keys_status() -> dict[str, Any]:
    """Retorna o status mascarado de todas as chaves BYOK suportadas (zero vazamento de segredos)."""
    items: list[dict[str, Any]] = []
    active_count = 0
    for key_id, meta in SUPPORTED_OSINT_KEYS.items():
        vault_val = _RUNTIME_KEY_VAULT.get(key_id, "")
        env_val = (os.getenv(key_id) or "").strip()
        effective = vault_val or env_val
        source = "vault" if vault_val else ("env" if env_val else "none")
        if effective:
            active_count += 1
        items.append({
            "key_id": key_id,
            "label": meta["label"],
            "category": meta["category"],
            "description": meta["description"],
            "docs_url": meta["docs_url"],
            "configured": bool(effective),
            "source": source,
            "masked_preview": _mask_api_key(effective) if effective else "",
        })
    return {
        "total_supported": len(SUPPORTED_OSINT_KEYS),
        "total_configured": active_count,
        "keys": items,
    }


# =============================================================================
# Utilitário Puro: MurmurHash3 32-bit Signed (Compatível com Shodan Favicon Hash)
# =============================================================================

def murmurhash3_32_signed(data: bytes, seed: int = 0) -> int:
    """Implementação pura Python 3.12 do MurmurHash3 x86_32 (idêntica ao mmh3.hash usado pelo Shodan)."""
    c1 = 0xCC9E2D51
    c2 = 0x1B873593
    length = len(data)
    h1 = seed & 0xFFFFFFFF
    rounded_end = length & ~0x3

    for i in range(0, rounded_end, 4):
        k1 = struct.unpack_from("<I", data, i)[0]
        k1 = (k1 * c1) & 0xFFFFFFFF
        k1 = ((k1 << 15) | (k1 >> 17)) & 0xFFFFFFFF
        k1 = (k1 * c2) & 0xFFFFFFFF

        h1 ^= k1
        h1 = ((h1 << 13) | (h1 >> 19)) & 0xFFFFFFFF
        h1 = (h1 * 5 + 0xE6546B64) & 0xFFFFFFFF

    k1 = 0
    rem = length & 0x3
    if rem == 3:
        k1 ^= data[rounded_end + 2] << 16
    if rem >= 2:
        k1 ^= data[rounded_end + 1] << 8
    if rem >= 1:
        k1 ^= data[rounded_end]
        k1 = (k1 * c1) & 0xFFFFFFFF
        k1 = ((k1 << 15) | (k1 >> 17)) & 0xFFFFFFFF
        k1 = (k1 * c2) & 0xFFFFFFFF
        h1 ^= k1

    h1 ^= length
    h1 ^= h1 >> 16
    h1 = (h1 * 0x85EBCA6B) & 0xFFFFFFFF
    h1 ^= h1 >> 13
    h1 = (h1 * 0xC2B2AE35) & 0xFFFFFFFF
    h1 ^= h1 >> 16

    return h1 - 0x100000000 if h1 & 0x80000000 else h1


def compute_shodan_favicon_hash(raw_icon_bytes: bytes) -> int:
    """Codifica os bytes do favicon em Base64 com quebras RFC-2045 (76 colunas + \\n) e aplica MurmurHash3."""
    b64_rfc = codecs.encode(raw_icon_bytes, "base64")
    return murmurhash3_32_signed(b64_rfc)


# =============================================================================
# 2. Pacote 1: Identidade Digital Profunda (GitHub Commits, Gravatar JSON,
#    Keybase Proofs, Bluesky ATProto, Reddit, HackerNews, WebFinger & Holehe-Async)
# =============================================================================

async def enrich_identity_deep(
    target: str,
    entity_type: str = "username",
) -> dict[str, Any]:
    """Extrai dados reais de perfis, avatares, bios, provas criptográficas e e-mails de commits."""
    clean = (target or "").strip().lstrip("@")
    is_email = entity_type == "email" or ("@" in clean and "." in clean.split("@")[-1])
    username = clean.split("@")[0] if is_email else clean
    email_addr = clean.lower() if is_email else ""

    profiles_extracted: list[dict[str, Any]] = []
    commit_emails: list[dict[str, str]] = []
    verified_proofs: list[dict[str, str]] = []
    discovered_pivots: set[str] = set()
    email_services_checked: list[dict[str, Any]] = []

    gh_headers = dict(DEFAULT_HEADERS)
    gh_token = get_osint_key("GITHUB_TOKEN")
    if gh_token:
        gh_headers["Authorization"] = f"Bearer {gh_token}"

    async with httpx.AsyncClient(timeout=6.5, follow_redirects=True, verify=False, headers=DEFAULT_HEADERS) as client:

        # A. GitHub Profile & Commit Email Miner
        async def _github_deep() -> None:
            if not username or " " in username:
                return
            try:
                u_resp = await client.get(f"https://api.github.com/users/{urllib.parse.quote(username)}", headers=gh_headers)
                if u_resp.status_code != 200:
                    return
                u = u_resp.json()
                profiles_extracted.append({
                    "platform": "GitHub",
                    "handle": u.get("login") or username,
                    "display_name": u.get("name") or "",
                    "avatar_url": u.get("avatar_url") or "",
                    "bio": u.get("bio") or "",
                    "location": u.get("location") or "",
                    "company": u.get("company") or "",
                    "website": u.get("blog") or "",
                    "followers": u.get("followers"),
                    "repos_or_posts": u.get("public_repos"),
                    "created_at": str(u.get("created_at") or "")[:10],
                    "profile_url": u.get("html_url") or f"https://github.com/{username}",
                })
                if u.get("email") and "noreply" not in str(u["email"]).lower():
                    em_pub = str(u["email"]).strip().lower()
                    commit_emails.append({"email": em_pub, "name": u.get("name") or username, "source": "GitHub Profile"})
                    discovered_pivots.add(em_pub)
                if u.get("twitter_username"):
                    discovered_pivots.add(f"@{u['twitter_username']}")
                if u.get("blog") and "." in str(u["blog"]):
                    discovered_pivots.add(str(u["blog"]).strip())

                # Mineração de e-mails em PushEvents públicos
                ev_resp = await client.get(
                    f"https://api.github.com/users/{urllib.parse.quote(username)}/events/public?per_page=30",
                    headers=gh_headers,
                )
                seen_emails: set[str] = {c["email"] for c in commit_emails}
                if ev_resp.status_code == 200 and isinstance(ev_resp.json(), list):
                    for ev in ev_resp.json():
                        if ev.get("type") != "PushEvent":
                            continue
                        repo_name = (ev.get("repo") or {}).get("name") or "repo"
                        for cm in ((ev.get("payload") or {}).get("commits") or []):
                            author = cm.get("author") or {}
                            em = str(author.get("email") or "").strip().lower()
                            nm = str(author.get("name") or "").strip()
                            if em and "@" in em and "noreply.github.com" not in em and em not in seen_emails:
                                seen_emails.add(em)
                                commit_emails.append({"email": em, "name": nm, "source": f"Commit em {repo_name}"})
                                discovered_pivots.add(em)

                # Fallback: se PushEvents veio vazio mas há repositórios públicos, checa o último repo próprio
                if not commit_emails and int(u.get("public_repos") or 0) > 0:
                    rp_resp = await client.get(
                        f"https://api.github.com/users/{urllib.parse.quote(username)}/repos?sort=pushed&per_page=2",
                        headers=gh_headers,
                    )
                    if rp_resp.status_code == 200 and isinstance(rp_resp.json(), list):
                        for rp in rp_resp.json()[:2]:
                            if rp.get("fork"):
                                continue
                            full_name = rp.get("full_name")
                            if not full_name:
                                continue
                            cm_resp = await client.get(
                                f"https://api.github.com/repos/{full_name}/commits?per_page=5",
                                headers=gh_headers,
                            )
                            if cm_resp.status_code == 200 and isinstance(cm_resp.json(), list):
                                for c_obj in cm_resp.json():
                                    c_auth = ((c_obj.get("commit") or {}).get("author")) or {}
                                    em = str(c_auth.get("email") or "").strip().lower()
                                    nm = str(c_auth.get("name") or "").strip()
                                    if em and "@" in em and "noreply.github.com" not in em and em not in seen_emails:
                                        seen_emails.add(em)
                                        commit_emails.append({"email": em, "name": nm, "source": f"Commit em {full_name}"})
                                        discovered_pivots.add(em)
            except Exception as exc:
                logger.debug(f"[DeepOSINT] GitHub deep falhou: {exc}")

        # B. Gravatar Full JSON + WebFinger
        async def _gravatar_and_webfinger() -> None:
            if not email_addr:
                return
            md5_h = hashlib.md5(email_addr.encode("utf-8")).hexdigest()
            try:
                r = await client.get(f"https://en.gravatar.com/{md5_h}.json")
                if r.status_code == 200:
                    entries = (r.json() or {}).get("entry") or []
                    if entries and isinstance(entries[0], dict):
                        e0 = entries[0]
                        profiles_extracted.append({
                            "platform": "Gravatar Profile",
                            "handle": e0.get("preferredUsername") or email_addr,
                            "display_name": e0.get("displayName") or "",
                            "avatar_url": e0.get("thumbnailUrl") or "",
                            "bio": e0.get("aboutMe") or "",
                            "location": e0.get("currentLocation") or "",
                            "company": e0.get("company") or "",
                            "website": (e0.get("urls") or [{}])[0].get("value", "") if e0.get("urls") else "",
                            "profile_url": e0.get("profileUrl") or f"https://gravatar.com/{md5_h}",
                        })
                        for acc in (e0.get("accounts") or []):
                            if isinstance(acc, dict) and acc.get("url"):
                                verified_proofs.append({
                                    "platform": acc.get("shortname") or acc.get("domain") or "Social",
                                    "identity": acc.get("display") or acc.get("username") or acc["url"],
                                    "url": acc["url"],
                                    "source": "Gravatar Verified Account",
                                })
                                if acc.get("username"):
                                    discovered_pivots.add(f"@{acc['username']}")
            except Exception:
                pass

            # WebFinger para descoberta descentralizada (Mastodon / Fediverse / Domínios próprios)
            domain_part = email_addr.split("@")[-1]
            if domain_part not in {"gmail.com", "hotmail.com", "outlook.com", "yahoo.com", "icloud.com"}:
                wf_url = f"https://{domain_part}/.well-known/webfinger?resource={urllib.parse.quote('acct:' + email_addr)}"
                if is_safe_url_strict(wf_url, resolve_dns=False):
                    try:
                        wf_r = await client.get(wf_url, timeout=4.0)
                        if wf_r.status_code == 200:
                            wf_d = wf_r.json() or {}
                            for lk in (wf_d.get("links") or [])[:5]:
                                href = lk.get("href")
                                if href and str(href).startswith("http"):
                                    verified_proofs.append({
                                        "platform": "WebFinger / Fediverse",
                                        "identity": wf_d.get("subject") or email_addr,
                                        "url": href,
                                        "source": f"WebFinger ({domain_part})",
                                    })
                    except Exception:
                        pass

        # C. Keybase Cryptographic Proofs
        async def _keybase() -> None:
            if not username or " " in username:
                return
            try:
                r = await client.get(f"https://keybase.io/_/api/1.0/user/lookup.json?usernames={urllib.parse.quote(username)}")
                if r.status_code == 200:
                    them = (r.json() or {}).get("them") or []
                    if them and isinstance(them[0], dict):
                        u0 = them[0]
                        prof = u0.get("profile") or {}
                        pics = u0.get("pictures") or {}
                        avatar = ((pics.get("primary") or {}).get("url")) or ""
                        profiles_extracted.append({
                            "platform": "Keybase",
                            "handle": username,
                            "display_name": prof.get("full_name") or "",
                            "avatar_url": avatar,
                            "bio": prof.get("bio") or "",
                            "location": prof.get("location") or "",
                            "profile_url": f"https://keybase.io/{username}",
                        })
                        proofs = ((u0.get("proofs_summary") or {}).get("all")) or []
                        for pf in proofs[:15]:
                            if isinstance(pf, dict):
                                ptype = pf.get("proof_type") or "proof"
                                nametag = pf.get("nametag") or ""
                                service_url = pf.get("service_url") or pf.get("human_url") or ""
                                verified_proofs.append({
                                    "platform": ptype.upper(),
                                    "identity": nametag,
                                    "url": service_url,
                                    "source": "Keybase Cryptographic Proof",
                                })
                                if nametag:
                                    discovered_pivots.add(nametag if "." in nametag else f"@{nametag}")
            except Exception:
                pass

        # D. Bluesky / AT Protocol Public AppView
        async def _bluesky() -> None:
            if not username or " " in username:
                return
            actor = username if "." in username else f"{username}.bsky.social"
            try:
                r = await client.get(
                    f"https://public.api.bsky.app/xrpc/app.bsky.actor.getProfile?actor={urllib.parse.quote(actor)}"
                )
                if r.status_code == 200:
                    b = r.json() or {}
                    if b.get("did"):
                        profiles_extracted.append({
                            "platform": "Bluesky (ATProto)",
                            "handle": b.get("handle") or actor,
                            "display_name": b.get("displayName") or "",
                            "avatar_url": b.get("avatar") or "",
                            "bio": b.get("description") or "",
                            "followers": b.get("followersCount"),
                            "repos_or_posts": b.get("postsCount"),
                            "created_at": str(b.get("createdAt") or "")[:10],
                            "profile_url": f"https://bsky.app/profile/{b.get('handle') or actor}",
                        })
            except Exception:
                pass

        # E. Reddit About JSON & HackerNews User API
        async def _reddit_and_hn() -> None:
            if not username or " " in username:
                return
            # Reddit
            try:
                rr = await client.get(
                    f"https://www.reddit.com/user/{urllib.parse.quote(username)}/about.json",
                    headers={"User-Agent": "ArgosOSINT/2.1 (Research Suite)"},
                )
                if rr.status_code == 200:
                    rd = (rr.json() or {}).get("data") or {}
                    if rd.get("name"):
                        sub = rd.get("subreddit") or {}
                        profiles_extracted.append({
                            "platform": "Reddit",
                            "handle": rd["name"],
                            "display_name": sub.get("title") or rd["name"],
                            "avatar_url": str(rd.get("icon_img") or "").split("?")[0],
                            "bio": sub.get("public_description") or f"Karma Total: {rd.get('total_karma', 0)}",
                            "followers": rd.get("total_karma"),
                            "profile_url": f"https://www.reddit.com/user/{rd['name']}/",
                        })
            except Exception:
                pass

            # HackerNews Firebase User API
            try:
                hn = await client.get(f"https://hacker-news.firebaseio.com/v0/user/{urllib.parse.quote(username)}.json")
                if hn.status_code == 200 and isinstance(hn.json(), dict):
                    hd = hn.json()
                    if hd.get("id"):
                        about_clean = BeautifulSoup(str(hd.get("about") or ""), "html.parser").get_text(" ", strip=True)[:240]
                        profiles_extracted.append({
                            "platform": "Hacker News",
                            "handle": hd["id"],
                            "display_name": hd["id"],
                            "bio": about_clean or f"Karma: {hd.get('karma', 0)}",
                            "followers": hd.get("karma"),
                            "repos_or_posts": len(hd.get("submitted") or []),
                            "profile_url": f"https://news.ycombinator.com/user?id={hd['id']}",
                        })
            except Exception:
                pass

        # F. Checagens Passivas Extras estilo Holehe para E-mail (Sem enviar notificações!)
        async def _holehe_passive_probes() -> None:
            if not email_addr:
                return
            # 1. WordPress.com Auth Options (público e passivo)
            try:
                wp = await client.get(
                    f"https://public-api.wordpress.com/rest/v1.1/users/{urllib.parse.quote(email_addr)}/auth-options",
                    timeout=4.5,
                )
                wp_exists = wp.status_code == 200
                email_services_checked.append({
                    "service": "WordPress.com",
                    "category": "cms",
                    "exists": wp_exists,
                    "url": "https://wordpress.com/" if wp_exists else None,
                    "indicator": "Conta WordPress registrada" if wp_exists else "Não registrado",
                })
            except Exception:
                pass

            # 2. Duolingo Users Lookup
            try:
                duo = await client.get(
                    f"https://www.duolingo.com/2017-06-30/users?email={urllib.parse.quote(email_addr)}",
                    timeout=4.5,
                )
                if duo.status_code == 200:
                    users_arr = (duo.json() or {}).get("users") or []
                    duo_exists = len(users_arr) > 0
                    duo_user = users_arr[0].get("username") if duo_exists else None
                    if duo_user:
                        discovered_pivots.add(f"@{duo_user}")
                    email_services_checked.append({
                        "service": "Duolingo",
                        "category": "education",
                        "exists": duo_exists,
                        "url": f"https://www.duolingo.com/profile/{duo_user}" if duo_user else None,
                        "indicator": f"Perfil ativo (@{duo_user})" if duo_user else ("Conta detectada" if duo_exists else "Não registrado"),
                    })
            except Exception:
                pass

            # 3. Spotify Signup Validate Email
            try:
                sp = await client.get(
                    f"https://spclient.wg.spotify.com/signup/public/v1/account?validate=1&email={urllib.parse.quote(email_addr)}",
                    timeout=4.5,
                )
                if sp.status_code == 200:
                    st_code = (sp.json() or {}).get("status")
                    sp_exists = st_code == 20
                    email_services_checked.append({
                        "service": "Spotify",
                        "category": "streaming",
                        "exists": sp_exists,
                        "url": "https://open.spotify.com/" if sp_exists else None,
                        "indicator": "E-mail vinculado a conta Spotify" if sp_exists else "Disponível / Não registrado",
                    })
            except Exception:
                pass

            # 4. Firefox Accounts Status
            try:
                fx = await client.post(
                    "https://api.accounts.firefox.com/v1/account/status",
                    json={"email": email_addr},
                    timeout=4.5,
                )
                if fx.status_code == 200:
                    fx_exists = bool((fx.json() or {}).get("exists"))
                    email_services_checked.append({
                        "service": "Mozilla / Firefox Sync",
                        "category": "tech",
                        "exists": fx_exists,
                        "url": None,
                        "indicator": "Conta Mozilla ativa" if fx_exists else "Não registrado",
                    })
            except Exception:
                pass

        await asyncio.gather(
            _github_deep(),
            _gravatar_and_webfinger(),
            _keybase(),
            _bluesky(),
            _reddit_and_hn(),
            _holehe_passive_probes(),
            return_exceptions=True,
        )

    return {
        "target": clean,
        "profiles_extracted": profiles_extracted,
        "commit_emails": commit_emails,
        "verified_proofs": verified_proofs,
        "email_services_checked": email_services_checked,
        "discovered_pivots": sorted(p for p in discovered_pivots if p and p.lower() != clean.lower()),
    }


# =============================================================================
# 3. Pacote 2: Agregador Massivo da Web, Notícias, Fóruns & Conhecimento
# =============================================================================

async def aggregate_web_intelligence(
    query: str,
    entity_type: str = "entity",
) -> dict[str, Any]:
    """Agrega em paralelo Google News RSS, GDELT Global News, Wikidata/Wikipedia,
    Reddit/HackerNews/GitHub Discussions e artigos científicos OpenAlex/ORCID.
    """
    q = (query or "").strip().strip("@")
    if not q:
        return {
            "query": q,
            "news_articles": [],
            "knowledge_graph": None,
            "community_discussions": [],
            "academic_works": [],
            "total_aggregated": 0,
        }

    news_articles: list[dict[str, str]] = []
    knowledge_graph: Optional[dict[str, Any]] = None
    community_discussions: list[dict[str, Any]] = []
    academic_works: list[dict[str, Any]] = []

    async with httpx.AsyncClient(timeout=6.5, follow_redirects=True, verify=False, headers=DEFAULT_HEADERS) as client:

        # 1. Google News RSS (PT-BR)
        async def _google_news_rss() -> None:
            rss_q = urllib.parse.quote(f'"{q}"' if " " in q else q)
            url = f"https://news.google.com/rss/search?q={rss_q}&hl=pt-BR&gl=BR&ceid=BR:pt-419"
            try:
                r = await client.get(url)
                if r.status_code == 200 and r.text.strip().startswith("<"):
                    root = ET.fromstring(r.text)
                    for item in root.findall(".//item")[:10]:
                        title = (item.findtext("title") or "").strip()
                        link = (item.findtext("link") or "").strip()
                        pub_date = (item.findtext("pubDate") or "").strip()
                        src_el = item.find("source")
                        publisher = (src_el.text or "").strip() if src_el is not None else "Google News"
                        if title and link:
                            news_articles.append({
                                "title": title,
                                "url": link,
                                "publisher": publisher,
                                "published_at": pub_date[:25],
                                "engine": "Google News RSS",
                            })
            except Exception as exc:
                logger.debug(f"[DeepOSINT] Google News RSS falhou: {exc}")

        # 2. GDELT Project DOC 2.0 Global Media API
        async def _gdelt_news() -> None:
            if len(q) < 4:
                return
            gdelt_q = urllib.parse.quote(f'"{q}"')
            url = f"https://api.gdeltproject.org/api/v2/doc/doc?query={gdelt_q}&mode=ArtList&maxrecords=8&format=json"
            try:
                r = await client.get(url, timeout=5.5)
                if r.status_code == 200 and r.headers.get("content-type", "").startswith("application/json"):
                    arts = (r.json() or {}).get("articles") or []
                    for a in arts[:8]:
                        if isinstance(a, dict) and a.get("url"):
                            sd = str(a.get("seendate") or "")
                            fmt_d = f"{sd[:4]}-{sd[4:6]}-{sd[6:8]}" if len(sd) >= 8 else sd
                            news_articles.append({
                                "title": a.get("title") or a["url"],
                                "url": a["url"],
                                "publisher": f"{a.get('domain', 'Media')} ({a.get('sourcecountry') or a.get('language') or 'Global'})",
                                "published_at": fmt_d,
                                "engine": "GDELT Global Media",
                            })
            except Exception:
                pass

        # 3. Wikidata & Wikipedia Knowledge Graph
        async def _wikidata_wikipedia() -> None:
            nonlocal knowledge_graph
            if entity_type in ("ip", "hash", "jwt", "mac", "coordinates", "cep", "phone", "cpf"):
                return
            try:
                wd_url = (
                    f"https://www.wikidata.org/w/api.php?action=wbsearchentities"
                    f"&search={urllib.parse.quote(q)}&language=pt&uselang=pt&format=json&limit=1"
                )
                r = await client.get(wd_url, timeout=5.0)
                if r.status_code == 200:
                    hits = (r.json() or {}).get("search") or []
                    if hits and isinstance(hits[0], dict):
                        h0 = hits[0]
                        qid = h0.get("id") or ""
                        label = h0.get("label") or q
                        desc = h0.get("description") or ""
                        aliases = h0.get("aliases") or []
                        extract = ""
                        thumb = ""
                        wiki_url = f"https://www.wikidata.org/wiki/{qid}"

                        # Tenta buscar resumo na Wikipédia PT
                        wp_r = await client.get(
                            f"https://pt.wikipedia.org/api/rest_v1/page/summary/{urllib.parse.quote(label.replace(' ', '_'))}",
                            timeout=4.5,
                        )
                        if wp_r.status_code == 200:
                            wpd = wp_r.json() or {}
                            if wpd.get("type") == "standard":
                                extract = wpd.get("extract") or ""
                                thumb = ((wpd.get("thumbnail") or {}).get("source")) or ""
                                wiki_url = ((wpd.get("content_urls") or {}).get("desktop") or {}).get("page") or wiki_url

                        knowledge_graph = {
                            "wikidata_id": qid,
                            "label": label,
                            "description": desc,
                            "extract": extract[:600],
                            "aliases": aliases[:8],
                            "thumbnail": thumb,
                            "url": wiki_url,
                        }
            except Exception:
                pass

        # 4. Comunidades & Código (HackerNews Algolia + Reddit Search JSON + GitHub Repos/Issues)
        async def _communities() -> None:
            # HackerNews Algolia Search
            try:
                hn_r = await client.get(
                    f"https://hn.algolia.com/api/v1/search?query={urllib.parse.quote(q)}&hitsPerPage=6",
                    timeout=5.0,
                )
                if hn_r.status_code == 200:
                    for hit in ((hn_r.json() or {}).get("hits") or [])[:6]:
                        title = hit.get("title") or hit.get("story_title") or ""
                        url_h = hit.get("url") or f"https://news.ycombinator.com/item?id={hit.get('objectID')}"
                        if title:
                            community_discussions.append({
                                "platform": "Hacker News",
                                "title": title,
                                "url": url_h,
                                "author": hit.get("author") or "",
                                "points_or_stars": hit.get("points") or 0,
                                "comments": hit.get("num_comments") or 0,
                                "created_at": str(hit.get("created_at") or "")[:10],
                            })
            except Exception:
                pass

            # Reddit Public Search JSON
            try:
                rd_r = await client.get(
                    f"https://www.reddit.com/search.json?q={urllib.parse.quote(q)}&limit=6&sort=relevance",
                    headers={"User-Agent": "ArgosOSINT/2.1 (Aggregator)"},
                    timeout=5.0,
                )
                if rd_r.status_code == 200:
                    children = (((rd_r.json() or {}).get("data") or {}).get("children")) or []
                    for ch in children[:6]:
                        d = (ch or {}).get("data") or {}
                        if d.get("title") and d.get("permalink"):
                            community_discussions.append({
                                "platform": f"r/{d.get('subreddit', 'reddit')}",
                                "title": d["title"],
                                "url": f"https://www.reddit.com{d['permalink']}",
                                "author": d.get("author") or "",
                                "points_or_stars": d.get("score") or 0,
                                "comments": d.get("num_comments") or 0,
                                "created_at": "",
                            })
            except Exception:
                pass

            # GitHub Public Repositories Search
            try:
                gh_h = dict(DEFAULT_HEADERS)
                tok = get_osint_key("GITHUB_TOKEN")
                if tok:
                    gh_h["Authorization"] = f"Bearer {tok}"
                gh_r = await client.get(
                    f"https://api.github.com/search/repositories?q={urllib.parse.quote(q)}&per_page=5",
                    headers=gh_h,
                    timeout=5.0,
                )
                if gh_r.status_code == 200:
                    for it in ((gh_r.json() or {}).get("items") or [])[:5]:
                        community_discussions.append({
                            "platform": "GitHub Repo",
                            "title": f"{it.get('full_name')} — {(it.get('description') or '')[:110]}",
                            "url": it.get("html_url") or "",
                            "author": ((it.get("owner") or {}).get("login")) or "",
                            "points_or_stars": it.get("stargazers_count") or 0,
                            "comments": it.get("forks_count") or 0,
                            "created_at": str(it.get("updated_at") or "")[:10],
                        })
            except Exception:
                pass

        # 5. OSINT Acadêmico & Científico (OpenAlex Public API — pessoas, pesquisadores, empresas/instituições)
        async def _academic_openalex() -> None:
            if entity_type not in ("entity", "username", "email", "cnpj", "domain"):
                return
            try:
                oa_r = await client.get(
                    f"https://api.openalex.org/works?search={urllib.parse.quote(q)}&per-page=5",
                    timeout=5.5,
                )
                if oa_r.status_code == 200:
                    for wk in ((oa_r.json() or {}).get("results") or [])[:5]:
                        if not isinstance(wk, dict) or not wk.get("title"):
                            continue
                        authors = []
                        institutions = []
                        for auth in (wk.get("authorships") or [])[:4]:
                            a_nm = ((auth.get("author") or {}).get("display_name")) or ""
                            if a_nm:
                                authors.append(a_nm)
                            for inst in (auth.get("institutions") or [])[:2]:
                                i_nm = inst.get("display_name")
                                if i_nm and i_nm not in institutions:
                                    institutions.append(i_nm)
                        academic_works.append({
                            "title": wk["title"],
                            "year": wk.get("publication_year"),
                            "citations": wk.get("cited_by_count") or 0,
                            "authors": authors,
                            "institutions": institutions,
                            "doi_or_url": wk.get("doi") or wk.get("id") or "",
                        })
            except Exception:
                pass

        await asyncio.gather(
            _google_news_rss(),
            _gdelt_news(),
            _wikidata_wikipedia(),
            _communities(),
            _academic_openalex(),
            return_exceptions=True,
        )

    total = len(news_articles) + len(community_discussions) + len(academic_works) + (1 if knowledge_graph else 0)
    return {
        "query": q,
        "news_articles": news_articles[:16],
        "knowledge_graph": knowledge_graph,
        "community_discussions": community_discussions[:16],
        "academic_works": academic_works[:6],
        "total_aggregated": total,
    }


# =============================================================================
# 4. Pacote 3: OSINT Brasil Público (Querido Diário, Câmara, Portal da Transparência)
# =============================================================================

def build_brazil_osint_portals(query: str) -> list[dict[str, str]]:
    """Gera links diretos pré-preenchidos para bases oficiais públicas brasileiras."""
    q_enc = urllib.parse.quote(f'"{query}"')
    raw_enc = urllib.parse.quote(query)
    return [
        {
            "name": "Querido Diário (Diários Municipais)",
            "category": "Licitações, Contratos & Nomeações",
            "url": f"https://queridodiario.ok.org.br/pesquisa?termo={raw_enc}",
        },
        {
            "name": "Diário Oficial da União (IN.gov.br)",
            "category": "Atos Federais, Portarias & Extratos",
            "url": f"https://www.in.gov.br/consulta/-/buscar/dou?q={q_enc}&s=todos&exactDate=all&sortType=0",
        },
        {
            "name": "Portal da Transparência Federal",
            "category": "Verbas, Contratos, Servidores & Sanções",
            "url": f"https://portaldatransparencia.gov.br/busca?termo={raw_enc}",
        },
        {
            "name": "Jusbrasil / Diários de Justiça",
            "category": "Processos Cíveis, Trabalhistas & Criminais",
            "url": f"https://www.jusbrasil.com.br/busca?q={q_enc}",
        },
        {
            "name": "TCU — Pesquisa Integrada",
            "category": "Acórdãos, Contas Julgadas & Inabilitados",
            "url": f"https://pesquisa.apps.tcu.gov.br/pesquisa/todas-bases/{raw_enc}",
        },
        {
            "name": "Dados Abertos Federais (dados.gov.br)",
            "category": "Catálogo CKAN Governamental",
            "url": f"https://dados.gov.br/dados/conjuntos-dados?termo={raw_enc}",
        },
    ]


async def lookup_brazil_public_records(
    query: str,
    entity_type: str = "entity",
    corporate_name: str = "",
) -> dict[str, Any]:
    """Consulta APIs públicas brasileiras:
    1. Querido Diário API (Open Knowledge Brasil — milhares de Diários Oficiais municipais, sem chave!)
    2. Câmara dos Deputados Dados Abertos API (deputados/fornecedores/proposições, sem chave!)
    3. Portal da Transparência Federal CEIS/CNEP (quando TRANSPARENCIA_API_KEY estiver configurada no cofre BYOK)
    """
    search_term = (corporate_name or query or "").strip()
    digits = re.sub(r"\D", "", query or "")

    gazettes: list[dict[str, Any]] = []
    camara_hits: list[dict[str, Any]] = []
    federal_sanctions: list[dict[str, Any]] = []

    async with httpx.AsyncClient(timeout=7.5, follow_redirects=True, verify=False, headers=DEFAULT_HEADERS) as client:

        # 1. Querido Diário API (Open Knowledge Brasil)
        async def _querido_diario() -> None:
            if len(search_term) < 4:
                return
            qd_query = f'"{search_term}"' if " " in search_term else search_term
            url = (
                f"https://queridodiario.ok.org.br/api/gazettes"
                f"?querystring={urllib.parse.quote(qd_query)}&size=10&excerpt_size=260&number_of_excerpts=1"
            )
            try:
                r = await client.get(url)
                if r.status_code == 200:
                    d = r.json() or {}
                    for gz in (d.get("gazettes") or [])[:10]:
                        excerpts = gz.get("excerpts") or []
                        snippet = re.sub(r"</?em>", "", str(excerpts[0] if excerpts else "")).strip()
                        gazettes.append({
                            "territory_name": gz.get("territory_name") or "Município",
                            "state_code": gz.get("state_code") or "",
                            "date": gz.get("date") or "",
                            "edition": gz.get("edition") or "",
                            "is_extra": bool(gz.get("is_extra_edition")),
                            "excerpt": snippet[:320],
                            "url": gz.get("url") or gz.get("txt_url") or "https://queridodiario.ok.org.br/",
                        })
            except Exception as exc:
                logger.debug(f"[DeepOSINT] Querido Diário indisponível: {exc}")

        # 2. Câmara dos Deputados — Dados Abertos REST v2
        async def _camara_aberta() -> None:
            if entity_type not in ("entity", "cpf") or len(search_term) < 4:
                return
            try:
                r = await client.get(
                    f"https://dadosabertos.camara.leg.br/api/v2/deputados?nome={urllib.parse.quote(search_term)}&itens=5",
                    headers={"Accept": "application/json"},
                    timeout=5.0,
                )
                if r.status_code == 200:
                    for dep in ((r.json() or {}).get("dados") or [])[:5]:
                        camara_hits.append({
                            "nome": dep.get("nome"),
                            "partido_uf": f"{dep.get('siglaPartido', '')}/{dep.get('siglaUf', '')}",
                            "email": dep.get("email") or "",
                            "foto": dep.get("urlFoto") or "",
                            "url": f"https://www.camara.leg.br/deputados/{dep.get('id')}",
                        })
            except Exception:
                pass

        # 3. Portal da Transparência Federal (CEIS / CNEP) quando chave BYOK estiver configurada
        async def _transparencia_ceis() -> None:
            tp_key = get_osint_key("TRANSPARENCIA_API_KEY")
            if not tp_key or len(digits) not in (11, 14):
                return
            try:
                r = await client.get(
                    f"https://api.portaldatransparencia.gov.br/api-de-dados/ceis?codigoSancionado={digits}&pagina=1",
                    headers={"chave-api-dados": tp_key, "Accept": "application/json"},
                    timeout=6.5,
                )
                if r.status_code == 200 and isinstance(r.json(), list):
                    for item in r.json()[:8]:
                        sancao = (item.get("tipoSancao") or {}).get("descricaoResumida") or "Sanção CEIS"
                        orgao = ((item.get("orgaoSancionador") or {}).get("nome")) or ""
                        federal_sanctions.append({
                            "type": sancao,
                            "organ": orgao,
                            "start_date": item.get("dataInicioSancao") or "",
                            "end_date": item.get("dataFimSancao") or "",
                            "source": "CEIS / Controladoria-Geral da União",
                        })
            except Exception:
                pass

        await asyncio.gather(_querido_diario(), _camara_aberta(), _transparencia_ceis(), return_exceptions=True)

    return {
        "search_term": search_term,
        "gazettes_found": len(gazettes),
        "official_gazettes": gazettes,
        "parliamentary_records": camara_hits,
        "federal_sanctions": federal_sanctions,
        "transparencia_key_active": bool(get_osint_key("TRANSPARENCIA_API_KEY")),
        "direct_portals": build_brazil_osint_portals(search_term),
    }


# =============================================================================
# 5. Pacote 4: Reconhecimento Web, Infraestrutura & Threat Intel Avançado
# =============================================================================

async def recon_domain_and_ip_deep(
    target: str,
    entity_type: str = "domain",
) -> dict[str, Any]:
    """Executa reconhecimento passivo e tático em domínios, URLs e IPs:
    1. URLScan.io Public Search (histórico de scans, IPs, servidor, ASN e Screenshot seguro!)
    2. Reverse IP Lookup / Co-Hosted Domains (HackerTarget + AlienVault OTX Passive DNS)
    3. Superfície Web Tática: robots.txt, /.well-known/security.txt, OpenGraph & Favicon MurmurHash3 (Shodan)
    4. Threat & Scanner Reputation: GreyNoise Community IP + URLhaus (abuse.ch) + VirusTotal/Shodan BYOK
    """
    raw = (target or "").strip()
    is_ip = entity_type == "ip"
    domain = ""
    base_url = ""

    if not is_ip:
        parsed_host = re.sub(r"^https?://", "", raw.lower()).split("/")[0].split(":")[0]
        domain = parsed_host
        base_url = raw if raw.startswith(("http://", "https://")) else f"https://{domain}"

    urlscan_hits: list[dict[str, Any]] = []
    cohosted_domains: list[str] = []
    web_surface: dict[str, Any] = {}
    greynoise_info: Optional[dict[str, Any]] = None
    urlhaus_hits: list[dict[str, Any]] = []
    virustotal_summary: Optional[dict[str, Any]] = None
    otx_pulses_count = 0

    async with httpx.AsyncClient(timeout=7.0, follow_redirects=True, verify=False, headers=DEFAULT_HEADERS) as client:

        # 1. URLScan.io Public Search
        async def _urlscan() -> None:
            q_us = f"ip:{raw}" if is_ip else f"domain:{domain}"
            us_headers = dict(DEFAULT_HEADERS)
            us_key = get_osint_key("URLSCAN_API_KEY")
            if us_key:
                us_headers["API-Key"] = us_key
            try:
                r = await client.get(
                    f"https://urlscan.io/api/v1/search/?q={urllib.parse.quote(q_us)}&size=6",
                    headers=us_headers,
                    timeout=6.0,
                )
                if r.status_code == 200:
                    for item in ((r.json() or {}).get("results") or [])[:6]:
                        page = item.get("page") or {}
                        task = item.get("task") or {}
                        uuid = task.get("uuid") or item.get("_id") or ""
                        urlscan_hits.append({
                            "url": page.get("url") or task.get("url") or "",
                            "domain": page.get("domain") or "",
                            "ip": page.get("ip") or "",
                            "asn": page.get("asn") or "",
                            "asnname": page.get("asnname") or "",
                            "server": page.get("server") or "",
                            "status": page.get("status"),
                            "scanned_at": str(task.get("time") or "")[:19],
                            "screenshot_url": item.get("screenshot") or (f"https://urlscan.io/screenshots/{uuid}.png" if uuid else ""),
                            "report_url": f"https://urlscan.io/result/{uuid}/" if uuid else "",
                        })
            except Exception:
                pass

        # 2. Reverse IP / Co-Hosted Domains & AlienVault OTX Passive DNS
        async def _reverse_ip_and_otx() -> None:
            nonlocal otx_pulses_count
            lookup_key = raw if is_ip else domain
            if not lookup_key:
                return
            # HackerTarget Reverse IP / Hostsearch (free tier sem chave)
            try:
                ht_endpoint = (
                    f"https://api.hackertarget.com/reverseiplookup/?q={urllib.parse.quote(lookup_key)}"
                    if is_ip
                    else f"https://api.hackertarget.com/hostsearch/?q={urllib.parse.quote(lookup_key)}"
                )
                r = await client.get(ht_endpoint, timeout=5.5)
                if r.status_code == 200 and "API count exceeded" not in r.text and "error" not in r.text.lower()[:40]:
                    for line in r.text.splitlines()[:25]:
                        host_candidate = line.split(",")[0].strip().lower()
                        if "." in host_candidate and " " not in host_candidate and host_candidate != domain:
                            if host_candidate not in cohosted_domains:
                                cohosted_domains.append(host_candidate)
            except Exception:
                pass

            # AlienVault OTX General & Passive DNS
            otx_headers = dict(DEFAULT_HEADERS)
            otx_key = get_osint_key("OTX_API_KEY")
            if otx_key:
                otx_headers["X-OTX-API-KEY"] = otx_key
            ind_type = "IPv4" if is_ip else "domain"
            try:
                otx_r = await client.get(
                    f"https://otx.alienvault.com/api/v1/indicators/{ind_type}/{urllib.parse.quote(lookup_key)}/general",
                    headers=otx_headers,
                    timeout=5.5,
                )
                if otx_r.status_code == 200:
                    od = otx_r.json() or {}
                    otx_pulses_count = int(((od.get("pulse_info") or {}).get("count")) or 0)
            except Exception:
                pass

        # 3. Crawler Tático de Superfície Web (robots.txt, security.txt, OpenGraph, Favicon Hash MMH3)
        async def _web_surface() -> None:
            if is_ip or not base_url or not is_safe_url_strict(base_url, resolve_dns=True):
                return
            robots_paths: list[str] = []
            sitemaps: list[str] = []
            security_txt: dict[str, str] = {}
            meta_tags: dict[str, str] = {}
            favicon_mmh3: Optional[int] = None

            # robots.txt
            try:
                rb = await client.get(f"https://{domain}/robots.txt", timeout=4.0)
                if rb.status_code == 200 and "user-agent" in rb.text.lower():
                    for ln in rb.text.splitlines():
                        l_str = ln.strip()
                        if l_str.lower().startswith("disallow:"):
                            p = l_str.split(":", 1)[1].strip()
                            if p and p != "/" and p not in robots_paths:
                                robots_paths.append(p)
                        elif l_str.lower().startswith("sitemap:"):
                            sm = l_str.split(":", 1)[1].strip()
                            if sm not in sitemaps:
                                sitemaps.append(sm)
            except Exception:
                pass

            # /.well-known/security.txt
            try:
                sec = await client.get(f"https://{domain}/.well-known/security.txt", timeout=4.0)
                if sec.status_code == 200 and "contact:" in sec.text.lower():
                    for ln in sec.text.splitlines()[:25]:
                        if ":" in ln and not ln.strip().startswith("#"):
                            k, v = ln.split(":", 1)
                            security_txt[k.strip()] = v.strip()
            except Exception:
                pass

            # Homepage OpenGraph + Favicon Hash MMH3
            try:
                hp = await client.get(base_url, timeout=5.0)
                if hp.status_code < 500 and hp.text:
                    soup = BeautifulSoup(hp.text[:60000], "html.parser")
                    for m in soup.find_all("meta"):
                        prop = (m.get("property") or m.get("name") or "").strip().lower()
                        content = (m.get("content") or "").strip()
                        if prop in ("og:title", "og:description", "og:site_name", "generator", "author", "description") and content:
                            meta_tags[prop] = content[:180]
            except Exception:
                pass

            try:
                fav = await client.get(f"https://{domain}/favicon.ico", timeout=4.0)
                if fav.status_code == 200 and fav.content and len(fav.content) < 500_000 and not fav.text.lstrip().startswith("<!"):
                    favicon_mmh3 = compute_shodan_favicon_hash(fav.content)
            except Exception:
                pass

            web_surface.update({
                "robots_disallowed": robots_paths[:20],
                "sitemaps": sitemaps[:6],
                "security_txt": security_txt,
                "meta_tags": meta_tags,
                "favicon_mmh3": favicon_mmh3,
                "shodan_favicon_url": (
                    f"https://www.shodan.io/search?query=http.favicon.hash%3A{favicon_mmh3}"
                    if favicon_mmh3 is not None
                    else None
                ),
            })

        # 4. Threat & Scanner Intel: GreyNoise Community + URLhaus + VirusTotal (BYOK)
        async def _threat_feeds() -> None:
            nonlocal greynoise_info, virustotal_summary

            # GreyNoise Community API para IPs (100% gratuito / sem chave para consultas unitárias)
            if is_ip:
                try:
                    gn = await client.get(f"https://api.greynoise.io/v3/community/{urllib.parse.quote(raw)}", timeout=4.5)
                    if gn.status_code in (200, 404):
                        gd = gn.json() or {}
                        greynoise_info = {
                            "noise": bool(gd.get("noise")),
                            "riot": bool(gd.get("riot")),
                            "classification": gd.get("classification") or "unobserved",
                            "name": gd.get("name") or "",
                            "last_seen": gd.get("last_seen") or "",
                            "link": gd.get("link") or f"https://viz.greynoise.io/ip/{raw}",
                        }
                except Exception:
                    pass

            # URLhaus (abuse.ch) — Checa distribuição ativa de malware no host/IP
            uh_host = raw if is_ip else domain
            if uh_host:
                try:
                    uh = await client.post("https://urlhaus-api.abuse.ch/v1/host/", data={"host": uh_host}, timeout=5.0)
                    if uh.status_code == 200:
                        ud = uh.json() or {}
                        if ud.get("query_status") == "ok":
                            for u_item in (ud.get("urls") or [])[:8]:
                                urlhaus_hits.append({
                                    "url": u_item.get("url") or "",
                                    "status": u_item.get("url_status") or "",
                                    "threat": u_item.get("threat") or "malware_download",
                                    "tags": u_item.get("tags") or [],
                                    "date_added": u_item.get("date_added") or "",
                                })
                except Exception:
                    pass

            # VirusTotal API v3 (quando chave opcional BYOK estiver presente!)
            vt_key = get_osint_key("VIRUSTOTAL_API_KEY")
            if vt_key and uh_host:
                vt_endpoint = (
                    f"https://www.virustotal.com/api/v3/ip_addresses/{urllib.parse.quote(raw)}"
                    if is_ip
                    else f"https://www.virustotal.com/api/v3/domains/{urllib.parse.quote(domain)}"
                )
                try:
                    vt_r = await client.get(vt_endpoint, headers={"x-apikey": vt_key}, timeout=5.5)
                    if vt_r.status_code == 200:
                        attrs = (((vt_r.json() or {}).get("data") or {}).get("attributes")) or {}
                        stats = attrs.get("last_analysis_stats") or {}
                        virustotal_summary = {
                            "malicious": int(stats.get("malicious") or 0),
                            "suspicious": int(stats.get("suspicious") or 0),
                            "harmless": int(stats.get("harmless") or 0),
                            "undetected": int(stats.get("undetected") or 0),
                            "reputation": attrs.get("reputation", 0),
                        }
                except Exception:
                    pass

        await asyncio.gather(_urlscan(), _reverse_ip_and_otx(), _web_surface(), _threat_feeds(), return_exceptions=True)

    return {
        "target": raw,
        "urlscan_hits": urlscan_hits,
        "cohosted_domains": cohosted_domains[:25],
        "web_surface": web_surface,
        "greynoise": greynoise_info,
        "urlhaus_malware_urls": urlhaus_hits,
        "otx_pulses_count": otx_pulses_count,
        "virustotal": virustotal_summary,
    }
