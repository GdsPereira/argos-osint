"""Hub centralizado de conectores Apify multi-plataforma com Cache TTL e limites de custo.

Conecta o mesmo APIFY_TOKEN já configurado no servidor aos Actors oficiais:
- Google Search / Dorks: apify/google-search-scraper
- Google Maps / Places: compass/crawler-google-places
- Facebook Pages Intel: apify/facebook-pages-scraper
"""
from __future__ import annotations

import asyncio
import hashlib
import logging
import os
import time
from typing import Any

logger = logging.getLogger("argos.collectors.apify_hub")

ACTOR_GOOGLE_SEARCH = os.getenv("APIFY_GOOGLE_SEARCH_ACTOR", "apify/google-search-scraper")
ACTOR_GOOGLE_MAPS = os.getenv("APIFY_GOOGLE_MAPS_ACTOR", "compass/crawler-google-places")
ACTOR_FACEBOOK_PAGES = os.getenv("APIFY_FACEBOOK_ACTOR", "apify/facebook-pages-scraper")

DEFAULT_TTL_SECS = int(os.getenv("APIFY_HUB_CACHE_TTL_SECS", "21600"))  # 6 horas
_CACHE: dict[str, tuple[float, Any]] = {}


def _get_apify_token(token_override: str = "") -> str:
    return (token_override or os.getenv("APIFY_TOKEN") or "").strip()


def _cache_key(prefix: str, payload: str) -> str:
    digest = hashlib.sha256(f"{prefix}:{payload}".encode("utf-8")).hexdigest()
    return f"{prefix}:{digest[:24]}"


def _cache_get(key: str) -> Any | None:
    entry = _CACHE.get(key)
    if not entry:
        return None
    expires_at, data = entry
    if time.monotonic() > expires_at:
        _CACHE.pop(key, None)
        return None
    return data


def _cache_set(key: str, data: Any, ttl_secs: int = DEFAULT_TTL_SECS) -> None:
    if len(_CACHE) >= 256:
        oldest_key = min(_CACHE.items(), key=lambda kv: kv[1][0])[0]
        _CACHE.pop(oldest_key, None)
    _CACHE[key] = (time.monotonic() + ttl_secs, data)


def clear_cache() -> None:
    _CACHE.clear()


async def _call_actor_dataset(
    actor_id: str,
    run_input: dict[str, Any],
    timeout_secs: int = 55,
    token_override: str = "",
) -> list[dict[str, Any]]:
    """Executa um Actor Apify em thread separada com timeout rígido e retorna itens do dataset."""
    token = _get_apify_token(token_override)
    if not token:
        raise ValueError("APIFY_TOKEN não configurado no servidor.")

    def _sync_call() -> list[dict[str, Any]]:
        from apify_client import ApifyClient

        client = ApifyClient(token)
        run = client.actor(actor_id).call(run_input=run_input, timeout_secs=timeout_secs)
        if not run or run.get("status") != "SUCCEEDED":
            status = run.get("status") if isinstance(run, dict) else "FAILED"
            raise RuntimeError(f"Actor Apify '{actor_id}' retornou status: {status}")
        dataset_id = run.get("defaultDatasetId")
        if not dataset_id:
            return []
        return list(client.dataset(dataset_id).iterate_items())

    return await asyncio.wait_for(asyncio.to_thread(_sync_call), timeout=timeout_secs + 10)


async def run_google_dork_apify(
    dork_query: str,
    preset: str = "reputation",
    max_results: int = 15,
    token_override: str = "",
) -> list[dict[str, Any]]:
    """Executa Google Dork real via apify/google-search-scraper (sem CAPTCHA) com cache TTL."""
    clean_q = dork_query.strip()
    if not clean_q:
        return []
    limit = max(1, min(max_results, 25))
    ckey = _cache_key("gdork", f"{clean_q}|{limit}")
    cached = _cache_get(ckey)
    if cached is not None:
        return cached

    run_input = {
        "queries": clean_q,
        "maxPagesPerQuery": 1,
        "resultsPerPage": limit,
        "languageCode": "pt-BR",
        "countryCode": "br",
        "mobileResults": False,
    }
    raw_items = await _call_actor_dataset(
        actor_id=ACTOR_GOOGLE_SEARCH,
        run_input=run_input,
        timeout_secs=45,
        token_override=token_override,
    )

    formatted: list[dict[str, Any]] = []
    for page in raw_items:
        organic = page.get("organicResults") if isinstance(page, dict) else None
        if not isinstance(organic, list):
            continue
        for r in organic:
            if len(formatted) >= limit:
                break
            if not isinstance(r, dict):
                continue
            url = str(r.get("url") or "").strip()
            if not url:
                continue
            formatted.append({
                "title": str(r.get("title") or url)[:180],
                "url": url,
                "snippet": str(r.get("description") or "")[:300],
                "preset": preset,
                "source_engine": "apify_google_serp",
            })

    if formatted:
        _cache_set(ckey, formatted)
    return formatted


async def run_google_maps_intel(
    query: str,
    location: str = "",
    max_results: int = 10,
    token_override: str = "",
) -> dict[str, Any]:
    """Coleta inteligência geográfica/corporativa do Google Maps via compass/crawler-google-places."""
    clean_q = query.strip()
    if not clean_q:
        raise ValueError("Informe o nome da empresa, CNPJ, endereço ou estabelecimento.")

    limit = max(1, min(max_results, 20))
    search_term = f"{clean_q} {location.strip()}".strip() if location.strip() else clean_q
    ckey = _cache_key("gmaps", f"{search_term}|{limit}")
    cached = _cache_get(ckey)
    if cached is not None:
        return cached

    run_input = {
        "searchStringsArray": [search_term],
        "maxCrawledPlacesPerSearch": limit,
        "language": "pt-BR",
        "includeWebResults": False,
        "maxReviews": 0,
        "maxImages": 0,
    }
    raw_items = await _call_actor_dataset(
        actor_id=ACTOR_GOOGLE_MAPS,
        run_input=run_input,
        timeout_secs=60,
        token_override=token_override,
    )

    places: list[dict[str, Any]] = []
    for item in raw_items[:limit]:
        if not isinstance(item, dict):
            continue
        loc = item.get("location") if isinstance(item.get("location"), dict) else {}
        places.append({
            "name": str(item.get("title") or item.get("name") or "").strip(),
            "category": str(item.get("categoryName") or "").strip(),
            "address": str(item.get("address") or item.get("street") or "").strip(),
            "city": str(item.get("city") or "").strip(),
            "phone": str(item.get("phone") or item.get("phoneUnformatted") or "").strip(),
            "website": str(item.get("website") or "").strip(),
            "rating": item.get("totalScore"),
            "reviews_count": int(item.get("reviewsCount") or 0),
            "latitude": loc.get("lat"),
            "longitude": loc.get("lng"),
            "maps_url": str(item.get("url") or "").strip(),
            "permanently_closed": bool(item.get("permanentlyClosed")),
        })

    result = {
        "query": clean_q,
        "location": location.strip(),
        "source_engine": "apify_google_maps",
        "total_found": len(places),
        "places": places,
    }
    _cache_set(ckey, result)
    return result


async def run_facebook_page_intel(
    query_or_url: str,
    token_override: str = "",
) -> dict[str, Any]:
    """Extrai dados públicos de página do Facebook via apify/facebook-pages-scraper."""
    raw_target = query_or_url.strip()
    if not raw_target:
        raise ValueError("Informe a URL ou @handle da página do Facebook.")

    if raw_target.startswith("http://") or raw_target.startswith("https://"):
        page_url = raw_target
    else:
        handle = raw_target.lstrip("@").strip("/")
        page_url = f"https://www.facebook.com/{handle}"

    ckey = _cache_key("fbpage", page_url.lower())
    cached = _cache_get(ckey)
    if cached is not None:
        return cached

    run_input = {
        "startUrls": [{"url": page_url}],
    }
    raw_items = await _call_actor_dataset(
        actor_id=ACTOR_FACEBOOK_PAGES,
        run_input=run_input,
        timeout_secs=55,
        token_override=token_override,
    )

    pages: list[dict[str, Any]] = []
    for item in raw_items[:5]:
        if not isinstance(item, dict):
            continue
        cats = item.get("categories")
        cat_str = ", ".join(str(c) for c in cats[:3]) if isinstance(cats, list) else str(item.get("category") or "")
        pages.append({
            "title": str(item.get("title") or item.get("pageName") or "").strip(),
            "page_url": str(item.get("pageUrl") or item.get("facebookUrl") or page_url).strip(),
            "category": cat_str,
            "followers": int(item.get("followers") or 0),
            "likes": int(item.get("likes") or 0),
            "phone": str(item.get("phone") or "").strip(),
            "email": str(item.get("email") or "").strip(),
            "website": str(item.get("website") or "").strip(),
            "address": str(item.get("address") or "").strip(),
            "intro": str(item.get("intro") or item.get("info") or "")[:280],
            "verified": bool(item.get("verified") or item.get("isVerified")),
        })

    result = {
        "target": page_url,
        "source_engine": "apify_facebook_pages",
        "total_found": len(pages),
        "pages": pages,
    }
    _cache_set(ckey, result)
    return result
