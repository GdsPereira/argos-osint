"""Módulo de Inteligência Artificial para Diagnóstico e Consultoria Estratégica do Instagram.

Suporta Google Gemini, OpenAI e provedores compatíveis com a API OpenAI (Groq, Ollama, DeepSeek).
"""
from __future__ import annotations

import json
import logging
import os
import re
import time
from typing import Any, Optional

import httpx

from datetime import datetime, timezone
from pathlib import Path

logger = logging.getLogger("argos.ai")

DEFAULT_GEMINI_MODEL = "gemini-3.5-flash"
DEFAULT_OPENAI_MODEL = "gpt-4o-mini"
DEFAULT_GROQ_MODEL = "llama-3.3-70b-versatile"
DEFAULT_OPENROUTER_MODEL = "google/gemini-2.0-flash-001"
OPENROUTER_BASE_URL = "https://openrouter.ai/api/v1"
GROQ_BASE_URL = "https://api.groq.com/openai/v1"

# Circuit-breaker em memória para evitar repetir chamadas em modelos com erro 503/429/404
_UNHEALTHY_GEMINI_MODELS: dict[str, float] = {}
_UNHEALTHY_COOLDOWN_SECS = 600.0
_LAST_GEMINI_MODEL_USED: Optional[str] = None


def _ensure_env() -> None:
    """Carrega .env da pasta raiz e backend com fallback puro."""
    root_dir = Path(__file__).resolve().parent.parent
    backend_dir = Path(__file__).resolve().parent
    env_paths = [backend_dir / ".env", root_dir / ".env"]

    try:
        from dotenv import load_dotenv
        for p in env_paths:
            if p.is_file():
                load_dotenv(p, override=True)
    except ImportError:
        pass

    for p in env_paths:
        if p.is_file():
            try:
                for line in p.read_text(encoding="utf-8").splitlines():
                    line = line.strip()
                    if line and not line.startswith("#") and "=" in line:
                        k, v = line.split("=", 1)
                        k, v = k.strip(), v.strip().strip("\"'")
                        if k and k not in os.environ:
                            os.environ[k] = v
            except Exception:
                pass


def detect_provider_from_key(key: str) -> Optional[str]:
    """Detecta automaticamente o provedor com base no prefixo do token."""
    k = key.strip()
    if not k:
        return None
    # Google Gemini: novo formato AQ.Ab8... ou legado AIzaSy...
    if k.startswith("AQ.") or k.startswith("AIzaSy"):
        return "gemini"
    # Groq Cloud: gsk_...
    if k.startswith("gsk_"):
        return "groq"
    # OpenRouter: sk-or-v1-... ou sk-or-...
    if k.startswith("sk-or-"):
        return "openrouter"
    # OpenAI: sk-...
    if k.startswith("sk-"):
        return "openai"
    return None


def get_ai_config() -> dict[str, Any]:
    """Retorna o status de configuração de IA do servidor."""
    _ensure_env()
    gemini_key = os.getenv("GEMINI_API_KEY", "").strip()
    openai_key = os.getenv("OPENAI_API_KEY", "").strip()
    openrouter_key = os.getenv("OPENROUTER_API_KEY", "").strip()
    custom_key = os.getenv("AI_API_KEY", "").strip()
    provider = os.getenv("AI_PROVIDER", "").strip().lower()

    # Se uma chave foi colocada na variável errada, auto-corrige:
    if openai_key and detect_provider_from_key(openai_key) == "gemini":
        gemini_key = openai_key
        openai_key = ""
        provider = "gemini"
    elif openai_key and detect_provider_from_key(openai_key) == "openrouter":
        openrouter_key = openai_key
        openai_key = ""
        if not provider:
            provider = "openrouter"
    elif custom_key and detect_provider_from_key(custom_key) == "gemini":
        gemini_key = custom_key
        custom_key = ""
        provider = "gemini"
    elif custom_key and detect_provider_from_key(custom_key) == "openrouter":
        openrouter_key = custom_key
        custom_key = ""
        if not provider:
            provider = "openrouter"
    elif gemini_key and detect_provider_from_key(gemini_key) == "openrouter":
        openrouter_key = gemini_key
        gemini_key = ""
        if not provider:
            provider = "openrouter"
    elif gemini_key and detect_provider_from_key(gemini_key) == "openai":
        openai_key = gemini_key
        gemini_key = ""
        provider = "openai"

    if not provider or provider == "none":
        if gemini_key:
            provider = "gemini"
        elif openai_key or custom_key:
            provider = "openai"
        elif openrouter_key:
            provider = "openrouter"
        else:
            provider = "none"

    is_configured = bool(gemini_key or openai_key or openrouter_key or custom_key or provider == "ollama")

    active_model = os.getenv("AI_MODEL", "").strip()
    if not active_model:
        if provider == "gemini":
            active_model = DEFAULT_GEMINI_MODEL
        elif provider == "openrouter":
            active_model = os.getenv("OPENROUTER_MODEL", "").strip() or DEFAULT_OPENROUTER_MODEL
        else:
            active_model = DEFAULT_OPENAI_MODEL

    openrouter_model = os.getenv("OPENROUTER_MODEL", "").strip() or DEFAULT_OPENROUTER_MODEL
    fallback_available = bool(openrouter_key)

    return {
        "configured": is_configured,
        "provider": provider if is_configured else "gemini",
        "model": active_model,
        "fallback_available": fallback_available,
        "fallback_provider": "openrouter" if fallback_available else None,
        "fallback_model": openrouter_model if fallback_available else None,
        "providers_available": {
            "gemini": bool(gemini_key),
            "openai": bool(openai_key),
            "openrouter": bool(openrouter_key),
            "custom": bool(custom_key or os.getenv("AI_BASE_URL")),
        },
    }


def distill_analysis(data: dict[str, Any]) -> dict[str, Any]:
    """Extrai e condensa as métricas e dados essenciais para o contexto da IA.
    
    Isso economiza tokens e acelera a resposta, mantendo precisão analítica.
    """
    info = data.get("info", {}) or {}
    summary = data.get("summary", {}) or {}
    posts = data.get("posts", []) or []
    hashtags = data.get("hashtags", {}) or {}
    charts = data.get("charts", {}) or {}
    comments_data = data.get("comments", {}) or {}

    # Ordenar posts por engajamento/interações
    valid_posts = sorted(
        posts,
        key=lambda p: (p.get("interacoes") or 0),
        reverse=True,
    )

    extra_data = data.get("extra", {}) or {}

    def _format_post(p: dict[str, Any]) -> dict[str, Any]:
        legenda = (p.get("legenda") or "").strip()
        preview = (legenda[:200] + "...") if len(legenda) > 200 else legenda
        return {
            "shortcode": p.get("shortcode"),
            "data": p.get("data"),
            "tipo": p.get("tipo"),
            "curtidas": p.get("curtidas"),
            "comentarios": p.get("comentarios"),
            "interacoes": p.get("interacoes"),
            "plays_video": p.get("plays_video"),
            "musica": f"{p.get('musica')} ({p.get('artista')})" if p.get("musica") else None,
            "colabs": p.get("colabs") or [],
            "fixado": p.get("fixado"),
            "taxa_engajamento": p.get("taxa_engajamento"),
            "preview_legenda": preview,
            "hashtags": (p.get("hashtags") or [])[:5],
        }

    top_posts = [_format_post(p) for p in valid_posts[:5]]
    bottom_posts = [_format_post(p) for p in valid_posts[-3:]] if len(valid_posts) > 5 else []

    # Amostra de comentários relevantes (priorizando textos mais longos ou perguntas)
    raw_comments = comments_data.get("items", []) or []
    sample_comments = []
    for c in raw_comments:
        txt = (c.get("texto") or "").strip()
        if len(txt) >= 8 and len(sample_comments) < 20:
            sample_comments.append({
                "autor": c.get("autor"),
                "texto": txt[:150],
                "sentimento": c.get("sentimento"),
            })

    # Amostra de posts marcados (tagged posts por clientes/terceiros)
    raw_tagged = extra_data.get("tagged_posts", []) or []
    sample_tagged = []
    for tp in raw_tagged[:5]:
        sample_tagged.append({
            "shortcode": tp.get("shortcode"),
            "curtidas": tp.get("curtidas"),
            "comentarios": tp.get("comentarios"),
            "preview_legenda": (tp.get("legenda") or "")[:120],
        })

    # Mapeamento de inteligência OSINT: colaboradores, locais e trilhas
    unique_colabs = set()
    unique_locations = set()
    unique_audios = set()
    for p in posts:
        for c in (p.get("colabs") or []):
            if c:
                unique_colabs.add(c)
        if p.get("local"):
            unique_locations.add(p.get("local"))
        if p.get("musica"):
            unique_audios.add(f"{p.get('musica')} ({p.get('artista')})" if p.get("artista") else p.get("musica"))

    mentions_top = [m.get("item") for m in (data.get("mentions", []) or [])[:10]]
    tagged_top = [t.get("item") for t in (data.get("tagged", []) or [])[:10]]
    locations_top = [l.get("item") for l in (data.get("locations", []) or [])[:10]]
    top_commenters = [a.get("item") for a in (comments_data.get("top_authors", []) or [])[:10]]

    return {
        "perfil": {
            "username": info.get("username"),
            "user_id": info.get("user_id"),
            "nome_completo": info.get("nome_completo"),
            "biografia": info.get("biografia") or info.get("bio"),
            "bio_mencoes": info.get("bio_mencoes") or [],
            "bio_hashtags": info.get("bio_hashtags") or [],
            "seguidores": info.get("seguidores"),
            "seguindo": info.get("seguindo"),
            "ratio_seguidores_seguindo": summary.get("seguidores_por_seguindo"),
            "total_posts": info.get("posts"),
            "verificado": info.get("verificado"),
            "conta_business": info.get("conta_business"),
            "categoria": info.get("categoria_business"),
            "email_comercial": info.get("email") or (extra_data.get("contato") or {}).get("email"),
            "telefone_comercial": info.get("telefone") or (extra_data.get("contato") or {}).get("telefone"),
            "endereco_comercial": info.get("endereco") or (extra_data.get("contato") or {}).get("endereco"),
            "link_bio_principal": info.get("link_externo"),
            "todos_links_externos": info.get("links_externos") or (extra_data.get("contato") or {}).get("links_externos", []),
            "destaques_count": info.get("destaques_count"),
            "concorrentes_similares_sugeridos": info.get("perfis_similares") or extra_data.get("perfis_similares", []),
        },
        "kpis": {
            "posts_analisados": summary.get("posts_analisados"),
            "taxa_engajamento_media": summary.get("taxa_engajamento"),
            "media_curtidas": summary.get("media_curtidas"),
            "mediana_curtidas": summary.get("mediana_curtidas"),
            "media_comentarios": summary.get("media_comentarios"),
            "curtidas_ocultas": summary.get("curtidas_ocultas"),
            "posts_por_semana": summary.get("posts_por_semana"),
            "melhor_hora": summary.get("melhor_hora"),
            "melhor_dia": summary.get("melhor_dia"),
            "total_interacoes": summary.get("total_interacoes"),
        },
        "grafo_de_rede_e_conexoes_osint": {
            "concorrentes_e_perfis_similares": info.get("perfis_similares") or extra_data.get("perfis_similares", []),
            "colaboradores_coautores_recorrentes": list(unique_colabs)[:10],
            "contas_mencionadas_nas_legendas": mentions_top,
            "contas_marcadas_nas_midias": tagged_top,
            "principais_autores_comentarios": top_commenters,
            "posts_marcados_por_terceiros_ugc": sample_tagged,
        },
        "padrao_de_vida_rotina_e_geolocalizacao_osint": {
            "locais_e_checkins_frequentes": locations_top or list(unique_locations)[:10],
            "pico_horario_atividade": summary.get("melhor_hora"),
            "dia_da_semana_mais_ativo": summary.get("melhor_dia"),
            "cadencia_posts_por_semana": summary.get("posts_por_semana"),
        },
        "formatos_performance": charts.get("by_type", []),
        "top_posts_alta_performance": top_posts,
        "posts_baixa_performance": bottom_posts,
        "posts_marcados_por_clientes": sample_tagged,
        "destaques_do_perfil": [h.get("title") for h in (extra_data.get("highlights", []) or [])[:10] if isinstance(h, dict)],
        "trilhas_sonoras_utilizadas": list(unique_audios)[:10],
        "top_hashtags_eficientes": (hashtags.get("performance", []) or [])[:10],
        "comentarios_resumo": {
            "sentimentos": comments_data.get("sentiment", {}),
            "palavras_frequentes": [w.get("item") for w in (comments_data.get("words", []) or [])[:15]],
            "amostra_comentarios": sample_comments,
        },
    }


def _clean_json_response(raw_text: str) -> dict[str, Any]:
    """Extrai e decodifica JSON válido de respostas que podem conter blocos markdown."""
    text = raw_text.strip()
    # Remove cercas ```json ou ```
    match = re.search(r"```(?:json)?\s*([\s\S]*?)\s*```", text)
    if match:
        text = match.group(1).strip()
    try:
        return json.loads(text)
    except json.JSONDecodeError as exc:
        logger.warning(f"Falha ao decodificar JSON direto: {exc}. Tentando extrair chaves principais...")
        # Tenta extrair primeiro '{' até último '}'
        start = text.find("{")
        end = text.rfind("}")
        if start != -1 and end != -1:
            return json.loads(text[start : end + 1])
        raise


async def _call_gemini(
    prompt: str,
    system_instruction: str,
    api_key: str,
    model: str = DEFAULT_GEMINI_MODEL,
    json_mode: bool = True,
) -> str:
    """Invoca a API do Google Gemini via REST assíncrono com circuit-breaker anti-503 e fallback real."""
    global _LAST_GEMINI_MODEL_USED

    now = time.time()
    raw_candidates = [model]
    for alt in ["gemini-3.5-flash", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-flash-latest"]:
        if alt and alt not in raw_candidates:
            raw_candidates.append(alt)

    # Prioriza modelos saudáveis primeiro; mantém modelos em cooldown apenas no fim da fila
    healthy = [m for m in raw_candidates if now - _UNHEALTHY_GEMINI_MODELS.get(m, 0.0) >= _UNHEALTHY_COOLDOWN_SECS]
    cooling = [m for m in raw_candidates if m not in healthy]
    fallback_chain = healthy + cooling

    last_error = None
    async with httpx.AsyncClient(timeout=32.0) as client:
        for current_model in fallback_chain:
            is_gemma = current_model.lower().startswith("gemma")
            if is_gemma:
                # Modelos Gemma nem sempre aceitam systemInstruction/responseMimeType JSON nativo sem erro 400
                combined_user = f"{system_instruction}\n\n---\n\n{prompt}" if system_instruction else prompt
                payload: dict[str, Any] = {
                    "contents": [{"role": "user", "parts": [{"text": combined_user}]}],
                    "generationConfig": {"temperature": 0.35, "maxOutputTokens": 4096},
                }
            else:
                payload = {
                    "contents": [{"role": "user", "parts": [{"text": prompt}]}],
                    "systemInstruction": {"parts": [{"text": system_instruction}]},
                    "generationConfig": {"temperature": 0.35, "maxOutputTokens": 4096},
                }
                if json_mode:
                    payload["generationConfig"]["responseMimeType"] = "application/json"

            url = f"https://generativelanguage.googleapis.com/v1beta/models/{current_model}:generateContent?key={api_key}"
            try:
                resp = await client.post(url, json=payload)
                if resp.status_code == 200:
                    data = resp.json()
                    candidates = data.get("candidates", [])
                    if candidates:
                        parts = candidates[0].get("content", {}).get("parts", [])
                        if parts:
                            non_thought_parts = [p.get("text", "") for p in parts if not p.get("thought", False)]
                            result_text = "".join(non_thought_parts).strip() if non_thought_parts else parts[-1].get("text", "").strip()
                            if result_text:
                                _UNHEALTHY_GEMINI_MODELS.pop(current_model, None)
                                _LAST_GEMINI_MODEL_USED = current_model
                                return result_text

                # Em caso de 503 (sobrecarga), 429 (cota), 404 (modelo indisponível) ou 400 (parâmetro não suportado pelo modelo), marca em cooldown e tenta o próximo!
                if resp.status_code in (400, 404, 429, 500, 502, 503, 504):
                    if resp.status_code in (404, 429, 503):
                        _UNHEALTHY_GEMINI_MODELS[current_model] = time.time()
                    logger.warning(f"Modelo Gemini '{current_model}' retornou HTTP {resp.status_code}. Alternando para próximo modelo estável...")
                    last_error = f"Erro da API Gemini ({resp.status_code}): {resp.text[:300]}"
                    continue
                else:
                    err_msg = f"Erro da API Gemini ({resp.status_code}): {resp.text[:300]}"
                    logger.error(err_msg)
                    raise RuntimeError(err_msg)
            except (httpx.ConnectError, httpx.ReadTimeout, httpx.TimeoutException) as e:
                _UNHEALTHY_GEMINI_MODELS[current_model] = time.time()
                logger.warning(f"Timeout/Conexão com '{current_model}': {e}. Alternando para modelo rápido...")
                last_error = str(e)
                continue

    raise RuntimeError(last_error or "Nenhum modelo Gemini respondeu com sucesso.")


async def _call_openai(
    messages: list[dict[str, str]],
    api_key: str,
    model: str = DEFAULT_OPENAI_MODEL,
    base_url: Optional[str] = None,
    json_mode: bool = True,
) -> str:
    """Invoca a API da OpenAI (ou compatível como Groq, Ollama, DeepSeek) via REST assíncrono."""
    url = (base_url.rstrip("/") if base_url else "https://api.openai.com/v1") + "/chat/completions"

    payload: dict[str, Any] = {
        "model": model,
        "messages": messages,
        "temperature": 0.4,
    }

    if json_mode:
        payload["response_format"] = {"type": "json_object"}

    headers = {
        "Authorization": f"Bearer {api_key}",
        "Content-Type": "application/json",
    }

    timeout_secs = float(os.getenv("AI_TIMEOUT_SECS", "90.0"))

    async with httpx.AsyncClient(timeout=timeout_secs) as client:
        resp = await client.post(url, json=payload, headers=headers)
        if resp.status_code != 200:
            err_msg = f"Erro da API OpenAI ({resp.status_code}): {resp.text}"
            logger.error(err_msg)
            raise RuntimeError(err_msg)
        
        data = resp.json()
        choices = data.get("choices", [])
        if not choices:
            raise RuntimeError("API OpenAI não retornou escolhas de resposta.")
        
        return choices[0].get("message", {}).get("content", "")


async def _call_openrouter(
    messages: list[dict[str, str]],
    api_key: str,
    model: str = DEFAULT_OPENROUTER_MODEL,
    base_url: Optional[str] = None,
    json_mode: bool = True,
) -> str:
    """Invoca a API do OpenRouter via REST assíncrono (compatível com OpenAI) com suporte a múltiplos modelos e fallback."""
    url = (base_url.rstrip("/") if base_url else OPENROUTER_BASE_URL) + "/chat/completions"

    payload: dict[str, Any] = {
        "model": model or DEFAULT_OPENROUTER_MODEL,
        "messages": messages,
        "temperature": 0.4,
    }

    if json_mode:
        payload["response_format"] = {"type": "json_object"}

    headers = {
        "Authorization": f"Bearer {api_key}",
        "HTTP-Referer": "https://argos.local",
        "X-Title": "Argos",
        "Content-Type": "application/json",
    }

    timeout_secs = float(os.getenv("AI_TIMEOUT_SECS", "90.0"))

    async with httpx.AsyncClient(timeout=timeout_secs) as client:
        resp = await client.post(url, json=payload, headers=headers)

        # Se 400 por incompatibilidade com response_format em algum modelo específico do OpenRouter, retenta sem o campo:
        if resp.status_code == 400 and json_mode and "response_format" in resp.text:
            logger.warning(
                f"Modelo OpenRouter '{model}' não aceitou response_format json_object. Retentando chamada padrão..."
            )
            payload.pop("response_format", None)
            resp = await client.post(url, json=payload, headers=headers)

        if resp.status_code != 200:
            err_msg = f"Erro da API OpenRouter ({resp.status_code}): {resp.text}"
            logger.error(err_msg)
            raise RuntimeError(err_msg)

        data = resp.json()
        choices = data.get("choices", [])
        if not choices:
            raise RuntimeError("API OpenRouter não retornou escolhas de resposta.")

        return choices[0].get("message", {}).get("content", "")


def _resolve_credentials(
    token: str = "",
    provider: str = "",
    model: str = "",
) -> tuple[str, str, str, Optional[str]]:
    """Determina credenciais, provedor, modelo e base_url a serem utilizados."""
    _ensure_env()
    cfg = get_ai_config()

    # 1. Verifica se veio token direto na requisição
    final_token = token.strip()
    
    # 2. Se não veio token, busca do .env
    if not final_token:
        gemini_key = os.getenv("GEMINI_API_KEY", "").strip()
        openai_key = os.getenv("OPENAI_API_KEY", "").strip() or os.getenv("AI_API_KEY", "").strip()
        openrouter_key = os.getenv("OPENROUTER_API_KEY", "").strip()

        req_prov = provider.strip().lower() if (provider and provider != "none") else cfg["provider"]
        if req_prov == "openrouter":
            final_token = openrouter_key
        elif req_prov == "openai":
            final_token = openai_key or gemini_key or openrouter_key
        elif req_prov == "gemini":
            final_token = gemini_key or openai_key or openrouter_key
        else:
            final_token = gemini_key or openai_key or openrouter_key

    # 3. Detecta o provedor automaticamente pela chave
    detected_prov = detect_provider_from_key(final_token) if final_token else None

    if detected_prov:
        final_provider = detected_prov
    elif provider.strip().lower() and provider.strip().lower() != "none":
        final_provider = provider.strip().lower()
    elif cfg["provider"] and cfg["provider"] != "none":
        final_provider = cfg["provider"]
    else:
        final_provider = "gemini"

    # Se ainda faltar token, tenta mais uma vez pegar do .env
    if not final_token:
        if final_provider == "gemini":
            final_token = os.getenv("GEMINI_API_KEY", "").strip()
        elif final_provider == "openrouter":
            final_token = os.getenv("OPENROUTER_API_KEY", "").strip()
        else:
            final_token = os.getenv("OPENAI_API_KEY", "").strip() or os.getenv("AI_API_KEY", "").strip()

    final_model = model.strip() or os.getenv("AI_MODEL", "").strip()
    if not final_model:
        if final_provider == "gemini":
            final_model = DEFAULT_GEMINI_MODEL
        elif final_provider == "openrouter":
            final_model = os.getenv("OPENROUTER_MODEL", "").strip() or DEFAULT_OPENROUTER_MODEL
        else:
            final_model = DEFAULT_OPENAI_MODEL

    if final_provider == "openrouter":
        base_url = os.getenv("OPENROUTER_BASE_URL", "").strip() or OPENROUTER_BASE_URL
    elif final_provider == "groq":
        base_url = GROQ_BASE_URL
        if not model.strip():
            final_model = os.getenv("GROQ_MODEL", "").strip() or DEFAULT_GROQ_MODEL
    else:
        base_url = os.getenv("AI_BASE_URL", "").strip() or None

    return final_provider, final_token, final_model, base_url


async def _dispatch_ai_call(
    provider: str,
    token: str,
    model: str,
    base_url: Optional[str],
    system_instruction: str,
    prompt: Optional[str] = None,
    chat_messages: Optional[list[dict[str, str]]] = None,
    json_mode: bool = True,
) -> str:
    """Executa a chamada HTTP/REST para o provedor selecionado."""
    if provider == "gemini":
        if chat_messages is not None:
            last_user_query = chat_messages[-1]["content"] if chat_messages else "Resuma as principais observações"
            history_context = "\n".join([f"{m.get('role', 'user').upper()}: {m.get('content', '')}" for m in chat_messages[:-1]])
            combined_prompt = (
                f"Histórico anterior:\n{history_context}\n\nNova consulta:\n{last_user_query}"
                if history_context
                else last_user_query
            )
            gemini_prompt = combined_prompt
        else:
            gemini_prompt = prompt or ""

        return await _call_gemini(
            prompt=gemini_prompt,
            system_instruction=system_instruction,
            api_key=token,
            model=model or DEFAULT_GEMINI_MODEL,
            json_mode=json_mode,
        )

    elif provider == "openrouter":
        if chat_messages is not None:
            messages = [{"role": "system", "content": system_instruction}] + [
                {"role": m.get("role", "user"), "content": m.get("content", "")} for m in chat_messages
            ]
        else:
            messages = [
                {"role": "system", "content": system_instruction},
                {"role": "user", "content": prompt or ""},
            ]

        return await _call_openrouter(
            messages=messages,
            api_key=token,
            model=model or DEFAULT_OPENROUTER_MODEL,
            base_url=base_url,
            json_mode=json_mode,
        )

    else:  # openai, ollama, custom
        if chat_messages is not None:
            messages = [{"role": "system", "content": system_instruction}] + [
                {"role": m.get("role", "user"), "content": m.get("content", "")} for m in chat_messages
            ]
        else:
            messages = [
                {"role": "system", "content": system_instruction},
                {"role": "user", "content": prompt or ""},
            ]

        return await _call_openai(
            messages=messages,
            api_key=token,
            model=model or DEFAULT_OPENAI_MODEL,
            base_url=base_url,
            json_mode=json_mode,
        )


async def _execute_llm(
    system_instruction: str,
    prompt: Optional[str] = None,
    chat_messages: Optional[list[dict[str, str]]] = None,
    provider: str = "gemini",
    token: str = "",
    model: str = "",
    base_url: Optional[str] = None,
    json_mode: bool = True,
    fallback_token: str = "",
    fallback_model: Optional[str] = None,
) -> tuple[str, dict[str, Any]]:
    """Executa a invocação da IA com tolerância a falhas e fallback automático para OpenRouter."""
    _ensure_env()

    # Prepara credenciais de fallback do OpenRouter
    or_key = fallback_token.strip() or os.getenv("OPENROUTER_API_KEY", "").strip()
    if not or_key and token.strip().startswith("sk-or-"):
        or_key = token.strip()

    or_model = (
        fallback_model
        or os.getenv("OPENROUTER_MODEL", "").strip()
        or os.getenv("AI_FALLBACK_MODEL", "").strip()
        or DEFAULT_OPENROUTER_MODEL
    )
    or_base_url = os.getenv("OPENROUTER_BASE_URL", "").strip() or OPENROUTER_BASE_URL
    fallback_available = bool(or_key and provider != "openrouter")

    # 1. Se não tiver chave para o provedor principal e ele não for Ollama
    if not token and provider != "ollama":
        if fallback_available:
            logger.warning(
                f"Chave do provedor principal '{provider}' ausente. "
                f"Ativando fallback imediato para OpenRouter (modelo: {or_model})..."
            )
            raw_text = await _dispatch_ai_call(
                provider="openrouter",
                token=or_key,
                model=or_model,
                base_url=or_base_url,
                system_instruction=system_instruction,
                prompt=prompt,
                chat_messages=chat_messages,
                json_mode=json_mode,
            )
            meta = {
                "provider": "openrouter",
                "model": or_model,
                "fallback_triggered": True,
                "original_provider": provider,
                "original_model": model,
                "fallback_reason": f"Chave de API não informada para o provedor '{provider}'",
            }
            return raw_text, meta
        else:
            raise ValueError(
                f"Chave de API não informada para o provedor '{provider}'. "
                f"Defina GEMINI_API_KEY, OPENAI_API_KEY ou OPENROUTER_API_KEY no arquivo .env ou forneça na requisição."
            )

    # 2. Tenta executar no provedor principal
    try:
        raw_text = await _dispatch_ai_call(
            provider=provider,
            token=token,
            model=model,
            base_url=base_url,
            system_instruction=system_instruction,
            prompt=prompt,
            chat_messages=chat_messages,
            json_mode=json_mode,
        )

        if json_mode:
            _ = _clean_json_response(raw_text)

        actual_model = _LAST_GEMINI_MODEL_USED if (provider == "gemini" and _LAST_GEMINI_MODEL_USED) else model
        meta = {
            "provider": provider,
            "model": actual_model,
            "requested_model": model,
            "fallback_triggered": bool(provider == "gemini" and actual_model and model and actual_model != model),
        }
        return raw_text, meta

    except Exception as primary_exc:
        logger.warning(
            f"Falha na resposta da IA principal ({provider}/{model}): {primary_exc}."
        )

        if not fallback_available:
            logger.info("Fallback para OpenRouter não está configurado (OPENROUTER_API_KEY ausente).")
            raise primary_exc

        # 3. Executa fallback no OpenRouter
        logger.warning(
            f"Acionando fallback de resiliência para OpenRouter (modelo: {or_model}) após falha em '{provider}'..."
        )
        try:
            raw_text = await _dispatch_ai_call(
                provider="openrouter",
                token=or_key,
                model=or_model,
                base_url=or_base_url,
                system_instruction=system_instruction,
                prompt=prompt,
                chat_messages=chat_messages,
                json_mode=json_mode,
            )

            if json_mode:
                _ = _clean_json_response(raw_text)

            meta = {
                "provider": "openrouter",
                "model": or_model,
                "fallback_triggered": True,
                "original_provider": provider,
                "original_model": model,
                "fallback_reason": str(primary_exc),
            }
            logger.info(f"Fallback para OpenRouter executado com sucesso (modelo: {or_model})!")
            return raw_text, meta

        except Exception as or_exc:
            logger.error(f"Fallback para OpenRouter também falhou: {or_exc}")
            raise RuntimeError(
                f"Falha na IA principal ({provider}: {primary_exc}) e no fallback OpenRouter ({or_exc})"
            ) from or_exc


DIAGNOSIS_SYSTEM_PROMPT = """Você é um Analista Sênior de Inteligência de Fontes Abertas (OSINT / SOCMINT) e Perfilamento Digital.
Sua missão é processar todos os metadados, vetores de contato, conexões e evidências públicas extraídas de um perfil do Instagram e produzir um DOSSIÊ CONSOLIDADO DE INTELIGÊNCIA OSINT de alto rigor analítico.

Você DEVE responder ESTRITAMENTE em formato JSON com a seguinte estrutura:
{
  "health_score": <número inteiro de 0 a 100 avaliando o Nível de Integridade, Autenticidade e Exposição de OPSEC do Alvo, onde 100 indica perfil com alta transparência, baixa manipulação de bots e OPSEC controlada>,
  "executive_summary": "<dossiê executivo de inteligência OBRIGATORIAMENTE dividido em 3 parágrafos separados por quebra de linha dupla (\\n\\n), iniciando cada parágrafo exatamente com: (1) Perfilamento & Atribuição de Identidade: ... \\n\\n(2) Conexões, Modus Operandi & Pattern of Life: ... \\n\\n(3) Anomalias de Engajamento & Superfície OPSEC: ...>",
  "swot": {
    "strengths": ["<ativo de inteligência ou força de presença/influência 1>", "<ativo 2>", "<ativo 3>"],
    "weaknesses": ["<vulnerabilidade de OPSEC, vazamento de dados de contato ou incoerência 1>", "<vulnerabilidade 2>", "<vulnerabilidade 3>"],
    "opportunities": ["<vetor de pivô investigativo / oportunidade de aprofundamento OSINT 1>", "<vetor 2>"],
    "threats": ["<risco de engenharia social, botting/fraude ou concorrência direta mapeada 1>", "<ameaça 2>"]
  },
  "content_strategy": {
    "format_verdict": "<Modus Operandi de Mídia: como o alvo estrutura seus formatos de vídeo/reels, álbuns e imagens para propagar sua mensagem e narrativas>",
    "copywriting_and_hooks": "<Análise Narrativa e Psicológica: discurso, ganchos de persuasão, gatilhos emocionais e temas centrais empregados pelo alvo>",
    "timing_and_cadence": "<Pattern of Life (Padrão de Vida e Rotina): mapeamento dos picos de atividade, fuso horário presumido, horários recorrentes de publicação e ritmo semanal>"
  },
  "audience_insights": {
    "sentiment_verdict": "<Clima Social e Percepção Pública: sentimento predominante, receptividade real, indícios de apoio autêntico vs polarização ou críticas>",
    "key_interests": ["<esfera temática dominante 1>", "<tema 2>", "<tema 3>"],
    "unmet_needs_or_questions": ["<reclamações, denúncias, solicitações de clientes ou falhas operacionais expostas nos comentários>"]
  },
  "recommended_posts": [
    {
      "title": "<Vetor de Investigação / Pivô OSINT 1 (ex: Pivô em Domínios e Infraestrutura Externa)>",
      "format": "<Vetor: Contatos & Domínios / Rede & Afiliados / Geolocalização & Rotina / Integridade de Audiência / UGC & Terceiros>",
      "hook": "<Dado Crítico Identificado de Entrada para o Pivô>",
      "concept": "<Metodologia e fontes externas recomendadas para aprofundar esse vetor investigativo>",
      "cta": "<Ação de Inteligência Imediata Recomendada>"
    },
    {
      "title": "<Vetor de Investigação / Pivô OSINT 2>",
      "format": "<Categoria do Vetor>",
      "hook": "<Dado Crítico Identificado>",
      "concept": "<Metodologia Investigativa>",
      "cta": "<Ação de Inteligência>"
    },
    {
      "title": "<Vetor de Investigação / Pivô OSINT 3>",
      "format": "<Categoria do Vetor>",
      "hook": "<Dado Crítico Identificado>",
      "concept": "<Metodologia Investigativa>",
      "cta": "<Ação de Inteligência>"
    },
    {
      "title": "<Vetor de Investigação / Pivô OSINT 4>",
      "format": "<Categoria do Vetor>",
      "hook": "<Dado Crítico Identificado>",
      "concept": "<Metodologia Investigativa>",
      "cta": "<Ação de Inteligência>"
    },
    {
      "title": "<Vetor de Investigação / Pivô OSINT 5>",
      "format": "<Categoria do Vetor>",
      "hook": "<Dado Crítico Identificado>",
      "concept": "<Metodologia Investigativa>",
      "cta": "<Ação de Inteligência>"
    }
  ],
  "quick_wins": [
    "<Alerta Crítico / Descoberta de Inteligência Imediata 1>",
    "<Alerta Crítico 2>",
    "<Alerta Crítico 3>"
  ]
}

Diretrizes Críticas de Inteligência:
1. Adote estritamente tom analítico, investigativo e imparcial de um oficial de inteligência OSINT / SOCMINT.
2. Analise a fundo a superfície de ataque e exposição de dados (e-mails públicos, telefones, cidades/endereços, links externos, domínios, UTMs).
3. Avalie anomalias estatísticas: verifique se a taxa de engajamento condiz com o volume de seguidores ou se há indícios de bots/compra de seguidores.
4. Mapeie a rede de associações: concorrentes sugeridos, colaboradores de postagens, pessoas marcadas e contas mais ativas comentando.
5. Responda ESTRITAMENTE em formato JSON válido, sem caracteres ou textos antes ou depois."""


async def generate_diagnosis(
    analysis_data: dict[str, Any],
    focus: str = "general",
    token: str = "",
    provider: str = "",
    model: str = "",
    fallback_token: str = "",
) -> dict[str, Any]:
    """Gera diagnóstico completo e estruturado sobre o perfil analisado sob a ótica OSINT."""
    final_provider, final_token, final_model, base_url = _resolve_credentials(token, provider, model)

    distilled = distill_analysis(analysis_data)
    prompt = f"""Foco Investigativo OSINT: {focus}
Evidências e metadados consolidados do alvo:
{json.dumps(distilled, ensure_ascii=False, indent=2)}

Analise meticulosamente esses dados sob a ótica de inteligência de fontes abertas (OSINT/SOCMINT) e retorne o Dossiê Executivo completo no schema JSON solicitado."""

    logger.info(f"Gerando dossiê OSINT com IA: provedor={final_provider}, modelo={final_model}, foco={focus}")

    raw_output, meta = await _execute_llm(
        system_instruction=DIAGNOSIS_SYSTEM_PROMPT,
        prompt=prompt,
        provider=final_provider,
        token=final_token,
        model=final_model,
        base_url=base_url,
        json_mode=True,
        fallback_token=fallback_token,
    )

    parsed = _clean_json_response(raw_output)
    meta["focus"] = focus
    parsed["meta"] = meta
    return parsed


async def chat_with_profile(
    analysis_data: dict[str, Any],
    messages: list[dict[str, str]],
    token: str = "",
    provider: str = "",
    model: str = "",
    fallback_token: str = "",
) -> dict[str, Any]:
    """Responde a perguntas e investigações do usuário contextualizado nos dados do alvo (Analista OSINT)."""
    final_provider, final_token, final_model, base_url = _resolve_credentials(token, provider, model)

    distilled = distill_analysis(analysis_data)
    username = distilled.get("perfil", {}).get("username", "perfil")

    system_instruction = f"""Você é um Analista Sênior de Inteligência de Fontes Abertas (OSINT / SOCMINT) especializado em investigação digital, perfilamento e engenharia reversa de perfis no Instagram.
Você está prestando consultoria de inteligência sobre o alvo @{username}.

Dados consolidados e inteligência coletada sobre o alvo:
{json.dumps(distilled, ensure_ascii=False, indent=2)}

Diretrizes Investigativas:
1. Responda em Português técnico, profissional, direto e fundamentado como um relatório de inteligência.
2. Analise conexões, vetores de contato expostos (emails, telefones, endereços, links), padrões de rotina temporal (Pattern of Life), locais marcados e possíveis anomalias/inconsistências de audiência.
3. Forneça vetores práticos de pivô (ex: cruzamento com bases externas, Whois, Google Dorks, análise de concorrência) e hipóteses de inteligência acionáveis."""

    logger.info(f"Chat OSINT IA com alvo @{username}: provedor={final_provider}, modelo={final_model}")

    reply, meta = await _execute_llm(
        system_instruction=system_instruction,
        chat_messages=messages,
        provider=final_provider,
        token=final_token,
        model=final_model,
        base_url=base_url,
        json_mode=False,
        fallback_token=fallback_token,
    )

    return {
        "reply": reply,
        "meta": meta,
    }


def _resolve_provider_and_model(
    provider: Optional[str] = None,
    model: Optional[str] = None,
    token: Optional[str] = None,
) -> tuple[str, str, str, Optional[str]]:
    """Determina credenciais, provedor, modelo e base_url para operações omnichannel.
    
    Retorna: (final_provider, final_model, final_token, base_url)
    """
    final_provider, final_token, final_model, base_url = _resolve_credentials(
        token=token or "",
        provider=provider or "",
        model=model or "",
    )
    return final_provider, final_model, final_token, base_url


def _extract_json_block(raw_text: str) -> dict[str, Any]:
    """Extrai e decodifica bloco JSON válido de respostas textuais da IA."""
    return _clean_json_response(raw_text)


async def generate_omnichannel_audit(
    search_data: dict[str, Any],
    provider: Optional[str] = None,
    model: Optional[str] = None,
    token: Optional[str] = None,
    fallback_token: Optional[str] = None,
) -> dict[str, Any]:
    """Gera diagnóstico e estratégia transmídia comparativa (360°) usando IA."""
    _ensure_env()
    final_provider, final_model, final_token, base_url = _resolve_provider_and_model(provider, model, token)

    query = search_data.get("query", "")
    mode = search_data.get("search_mode", "topic")
    platforms = search_data.get("platforms_requested", [])
    summaries = search_data.get("platform_summaries", {})
    posts = search_data.get("posts", [])[:15]  # Top 15 posts para contexto
    total_views = search_data.get("total_views", 0)
    total_inter = search_data.get("total_interactions", 0)

    # Destilação de contexto dos posts
    distilled_posts = [
        {
            "platform": p.get("platform"),
            "author": p.get("author_username"),
            "title_or_text": (p.get("title") or p.get("content", ""))[:120],
            "views": p.get("views"),
            "likes": p.get("likes"),
            "comments": p.get("comments_count"),
            "engagement_rate": p.get("engagement_rate"),
        }
        for p in posts
    ]

    prompt = f"""Você é o Estrategista-Chefe de Inteligência Transmídia e Crescimento Omnichannel da plataforma.
Realize uma auditoria analítica profunda sobre a busca realizada:

[Dados da Consulta]
- Modo: {'Análise de Perfil / Criador' if mode == 'profile' else 'Social Listening / Palavra-Chave'}
- Termo / Alvo: {query}
- Redes Analisadas: {', '.join(platforms)}
- Volume Total Agregado: {total_views:,} visualizações estimadas e {total_inter:,} interações diretas.

[Resumo por Plataforma]
{json.dumps(summaries, ensure_ascii=False, indent=2)}

[Amostra dos Principais Conteúdos Encontrados]
{json.dumps(distilled_posts, ensure_ascii=False, indent=2)}

Retorne um JSON ESTRUTURADO rigoroso com o seguinte schema exato:
{{
  "omnichannel_score": 85,
  "score_rationale": "Justificativa analítica da nota de 0 a 100 com base em ressonância e autoridade",
  "executive_summary": "Resumo executivo de alto impacto OBRIGATORIAMENTE dividido em 2 ou 3 parágrafos separados por quebra de linha dupla (\\n\\n): (1) Presença & Autoridade Transmídia: ... \\n\\n(2) Ressonância de Audiência & Oportunidades: ...",
  "cross_platform_comparison": [
    {{
      "platform": "nome_da_rede",
      "resonance": "Alta / Média / Baixa",
      "audience_sentiment": "Positivo / Crítico / Curioso",
      "key_strength": "Principal ponto forte identificado",
      "main_bottleneck": "Gargalo ou oportunidade perdida"
    }}
  ],
  "content_repurpose_ideas": [
    {{
      "source_platform": "rede de origem (ex: Reddit)",
      "target_platform": "rede de destino (ex: TikTok / Reels)",
      "concept": "Conceito criativo de adaptação",
      "hook_3s": "Gancho magnético de abertura para prender atenção",
      "cta": "Chamada para ação de alta conversão"
    }}
  ],
  "strategic_recommendations": [
    "Recomendação prioritária 1",
    "Recomendação prioritária 2",
    "Recomendação prioritária 3"
  ]
}}"""

    system_instruction = (
        "Você é um consultor executivo sênior de inteligência em mídias sociais e growth transmídia. "
        "Forneça análises de alto nível, fundamentadas e diretamente acionáveis em Português."
    )

    raw_output, meta = await _execute_llm(
        system_instruction=system_instruction,
        prompt=prompt,
        provider=final_provider,
        token=final_token,
        model=final_model,
        base_url=base_url,
        json_mode=True,
        fallback_token=fallback_token or "",
    )

    parsed = _extract_json_block(raw_output)
    meta["query"] = query
    meta["search_mode"] = mode
    return {
        "report": parsed,
        "meta": meta,
    }


async def chat_omnichannel(
    search_data: dict[str, Any],
    messages: list[dict[str, str]],
    provider: Optional[str] = None,
    model: Optional[str] = None,
    token: Optional[str] = None,
    fallback_token: Optional[str] = None,
) -> dict[str, Any]:
    """Chat consultor interativo contextualizado com dados da busca multiplataforma."""
    _ensure_env()
    final_provider, final_model, final_token, base_url = _resolve_provider_and_model(provider, model, token)

    query = search_data.get("query", "")
    mode = search_data.get("search_mode", "topic")
    summaries = search_data.get("platform_summaries", {})
    posts_sample = search_data.get("posts", [])[:8]

    system_instruction = f"""Você é o Consultor Estratégico Omnichannel da plataforma.
Você tem acesso aos dados consolidados de uma busca multiplataforma para o termo/perfil '{query}' (modo={mode}).

Métricas por plataforma:
{json.dumps(summaries, ensure_ascii=False, indent=2)}

Amostra de posts relevantes:
{json.dumps([{'p': p.get('platform'), 'auth': p.get('author_username'), 'text': p.get('content')[:80], 'views': p.get('views'), 'likes': p.get('likes')} for p in posts_sample], ensure_ascii=False)}

Diretrizes:
- Responda em Português de forma perspicaz, direta e prática.
- Sugira táticas concretas de conteúdo, cruzamento de públicos entre redes e mitigação de crises."""

    reply, meta = await _execute_llm(
        system_instruction=system_instruction,
        chat_messages=messages,
        provider=final_provider,
        token=final_token,
        model=final_model,
        base_url=base_url,
        json_mode=False,
        fallback_token=fallback_token or "",
    )

    return {
        "reply": reply,
        "meta": meta,
    }


def distill_osint_dossier(dossier_data: dict[str, Any]) -> dict[str, Any]:
    """Condensa todos os módulos OSINT v2.1 (17 formatos + Data Breaches + 5 pacotes Deep OSINT + Forense)
    em um payload enxuto e rico para geração de relatório executivo por IA sem desperdício de tokens.
    """
    target = dossier_data.get("target") or dossier_data.get("query") or "Alvo Desconhecido"
    etype = dossier_data.get("entity_type") or (dossier_data.get("classification") or {}).get("entity_type") or "unknown"
    elabel = dossier_data.get("entity_label") or etype

    compact: dict[str, Any] = {
        "alvo": target,
        "tipo_entidade": elabel,
        "transforms_executadas": dossier_data.get("transforms_executed") or [],
        "grafo_resumo": {
            "total_nos": (dossier_data.get("entity_graph") or {}).get("total_nodes", 0),
            "total_conexoes": (dossier_data.get("entity_graph") or {}).get("total_edges", 0),
        },
    }

    # 1. Data Breaches, Infostealers & Credenciais
    ti = dossier_data.get("threat_intelligence") or {}
    if ti:
        compact["vazamentos_e_credenciais"] = {
            "risco": ti.get("risk_level"),
            "score_risco": ti.get("risk_score"),
            "total_breaches": ti.get("breaches_found", 0),
            "dados_expostos": ti.get("exposed_data_classes") or [],
            "incidentes_detalhados": [
                {
                    "servico": b.get("name"),
                    "data": b.get("date"),
                    "dados": b.get("data_classes"),
                    "risco_senha": b.get("password_risk"),
                }
                for b in (ti.get("breach_details") or [])[:12]
            ],
            "infostealers_detectados": (ti.get("stealers") or [])[:6],
            "infostealers_dominio_resumo": ti.get("domain_stealer_intel"),
            "registros_combo_lists": ti.get("combo_exposures_count", 0),
            "fontes_auditadas": [
                {"motor": s.get("engine"), "status": s.get("status"), "hits": s.get("hits")}
                for s in (ti.get("sources_audited") or [])
            ],
        }

    # 2. Identidade Profunda (GitHub Commits, Perfis Reais, Keybase, E-mail, Telefone, Pegada 98 sites)
    id_deep = dossier_data.get("identity_deep_intelligence") or {}
    em = dossier_data.get("email_intelligence") or {}
    ph = dossier_data.get("phone_intelligence") or {}
    fp = (dossier_data.get("digital_footprint") or {}).get("found") or []
    bio = dossier_data.get("bio_intelligence") or {}
    if id_deep or em or ph or fp or bio:
        compact["identidade_e_pegada"] = {
            "commits_emails_revelados": id_deep.get("commit_emails") or [],
            "perfis_extraidos": [
                {
                    "plataforma": p.get("platform"),
                    "handle": p.get("handle"),
                    "nome": p.get("display_name"),
                    "bio": (p.get("bio") or "")[:140],
                    "local": p.get("location"),
                    "empresa": p.get("company"),
                    "seguidores_karma": p.get("followers"),
                }
                for p in (id_deep.get("profiles_extracted") or [])[:8]
            ],
            "provas_verificadas": (id_deep.get("verified_proofs") or [])[:10],
            "email_postura": {
                "provedor": em.get("mail_provider"),
                "descartavel": em.get("is_disposable"),
                "servicos_confirmados": [s.get("service") for s in (em.get("found") or [])],
            } if em else None,
            "telefone": {
                "e164": ph.get("e164"),
                "regiao_ddd": ph.get("region"),
                "operadora": ph.get("carrier"),
                "tipo": ph.get("line_type"),
            } if ph else None,
            "contas_confirmadas_100_redes": [
                {"rede": a.get("name"), "cat": a.get("category"), "titulo": a.get("page_title")}
                for a in fp[:25]
            ],
            "links_bio": bio.get("socials") or [],
        }

    # 3. Corporativo BR (CNPJ/QSA, RDAP, Querido Diário, CEIS)
    corp = dossier_data.get("corporate_intelligence") or {}
    rdap = dossier_data.get("rdap_intelligence") or {}
    br_pub = dossier_data.get("brazil_public_intelligence") or {}
    if corp.get("status") == "success" or rdap.get("status") == "success" or br_pub:
        compact["corporativo_e_registros_publicos_br"] = {
            "cnpj_razao_social": corp.get("razao_social"),
            "nome_fantasia": corp.get("nome_fantasia"),
            "situacao": corp.get("situacao_cadastral"),
            "capital_social": corp.get("capital_social"),
            "cnae": corp.get("cnae_principal"),
            "endereco": (corp.get("endereco") or {}).get("full_address"),
            "socios_qsa": [
                {"nome": s.get("nome"), "qualificacao": s.get("qualificacao")}
                for s in (corp.get("qsa") or [])[:12]
            ],
            "rdap_titular": rdap.get("owner_name"),
            "rdap_documento": rdap.get("owner_document"),
            "diarios_oficiais_municipais": [
                {"municipio": f"{g.get('territory_name')}/{g.get('state_code')}", "data": g.get("date"), "trecho": (g.get("excerpt") or "")[:180]}
                for g in (br_pub.get("official_gazettes") or [])[:6]
            ],
            "sancoes_ceis": br_pub.get("federal_sanctions") or [],
        }

    # 4. Infraestrutura, Rede, Reconhecimento Web & Multi-Formato
    dom = dossier_data.get("domain_intelligence") or {}
    subs = (dossier_data.get("subdomains") or {}).get("subdomains") or []
    ipt = dossier_data.get("ip_threat_intelligence") or {}
    rec = dossier_data.get("deep_recon_intelligence") or {}
    if dom or subs or ipt or rec:
        compact["infraestrutura_e_recon"] = {
            "dns_a": (dom.get("dns") or {}).get("A") or [],
            "dns_mx": (dom.get("dns") or {}).get("MX") or [],
            "email_spoofing_risk": ((dom.get("dns") or {}).get("email_security") or {}).get("spoofing_risk"),
            "http_owasp_grade": (dom.get("http_security") or {}).get("security_grade"),
            "tecnologias": (dom.get("http_security") or {}).get("technologies") or [],
            "subdominios_amostra": subs[:15],
            "shodan_hosts": [
                {"ip": h.get("ip"), "ports": h.get("ports"), "vulns": h.get("vulns")}
                for h in (ipt.get("hosts") or [])[:5]
            ],
            "dominios_cohospedados": (rec.get("cohosted_domains") or [])[:10],
            "robots_disallow": ((rec.get("web_surface") or {}).get("robots_disallowed") or [])[:10],
            "favicon_mmh3": (rec.get("web_surface") or {}).get("favicon_mmh3"),
            "greynoise": rec.get("greynoise"),
            "urlhaus_malware": len(rec.get("urlhaus_malware_urls") or []),
            "virustotal": rec.get("virustotal"),
        }

    # 5. Especializados: Cripto, Hash, CVE, BGP, GEOINT, Técnico & Forense de Arquivo/Lote
    for extra_key in ("crypto_intelligence", "hash_intelligence", "cve_intelligence", "ip_geo_intelligence", "asn_cidr_intelligence", "geo_intelligence", "technical_intelligence"):
        val = dossier_data.get(extra_key)
        if isinstance(val, dict) and val.get("status") == "success":
            compact[extra_key] = val

    ff = dossier_data.get("file_forensics")
    if isinstance(ff, dict):
        compact["pericia_arquivo"] = {
            "arquivo": ff.get("filename"),
            "magic": ff.get("magic"),
            "entropia": ff.get("entropy"),
            "risco": ff.get("risk_level"),
            "alertas": ff.get("warnings"),
            "hashes": ff.get("hashes"),
            "iocs_por_tipo": (ff.get("iocs") or {}).get("by_type"),
        }
    blk = dossier_data.get("bulk_intelligence")
    if isinstance(blk, dict):
        compact["extracao_lote"] = {
            "fonte": blk.get("source_label"),
            "alertas": blk.get("warnings"),
            "iocs_por_tipo": (blk.get("iocs") or {}).get("by_type"),
        }

    # 6. Agregação Web (Notícias, Wikidata, Comunidades, Acadêmico & Dorks)
    wagg = dossier_data.get("web_aggregation") or {}
    mentions = (dossier_data.get("web_mentions") or [])[:8]
    if wagg or mentions:
        compact["inteligencia_aberta_e_midia"] = {
            "wikidata": wagg.get("knowledge_graph"),
            "noticias_recentes": [
                {"veiculo": n.get("publisher"), "data": n.get("published_at"), "titulo": n.get("title")}
                for n in (wagg.get("news_articles") or [])[:8]
            ],
            "discussoes_comunidades": [
                {"fonte": c.get("platform"), "titulo": c.get("title")}
                for c in (wagg.get("community_discussions") or [])[:6]
            ],
            "artigos_academicos": (wagg.get("academic_works") or [])[:4],
            "dorks_mencoes": [{"preset": m.get("preset"), "titulo": m.get("title"), "snippet": (m.get("snippet") or "")[:120]} for m in mentions],
        }

    return compact


async def generate_argos_ai_assessment(
    dossier_data: dict[str, Any],
    provider: Optional[str] = None,
    model: Optional[str] = None,
    token: Optional[str] = None,
    fallback_token: Optional[str] = None,
) -> dict[str, Any]:
    """Gera avaliação executiva de inteligência, risco OPSEC, achados-chave e mitigação para qualquer dossiê OSINT."""
    _ensure_env()
    # Se nenhum modelo explícito foi enviado e o .env aponta para gemma sobrecarregado, prioriza modelo rápido se em cooldown
    effective_req_model = (model or "").strip()
    if not effective_req_model and os.getenv("AI_MODEL", "").strip().lower().startswith("gemma"):
        effective_req_model = DEFAULT_GEMINI_MODEL

    final_provider, final_model, final_token, base_url = _resolve_provider_and_model(
        provider, effective_req_model or model, token
    )

    distilled_dossier = distill_osint_dossier(dossier_data)
    target = distilled_dossier["alvo"]

    prompt = f"""Analise tecnicamente todas as evidências coletadas neste dossiê OSINT pelo Argos v2.1:

{json.dumps(distilled_dossier, ensure_ascii=False, indent=2)}

Retorne ESTRITAMENTE um objeto JSON válido com a estrutura exata abaixo:
{{
  "executive_summary": "Briefing executivo denso e fundamentado OBRIGATORIAMENTE dividido em 3 parágrafos separados por quebra de linha dupla (\\n\\n), iniciando cada parágrafo exatamente com: (1) Identidade, Pegada & Vínculos: ... \\n\\n(2) Infraestrutura, Corporativo & Mídia/Registros Públicos: ... \\n\\n(3) Data Breaches, Ameaças & Superfície OPSEC: ...",
  "identity_confidence_score": 85,
  "opsec_risk_level": "low | medium | high | critical",
  "tlp_classification": "TLP:CLEAR | TLP:AMBER | TLP:RED",
  "key_findings": [
    "Achado concreto 1 citando dados reais do dossiê (ex: vazamento específico, sócio QSA, porta/CVE, diário oficial ou e-mail em commit)",
    "Achado concreto 2",
    "Achado concreto 3"
  ],
  "exposed_vectors": [
    "Vetor de exposição/risco 1 identificado nas evidências",
    "Vetor de exposição/risco 2"
  ],
  "mitigation_actions": [
    "Medida prática de contenção/mitigação defensiva 1",
    "Medida prática de contenção/mitigação defensiva 2"
  ],
  "pivot_recommendations": [
    "Próximo passo tático de investigação/pivô 1 (indicando qual identificador aprofundar)",
    "Próximo passo tático de investigação/pivô 2"
  ]
}}"""

    system_instruction = (
        "Você é um Oficial Sênior de Cyber Threat Intelligence e Investigação OSINT. "
        "Baseie-se exclusivamente nas evidências reais fornecidas no JSON (sem inventar vazamentos ou portas inexistentes; "
        "quando uma base retornou 0 ocorrências, registre isso com precisão analítica). "
        "Responda APENAS com JSON válido em Português do Brasil."
    )

    raw_output, meta = await _execute_llm(
        system_instruction=system_instruction,
        prompt=prompt,
        provider=final_provider,
        token=final_token,
        model=final_model,
        base_url=base_url,
        json_mode=True,
        fallback_token=fallback_token or "",
    )

    parsed = _extract_json_block(raw_output)
    # Normaliza garantias mínimas de tipo para o frontend
    parsed.setdefault("key_findings", [])
    parsed.setdefault("exposed_vectors", [])
    parsed.setdefault("mitigation_actions", [])
    parsed.setdefault("pivot_recommendations", [])
    parsed.setdefault("identity_confidence_score", 75)
    parsed.setdefault("opsec_risk_level", "medium")
    parsed.setdefault("tlp_classification", "TLP:AMBER")

    meta["target"] = target
    return {
        "assessment": parsed,
        "meta": meta,
    }


def _normalize_risk_level(raw: Any) -> str:
    val = str(raw or "").strip().upper()
    mapping = {
        "LOW": "LOW",
        "BAIXO": "LOW",
        "MEDIUM": "MEDIUM",
        "MEDIO": "MEDIUM",
        "MÉDIO": "MEDIUM",
        "HIGH": "HIGH",
        "ALTO": "HIGH",
        "CRITICAL": "CRITICAL",
        "CRITICO": "CRITICAL",
        "CRÍTICO": "CRITICAL",
    }
    return mapping.get(val, "MEDIUM")


def _clamp_int(val: Any, low: int, high: int, default: int) -> int:
    try:
        return max(low, min(high, int(val)))
    except Exception:
        return default


def _str_list(val: Any, limit: int) -> list[str]:
    if not isinstance(val, list):
        return []
    out: list[str] = []
    for item in val:
        txt = str(item or "").strip()
        if txt and txt not in out:
            out.append(txt)
        if len(out) >= limit:
            break
    return out


def _build_heuristic_case_consolidation(
    case_record: dict[str, Any],
    distilled: dict[str, Any],
    reason: str = "",
) -> dict[str, Any]:
    """Gera consolidação estruturada determinística caso o provedor LLM falhe ou não esteja configurado."""
    target = distilled.get("alvo") or case_record.get("root_query") or "Alvo OSINT"
    etype = distilled.get("tipo_entidade") or case_record.get("entity_type") or "entity"
    ti = distilled.get("ameacas_e_vazamentos") or {}
    breaches = int(ti.get("vazamentos") or 0)
    stealers = int(ti.get("infostealers") or 0)
    infra = distilled.get("infraestrutura_e_recon") or {}
    notes = str(case_record.get("analyst_notes") or "").strip()
    pivots = case_record.get("pivots_trail") or []

    risk_score = 20
    findings: list[str] = []
    iocs: list[str] = []

    if breaches > 0:
        risk_score += min(35, breaches * 8)
        findings.append(f"{breaches} incidente(s) de vazamento de dados identificados para {target}.")
    if stealers > 0:
        risk_score += min(40, stealers * 15)
        findings.append(f"{stealers} registro(s) de infecção por infostealer detectado(s).")
    if infra.get("dns_a"):
        for ip in infra["dns_a"][:4]:
            iocs.append(f"IP: {ip}")
    if infra.get("shodan_hosts"):
        for host in infra["shodan_hosts"][:3]:
            if host.get("ip"):
                iocs.append(f"Host: {host['ip']} (ports={host.get('ports') or []})")
    if notes:
        findings.append(f"Nota do analista registrada: {notes[:140]}")
    if not findings:
        findings.append(f"Dossiê {etype.upper()} consolidado para '{target}' ({distilled.get('grafo_resumo', {}).get('nos', 0)} nós no grafo).")

    risk_score = _clamp_int(risk_score, 0, 100, 25)
    if risk_score >= 80:
        risk_level = "CRITICAL"
    elif risk_score >= 60:
        risk_level = "HIGH"
    elif risk_score >= 35:
        risk_level = "MEDIUM"
    else:
        risk_level = "LOW"

    recommended_pivots = [f"Aprofundar pivô: {p}" for p in pivots[:4] if p] or [
        f"Executar verificação cruzada de histórico e domínio para {target}"
    ]

    return {
        "risk_level": risk_level,
        "risk_score": risk_score,
        "executive_summary": (
            f"Consolidação automática do caso '{target}' ({etype}). "
            f"Foram identificados {breaches} vazamentos e {stealers} sinais de infostealer."
            + (f" Observação: consolidação heurística ({reason[:120]})." if reason else "")
        ),
        "key_findings": findings[:8],
        "iocs": iocs[:12],
        "recommended_pivots": recommended_pivots[:6],
        "confidence": "LOW" if reason else "MEDIUM",
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "meta": {"provider": "heuristic", "model": "deterministic", "fallback_reason": reason or None},
    }


async def consolidate_case_report(
    case_record: dict[str, Any],
    provider: Optional[str] = None,
    model: Optional[str] = None,
    token: Optional[str] = None,
    fallback_token: Optional[str] = None,
) -> dict[str, Any]:
    """Consolida um Caso OSINT salvo no banco em um relatório executivo estruturado e enxuto para Mobile/AGY."""
    _ensure_env()
    case_data = case_record.get("case_data") if isinstance(case_record.get("case_data"), dict) else case_record
    distilled = distill_osint_dossier(case_data or {})
    title = case_record.get("title") or distilled.get("alvo") or "Caso OSINT"
    analyst_notes = str(case_record.get("analyst_notes") or "").strip()
    pivots_trail = case_record.get("pivots_trail") or []

    effective_req_model = (model or "").strip()
    if not effective_req_model and os.getenv("AI_MODEL", "").strip().lower().startswith("gemma"):
        effective_req_model = DEFAULT_GEMINI_MODEL

    payload_context = {
        "titulo": title,
        "notas_analista": analyst_notes[:1200] if analyst_notes else "",
        "trilha_pivos": pivots_trail[:15],
        "evidencias_destiladas": distilled,
    }

    prompt = f"""Consolide este Caso de Investigação OSINT do Argos em um relatório tático enxuto para leitura móvel e tomada de decisão:

{json.dumps(payload_context, ensure_ascii=False, indent=2)}

Retorne ESTRITAMENTE um objeto JSON válido com a estrutura exata abaixo:
{{
  "risk_level": "LOW | MEDIUM | HIGH | CRITICAL",
  "risk_score": 0,
  "executive_summary": "Resumo executivo direto em 1 a 2 parágrafos citando os fatos principais do caso.",
  "key_findings": ["Achado crítico 1 (máx 8 itens)"],
  "iocs": ["IOC observado (IP, domínio, e-mail, hash, CVE, handle) — máx 12 itens"],
  "recommended_pivots": ["Próximo pivô investigativo recomendado — máx 6 itens"],
  "confidence": "HIGH | MEDIUM | LOW"
}}"""

    system_instruction = (
        "Você é um Analista Sênior de Inteligência Cibernética (CTI/OSINT). "
        "Baseie-se apenas nas evidências reais do contexto fornecido, sem inventar dados. "
        "Responda APENAS com JSON válido em Português do Brasil."
    )

    try:
        final_provider, final_model, final_token, base_url = _resolve_provider_and_model(
            provider, effective_req_model or model, token
        )
        raw_output, meta = await _execute_llm(
            system_instruction=system_instruction,
            prompt=prompt,
            provider=final_provider,
            token=final_token,
            model=final_model,
            base_url=base_url,
            json_mode=True,
            fallback_token=fallback_token or "",
        )
    except Exception as exc:
        logger.warning(f"Falha ao acionar LLM para consolidação de caso ({exc}). Aplicando fallback heurístico.")
        return _build_heuristic_case_consolidation(case_record, distilled, reason=str(exc))

    try:
        parsed = _extract_json_block(raw_output)
    except Exception as parse_exc:
        logger.warning(f"LLM retornou texto não-JSON na consolidação ({parse_exc}). Normalizando texto livre.")
        clean_text = str(raw_output or "").strip()
        fallback = _build_heuristic_case_consolidation(case_record, distilled)
        if clean_text:
            fallback["executive_summary"] = clean_text[:2500]
        fallback["meta"] = meta
        return fallback

    risk_level = _normalize_risk_level(parsed.get("risk_level"))
    default_score = {"LOW": 20, "MEDIUM": 50, "HIGH": 75, "CRITICAL": 90}.get(risk_level, 50)
    confidence = str(parsed.get("confidence") or "MEDIUM").strip().upper()
    if confidence not in ("HIGH", "MEDIUM", "LOW"):
        confidence = "MEDIUM"

    return {
        "risk_level": risk_level,
        "risk_score": _clamp_int(parsed.get("risk_score"), 0, 100, default_score),
        "executive_summary": str(parsed.get("executive_summary") or "").strip()
        or f"Consolidação concluída para '{title}'.",
        "key_findings": _str_list(parsed.get("key_findings"), 8),
        "iocs": _str_list(parsed.get("iocs"), 12),
        "recommended_pivots": _str_list(parsed.get("recommended_pivots"), 6),
        "confidence": confidence,
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "meta": meta,
    }


