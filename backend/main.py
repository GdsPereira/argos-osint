"""API do Argos (FastAPI).

Rodar:  uvicorn main:app --reload --port 8000
"""
from __future__ import annotations

import asyncio
import logging
import os
import re
import sys
import time
from pathlib import Path
from typing import Any, Callable, Literal, Optional

# Configura logging estruturado no console para permitir acompanhamento verbose
logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] [Argos] %(message)s",
    datefmt="%H:%M:%S",
    stream=sys.stdout,
)
logger = logging.getLogger("argos")

backend_dir = str(Path(__file__).resolve().parent)
if backend_dir not in sys.path:
    sys.path.insert(0, backend_dir)

from urllib.parse import urljoin, urlparse
import hmac
import anyio
import httpx
from fastapi import FastAPI, File, Form, HTTPException, Request, Response, UploadFile
from fastapi.responses import FileResponse, JSONResponse, PlainTextResponse, StreamingResponse
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from collectors.entity_intel import is_safe_url_strict
from collectors.osint_collector import is_safe_url

def _load_env_files() -> None:
    """Carrega .env da pasta backend e da raiz do projeto com fallback puro."""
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

    # Fallback caso alguma variável ainda não esteja no os.environ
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

from contextlib import asynccontextmanager

_load_env_files()

import ai_service
import analytics
import collector as co
import collector_apify as ca
import collector_graph as cg
import database
from jobs import JobStatus, job_manager
import repository


@asynccontextmanager
async def lifespan(app: FastAPI):
    """Gerencia ciclo de vida da aplicação com inicialização resiliente do banco."""
    logger.info("Inicializando conexão com banco de dados PostgreSQL...")
    await database.init_db()
    yield


app = FastAPI(title="Argos OSINT API - Threat Intelligence & Reconnaissance", lifespan=lifespan)
app.add_middleware(
    CORSMiddleware,
    allow_origins=[
        "http://localhost:4200",
        "http://127.0.0.1:4200",
        "https://argos-api.gabesp.com.br",
    ],
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.middleware("http")
async def argos_api_token_auth_middleware(request: Request, call_next):
    """Middleware opcional de blindagem por Token (Bearer ou X-API-Key / X-Argos-Token).
    Quando ARGOS_API_TOKEN está definido no ambiente, exige autenticação em todas as rotas /api/*
    (exceto OPTIONS e /api/health para healthcheck interno do container).
    """
    if request.method == "OPTIONS":
        return await call_next(request)

    path = request.url.path
    if path == "/api/health":
        return await call_next(request)

    expected_token = os.getenv("ARGOS_API_TOKEN", "").strip()
    if expected_token and (path.startswith("/api/") or path == "/api"):
        auth_header = request.headers.get("authorization", "").strip()
        bearer_token = auth_header[7:].strip() if auth_header.lower().startswith("bearer ") else ""
        api_key_header = (
            request.headers.get("x-api-key", "").strip()
            or request.headers.get("x-argos-token", "").strip()
        )
        candidate = bearer_token or api_key_header
        if not candidate or not hmac.compare_digest(candidate, expected_token):
            return JSONResponse(
                status_code=401,
                content={"detail": "Acesso não autorizado. Token ARGOS_API_TOKEN inválido ou ausente."},
                headers={"WWW-Authenticate": "Bearer"},
            )

    return await call_next(request)


@app.get("/api/health", include_in_schema=False)
async def healthcheck() -> dict:
    """Healthcheck leve para Docker/Orquestração sem expor configurações ou segredos."""
    return {"status": "ok", "service": "argos-backend"}

Source = Literal["apify", "insta", "own", "discovery"]


class AnalyzeRequest(BaseModel):
    source: Source = "apify"
    username: str = ""
    max_posts: int = Field(50, ge=1, le=1000)
    token: str = ""  # Apify / Graph API. Se vazio usa variável de ambiente.
    my_ig_id: str = ""  # Discovery: ID da SUA conta Instagram
    with_comments: bool = False
    comments_per_post: int = Field(50, ge=1, le=500)
    with_insights: bool = True  # Graph API (conta própria)
    login_user: str = ""  # Instaloader
    password: str = ""
    delay: float = Field(1.0, ge=0, le=10)
    with_people: bool = False
    people_limit: int = Field(200, ge=10, le=5000)
    with_stories: bool = False  # Apify: extração de stories complementares
    with_tagged: bool = False  # Apify: extração de posts onde o perfil foi marcado
    with_highlights: bool = False  # Apify: extração de destaques salvos


ENV_TOKEN = {"apify": "APIFY_TOKEN", "own": "IG_TOKEN", "discovery": "FB_TOKEN"}


@app.get("/api/config")
async def config() -> dict:
    """Informa ao front quais credenciais já estão configuradas no servidor e status do banco."""
    db_health = await database.check_db_health()
    return {
        "env": {
            "apify": bool(os.getenv("APIFY_TOKEN")),
            "own": bool(os.getenv("IG_TOKEN")),
            "discovery": bool(os.getenv("FB_TOKEN")),
            "my_ig_id": bool(os.getenv("IG_USER_ID")),
        },
        "apify_config": {
            "actor_main": ca.ACTOR_PROFILE_POSTS,
            "actor_comments": ca.ACTOR_COMMENTS,
            "actor_stories": ca.ACTOR_STORIES,
            "actor_highlights": ca.ACTOR_HIGHLIGHTS,
            "timeout_secs": ca.DEFAULT_PIPELINE_TIMEOUT_SECS,
        },
        "ai_config": ai_service.get_ai_config(),
        "database": db_health,
        "auth_enabled": bool(os.getenv("ARGOS_API_TOKEN", "").strip()),
        "version": "2.1.0",
    }


# Cache simples em memória para imagens de perfis e avatares
_IMAGE_CACHE: dict[str, tuple[float, bytes, str]] = {}
_IMAGE_CACHE_MAX = 500
_IMAGE_CACHE_TTL = 3600 * 6  # 6 horas de retenção


_MAX_PROXY_REDIRECTS = 5
_EXPORT_HTML_HEADERS = {
    "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; img-src data:;",
    "X-Content-Type-Options": "nosniff",
}


async def _safe_proxy_send(
    client: httpx.AsyncClient,
    url: str,
    headers: dict[str, str],
    *,
    stream: bool = False,
) -> httpx.Response:
    """Executa GET validando SSRF (com DNS) na URL inicial e em cada hop de redirect."""
    current_url = url
    for _ in range(_MAX_PROXY_REDIRECTS + 1):
        if not is_safe_url_strict(current_url, resolve_dns=True, fail_closed_dns=True):
            raise HTTPException(status_code=400, detail="URL inválida ou não permitida.")

        req = client.build_request("GET", current_url, headers=headers)
        resp = await client.send(req, stream=stream)
        if resp.status_code in (301, 302, 303, 307, 308):
            location = resp.headers.get("location")
            await resp.aclose()
            if not location:
                raise HTTPException(status_code=502, detail="Redirect remoto sem cabeçalho Location.")
            current_url = urljoin(current_url, location.strip())
            continue
        return resp

    raise HTTPException(status_code=502, detail="Limite de redirecionamentos excedido no proxy.")


@app.get("/api/proxy-image")
async def proxy_image(url: str):
    """Proxy seguro de imagens para contornar restrições de CORS e Cross-Origin-Resource-Policy
    (CORP: same-origin) de CDNs externas do Instagram (scontent*.cdninstagram.com / *.fbcdn.net).
    """
    if not url:
        raise HTTPException(status_code=400, detail="URL da imagem é obrigatória.")

    clean_url = url.strip()
    if not is_safe_url_strict(clean_url, resolve_dns=True, fail_closed_dns=True):
        raise HTTPException(status_code=400, detail="URL inválida ou não permitida.")

    # Verifica cache em memória
    now = time.time()
    if clean_url in _IMAGE_CACHE:
        cached_time, data, ctype = _IMAGE_CACHE[clean_url]
        if now - cached_time < _IMAGE_CACHE_TTL:
            return Response(
                content=data,
                media_type=ctype,
                headers={
                    "Cache-Control": "public, max-age=86400",
                    "Access-Control-Allow-Origin": "*",
                },
            )
        else:
            del _IMAGE_CACHE[clean_url]

    headers = {
        "User-Agent": (
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            "AppleWebKit/537.36 (KHTML, like Gecko) "
            "Chrome/124.0.0.0 Safari/537.36"
        ),
        "Accept": "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
        "Accept-Language": "pt-BR,pt;q=0.9,en-US;q=0.8,en;q=0.7",
    }

    try:
        async with httpx.AsyncClient(timeout=10.0, follow_redirects=False) as client:
            resp = await _safe_proxy_send(client, clean_url, headers=headers, stream=False)
            if resp.status_code != 200:
                logger.warning(
                    f"Falha ao buscar imagem remota no proxy (status {resp.status_code}): {clean_url[:90]}..."
                )
                raise HTTPException(
                    status_code=resp.status_code if resp.status_code in (403, 404) else 502,
                    detail=f"Não foi possível carregar a imagem remota (HTTP {resp.status_code}).",
                )

            ctype = resp.headers.get("content-type", "image/jpeg")
            data = resp.content

            # Salva no cache se tamanho razoável (< 5MB)
            if len(data) < 5 * 1024 * 1024:
                if len(_IMAGE_CACHE) >= _IMAGE_CACHE_MAX:
                    oldest_key = min(_IMAGE_CACHE.keys(), key=lambda k: _IMAGE_CACHE[k][0])
                    _IMAGE_CACHE.pop(oldest_key, None)
                _IMAGE_CACHE[clean_url] = (now, data, ctype)

            return Response(
                content=data,
                media_type=ctype,
                headers={
                    "Cache-Control": "public, max-age=86400",
                    "Access-Control-Allow-Origin": "*",
                },
            )
    except HTTPException:
        raise
    except Exception as exc:
        logger.error(f"Erro ao obter imagem no proxy ({clean_url[:90]}): {exc}")
        raise HTTPException(status_code=502, detail=f"Erro ao carregar imagem: {exc}")


@app.get("/api/proxy-video")
async def proxy_video(request: Request, url: str):
    """Proxy seguro de streaming de vídeos para contornar restrições de CORS e Cross-Origin-Resource-Policy
    (CORP: same-origin) de CDNs externas do Instagram (scontent*.cdninstagram.com / *.fbcdn.net).
    Suporta Range requests (HTTP 206) para scrubbing/seeking fluido no player HTML5.
    """
    if not url:
        raise HTTPException(status_code=400, detail="URL do vídeo é obrigatória.")

    clean_url = url.strip()
    if not is_safe_url_strict(clean_url, resolve_dns=True, fail_closed_dns=True):
        raise HTTPException(status_code=400, detail="URL inválida ou não permitida.")

    req_headers = {
        "User-Agent": (
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            "AppleWebKit/537.36 (KHTML, like Gecko) "
            "Chrome/124.0.0.0 Safari/537.36"
        ),
        "Accept": "*/*",
        "Accept-Encoding": "identity",
    }

    range_header = request.headers.get("range")
    if range_header:
        req_headers["range"] = range_header

    client = httpx.AsyncClient(timeout=30.0, follow_redirects=False)
    try:
        resp = await _safe_proxy_send(client, clean_url, headers=req_headers, stream=True)
        if resp.status_code not in (200, 206):
            await resp.aclose()
            await client.aclose()
            raise HTTPException(
                status_code=resp.status_code if resp.status_code in (403, 404) else 502,
                detail=f"Não foi possível carregar o vídeo remoto (HTTP {resp.status_code}).",
            )

        response_headers = {
            "Accept-Ranges": resp.headers.get("accept-ranges", "bytes"),
            "Access-Control-Allow-Origin": "*",
            "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
            "Access-Control-Allow-Headers": "Range, Content-Range",
            "Access-Control-Expose-Headers": "Content-Range, Content-Length, Accept-Ranges",
            "Cache-Control": "public, max-age=7200",
        }
        if "content-range" in resp.headers:
            response_headers["Content-Range"] = resp.headers["content-range"]
        if "content-length" in resp.headers:
            response_headers["Content-Length"] = resp.headers["content-length"]

        content_type = resp.headers.get("content-type", "video/mp4")

        async def stream_video():
            try:
                async for chunk in resp.aiter_bytes(chunk_size=65536):
                    yield chunk
            finally:
                await resp.aclose()
                await client.aclose()

        return StreamingResponse(
            stream_video(),
            status_code=resp.status_code,
            media_type=content_type,
            headers=response_headers,
        )
    except HTTPException:
        await client.aclose()
        raise
    except Exception as exc:
        await client.aclose()
        logger.error(f"Erro ao obter vídeo no proxy ({clean_url[:90]}): {exc}")
        raise HTTPException(status_code=502, detail=f"Erro ao transmitir vídeo: {exc}")


_background_tasks: set[asyncio.Task] = set()


def _safe_update_progress(job_id: str, p: str, level: str = "info") -> None:
    logger.info(f"[{job_id}] {p}")
    try:
        loop = asyncio.get_running_loop()
        task = loop.create_task(job_manager.update_status(job_id, JobStatus.RUNNING, p, log_level=level))
        _background_tasks.add(task)
        task.add_done_callback(_background_tasks.discard)
    except RuntimeError:
        pass


async def execute_analysis(
    req: AnalyzeRequest,
    progress_callback: Optional[Callable[[str], None]] = None,
    job_id: Optional[str] = None,
) -> dict:
    """Núcleo de execução da análise para todas as fontes suportadas."""
    username = ca._clean_username(req.username)
    token = req.token.strip() or os.getenv(ENV_TOKEN.get(req.source, ""), "")
    followers: list[dict] = []
    followees: list[dict] = []
    extra: dict = {}

    if req.source in ("apify", "own", "discovery") and not token:
        raise ValueError(f"Informe o token ({ENV_TOKEN[req.source]}).")
    if req.source in ("apify", "insta", "discovery") and not username:
        raise ValueError("Informe o perfil (@usuario).")

    logger.info(
        f"Iniciando coleta para perfil @{username} (fonte={req.source}, max_posts={req.max_posts}, "
        f"comentários={req.with_comments}, stories={req.with_stories}, tagged={req.with_tagged}, highlights={req.with_highlights})"
    )

    if req.source == "apify":
        if progress_callback:
            progress_callback(f"Iniciando pipeline multi-actor Apify para @{username}...")
        info, posts, comments, extra = await ca.run_pipeline_async(
            token=token,
            username=username,
            max_posts=req.max_posts,
            with_comments=req.with_comments,
            comments_per_post=req.comments_per_post,
            with_stories=req.with_stories,
            with_tagged=req.with_tagged,
            with_highlights=req.with_highlights,
            progress=progress_callback,
            pipeline_timeout_secs=ca.DEFAULT_PIPELINE_TIMEOUT_SECS,
        )

    elif req.source == "own":
        if progress_callback:
            progress_callback("Consultando Meta Graph API...")
        try:
            info, posts, comments, extra = await anyio.to_thread.run_sync(
                cg.fetch_own,
                token,
                req.max_posts,
                req.with_comments,
                req.comments_per_post,
                req.with_insights,
            )
        except Exception as graph_err:
            apify_fallback_token = os.getenv("APIFY_TOKEN", "").strip()
            if username and apify_fallback_token:
                logger.warning(
                    f"Meta Graph API falhou ({graph_err}). Acionando fallback automático via Apify para @{username}..."
                )
                if progress_callback:
                    progress_callback(
                        f"Token Meta Graph inválido/expirado. Acionando fallback automático via Apify para @{username}..."
                    )
                info, posts, comments, extra = await ca.run_pipeline_async(
                    token=apify_fallback_token,
                    username=username,
                    max_posts=req.max_posts,
                    with_comments=req.with_comments,
                    comments_per_post=req.comments_per_post,
                    with_stories=req.with_stories,
                    with_tagged=req.with_tagged,
                    with_highlights=req.with_highlights,
                    progress=progress_callback,
                    pipeline_timeout_secs=ca.DEFAULT_PIPELINE_TIMEOUT_SECS,
                )
            else:
                raise

    elif req.source == "discovery":
        my_id = req.my_ig_id.strip() or os.getenv("IG_USER_ID", "")
        if not my_id:
            raise ValueError("Informe o ID da sua conta Instagram (ig_user_id).")
        if progress_callback:
            progress_callback("Consultando Instagram Business Discovery...")
        try:
            info, posts = await anyio.to_thread.run_sync(
                cg.fetch_discovery, token, my_id, username, req.max_posts
            )
            comments = []
        except Exception as graph_err:
            apify_fallback_token = os.getenv("APIFY_TOKEN", "").strip()
            if username and apify_fallback_token:
                logger.warning(
                    f"Meta Discovery falhou ({graph_err}). Acionando fallback automático via Apify para @{username}..."
                )
                if progress_callback:
                    progress_callback(
                        f"Token Meta Discovery inválido/expirado. Acionando fallback automático via Apify para @{username}..."
                    )
                info, posts, comments, extra = await ca.run_pipeline_async(
                    token=apify_fallback_token,
                    username=username,
                    max_posts=req.max_posts,
                    with_comments=req.with_comments,
                    comments_per_post=req.comments_per_post,
                    with_stories=req.with_stories,
                    with_tagged=req.with_tagged,
                    with_highlights=req.with_highlights,
                    progress=progress_callback,
                    pipeline_timeout_secs=ca.DEFAULT_PIPELINE_TIMEOUT_SECS,
                )
            else:
                raise

    else:  # insta
        if progress_callback:
            progress_callback("Inicializando Instaloader...")

        def _run_insta():
            loader = co.get_loader(req.login_user or None, req.password or None)
            profile, info_dict = co.fetch_profile(loader, username)
            if profile.is_private and not req.login_user:
                raise ValueError("Perfil privado: só é possível analisar perfis abertos.")
            logged = bool(req.login_user)
            posts_list, comments_list = co.fetch_posts(
                profile,
                req.max_posts,
                req.with_comments and logged,
                req.comments_per_post,
                req.delay,
            )
            foll, folw = [], []
            if req.with_people and logged:
                foll = co.fetch_people(profile, "followers", req.people_limit)
                folw = co.fetch_people(profile, "followees", req.people_limit)
            return info_dict, posts_list, comments_list, foll, folw

        info, posts, comments, followers, followees = await anyio.to_thread.run_sync(_run_insta)

    if progress_callback:
        progress_callback("Calculando métricas, engajamento e sentimentos léxicos...")

    result = analytics.analyze(info, posts, comments, followers, followees, extra)
    result["source"] = req.source

    # Resiliência no PostgreSQL: salva a análise automaticamente
    try:
        db_id = await repository.save_analysis(result, job_id=job_id)
        if db_id:
            result["id"] = db_id
            result["db_id"] = db_id
    except Exception as db_err:
        logger.warning(f"Aviso ao persistir análise no banco: {db_err}")

    if progress_callback:
        progress_callback("Dados consolidados e persistidos com sucesso.")

    return result


@app.post("/api/analyze")
async def analyze(req: AnalyzeRequest) -> dict:
    """Endpoint direto síncrono/assíncrono mantendo total compatibilidade com o frontend."""
    logger.info(f"[SYNC] Nova análise síncrona: @{req.username} (fonte={req.source})")
    start_t = time.time()
    try:
        res = await asyncio.wait_for(
            execute_analysis(req, progress_callback=lambda p: logger.info(f"[SYNC] {p}")),
            timeout=ca.DEFAULT_PIPELINE_TIMEOUT_SECS,
        )
        logger.info(f"[SYNC] Análise síncrona concluída em {time.time() - start_t:.1f}s.")
        return res
    except (asyncio.TimeoutError, TimeoutError) as e:
        logger.error(f"[SYNC] Timeout excedido: {e}")
        raise HTTPException(
            status_code=504,
            detail=f"Tempo limite excedido na coleta externa: {e}. Considere utilizar /api/analyze/async para grandes volumes.",
        )
    except ValueError as e:
        logger.warning(f"[SYNC] Parâmetros inválidos: {e}")
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as e:
        hint = ""
        if req.source == "insta":
            hint = " Dica: 401/429 = bloqueio do Instagram. Espere, troque de rede ou use login/Apify."
        logger.error(f"[SYNC] Erro durante análise: {e}", exc_info=True)
        raise HTTPException(status_code=502, detail=f"{type(e).__name__}: {e}.{hint}")


@app.post("/api/analyze/async", status_code=202)
async def analyze_async(req: AnalyzeRequest) -> dict:
    """Inicia a análise em background retornando um job_id para polling (evita 504 Gateway Timeout)."""
    job = await job_manager.create_job(req.model_dump())
    logger.info(
        f"[{job.id}] Novo job registrado para @{req.username} (fonte={req.source}, max_posts={req.max_posts}, "
        f"comentários={req.with_comments}, stories={req.with_stories})"
    )

    async def _runner():
        start_t = time.time()
        await job_manager.update_status(
            job.id, JobStatus.RUNNING, "Análise iniciada via pipeline assíncrono...", log_level="info"
        )
        try:
            res = await execute_analysis(
                req,
                progress_callback=lambda p: _safe_update_progress(job.id, p),
                job_id=job.id,
            )
            job_cur = await job_manager.get_job(job.id)
            if job_cur and job_cur.status != JobStatus.CANCELLED:
                dur = time.time() - start_t
                n_posts = len(res.get("posts", []))
                n_comments = len(res.get("comments", {}).get("items", []))
                success_msg = f"Análise concluída com sucesso ({n_posts} posts, {n_comments} comentários em {dur:.1f}s)."
                logger.info(f"[{job.id}] {success_msg}")
                await job_manager.update_status(
                    job.id, JobStatus.COMPLETED, success_msg, result=res, log_level="success"
                )
        except asyncio.CancelledError:
            logger.warning(f"[{job.id}] Tarefa assíncrona cancelada.")
        except Exception as exc:
            logger.error(f"[{job.id}] Falha na execução da análise: {exc}", exc_info=True)
            job_cur = await job_manager.get_job(job.id)
            if job_cur and job_cur.status != JobStatus.CANCELLED:
                await job_manager.update_status(
                    job.id, JobStatus.FAILED, f"Falha na análise: {exc}", error=str(exc), log_level="error"
                )

    job.task = asyncio.create_task(_runner())
    return {
        "job_id": job.id,
        "status": job.status.value,
        "progress": job.progress,
        "status_url": f"/api/jobs/{job.id}",
    }


@app.get("/api/jobs/{job_id}")
async def get_job(job_id: str) -> dict:
    """Consulta o status e o resultado de um job em background."""
    job = await job_manager.get_job(job_id)
    if not job:
        raise HTTPException(status_code=404, detail="Job não encontrado.")
    return job.to_dict()


@app.delete("/api/jobs/{job_id}")
async def cancel_job(job_id: str) -> dict:
    """Cancela um job em execução."""
    logger.info(f"[{job_id}] Cancelamento solicitado.")
    success = await job_manager.cancel_job(job_id)
    if not success:
        raise HTTPException(status_code=404, detail="Job não encontrado ou já finalizado.")
    logger.info(f"[{job_id}] Cancelamento concluído.")
    return {"job_id": job_id, "status": "cancelled"}


# ==========================================
# Rotas de Inteligência Artificial (Diagnóstico & Chat)
# ==========================================

class AiDiagnosisRequest(BaseModel):
    analysis: dict
    focus: str = "general"  # "general", "growth", "sales", "copy"
    token: str = ""  # Token opcional se não estiver no .env
    provider: str = ""  # "gemini", "openai", "openrouter", "ollama", "custom"
    model: str = ""
    fallback_token: str = ""


class AiChatMessage(BaseModel):
    role: str = "user"  # "user" | "assistant"
    content: str


class AiChatRequest(BaseModel):
    analysis: dict
    messages: list[AiChatMessage]
    token: str = ""
    provider: str = ""
    model: str = ""
    fallback_token: str = ""


@app.post("/api/ai/diagnose")
async def ai_diagnose(req: AiDiagnosisRequest) -> dict:
    """Gera diagnóstico estratégico e recomendações de conteúdo via IA."""
    if not req.analysis:
        raise HTTPException(status_code=400, detail="Dados de análise não fornecidos.")
    try:
        diagnosis = await ai_service.generate_diagnosis(
            analysis_data=req.analysis,
            focus=req.focus,
            token=req.token,
            provider=req.provider,
            model=req.model,
            fallback_token=req.fallback_token,
        )

        # Resiliência no PostgreSQL: persiste o dossiê / diagnóstico
        try:
            analysis_id = req.analysis.get("id") or req.analysis.get("db_id")
            username = (req.analysis.get("info", {}) or {}).get("username") or ""
            rep_id = await repository.save_ai_report(
                username=username,
                focus=req.focus,
                provider=diagnosis.get("meta", {}).get("provider") or req.provider or ai_service.get_ai_config().get("provider", ""),
                model=diagnosis.get("meta", {}).get("model") or req.model or ai_service.get_ai_config().get("model", ""),
                diagnosis_data=diagnosis,
                analysis_id=analysis_id,
            )
            if rep_id:
                diagnosis["id"] = rep_id
        except Exception as db_err:
            logger.warning(f"Aviso ao persistir relatório de IA no banco: {db_err}")

        return diagnosis
    except ValueError as e:
        logger.warning(f"Parâmetro inválido na chamada de IA: {e}")
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as e:
        logger.error(f"Erro ao gerar diagnóstico com IA: {e}", exc_info=True)
        raise HTTPException(status_code=502, detail=f"Erro no processamento da IA: {e}")


@app.post("/api/ai/chat")
async def ai_chat(req: AiChatRequest) -> dict:
    """Chat consultor interativo com IA fundamentado nos dados reais do perfil."""
    if not req.analysis:
        raise HTTPException(status_code=400, detail="Dados de análise não fornecidos.")
    if not req.messages:
        raise HTTPException(status_code=400, detail="Histórico de mensagens vazio.")
    try:
        raw_msgs = [m.model_dump() for m in req.messages]
        return await ai_service.chat_with_profile(
            analysis_data=req.analysis,
            messages=raw_msgs,
            token=req.token,
            provider=req.provider,
            model=req.model,
            fallback_token=req.fallback_token,
        )
    except ValueError as e:
        logger.warning(f"Parâmetro inválido no chat de IA: {e}")
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as e:
        logger.error(f"Erro no chat da IA: {e}", exc_info=True)
        raise HTTPException(status_code=502, detail=f"Erro no chat da IA: {e}")


# ==========================================
# Rotas de Histórico e Resiliência (PostgreSQL)
# ==========================================

@app.get("/api/reports")
async def list_reports(username: Optional[str] = None, limit: int = 50, offset: int = 0) -> list[dict]:
    """Lista o histórico de relatórios e análises persistidos no PostgreSQL."""
    return await repository.list_analyses(username=username, limit=limit, offset=offset)


@app.get("/api/reports/{report_id}")
async def get_report(report_id: str) -> dict:
    """Recupera a análise e dados completos salvos no PostgreSQL pelo ID."""
    report = await repository.get_analysis_by_id(report_id)
    if not report:
        raise HTTPException(status_code=404, detail="Relatório/Análise não encontrado no banco de dados.")
    return report


@app.delete("/api/reports/{report_id}")
async def delete_report(report_id: str) -> dict:
    """Exclui uma análise e relatórios associados do banco de dados."""
    success = await repository.delete_analysis(report_id)
    if not success:
        raise HTTPException(status_code=404, detail="Relatório não encontrado ou já excluído.")
    return {"id": report_id, "deleted": True}


@app.get("/api/reports/{report_id}/ai")
async def get_report_ai_dossiers(report_id: str) -> list[dict]:
    """Lista os relatórios/dossiês de IA gerados para esta análise específica."""
    return await repository.list_ai_reports_for_analysis(report_id)


@app.get("/api/health/db")
async def check_db_health_endpoint() -> dict:
    """Verifica o status e conectividade do banco de dados PostgreSQL."""
    return await database.check_db_health()


# ==========================================
# Rotas de Busca Multiplataforma & Social Listening
# ==========================================

from collectors import MultiPlatformManager


class MultiSearchRequest(BaseModel):
    search_mode: Literal["topic", "profile"] = "topic"
    query: str = Field(..., min_length=1)
    platforms: list[str] = Field(default_factory=lambda: ["youtube", "reddit", "tiktok", "twitter", "threads", "instagram", "web"])
    limit: int = Field(25, ge=1, le=100)
    token: str = ""


async def _run_multi_search_background(job_id: str, req: MultiSearchRequest) -> None:
    """Executa a busca transmídia em segundo plano com acompanhamento em tempo real."""
    def _progress(msg: str) -> None:
        _safe_update_progress(job_id, msg)

    try:
        _progress(f"Iniciando coleta multiplataforma ({req.search_mode}) para '{req.query}'...")
        res = await MultiPlatformManager.execute_search(
            search_mode=req.search_mode,
            query=req.query,
            platforms=req.platforms,
            limit=req.limit,
            token=req.token,
            progress_callback=_progress,
        )

        result_dict = res.model_dump()
        _progress("Persistindo resultados consolidados no PostgreSQL...")
        saved_id = await repository.save_search_run(result_dict, job_id=job_id)
        if saved_id:
            result_dict["db_id"] = saved_id

        await job_manager.finish_job(
            job_id,
            result_id=saved_id or res.id,
            result_data=result_dict,
        )
        logger.info(f"[{job_id}] Busca transmídia concluída com sucesso: ID={res.id}")
    except Exception as exc:
        logger.error(f"[{job_id}] Falha na busca transmídia: {exc}", exc_info=True)
        await job_manager.fail_job(job_id, str(exc))


@app.post("/api/search/multi")
async def search_multi(req: MultiSearchRequest) -> dict:
    """Inicia um job assíncrono para busca transmídia / social listening em tempo real."""
    if not req.query.strip():
        raise HTTPException(status_code=400, detail="Termo de busca ou perfil não informado.")
    if not req.platforms:
        raise HTTPException(status_code=400, detail="Selecione pelo menos uma plataforma para busca.")

    job = await job_manager.create_job(req.model_dump())
    task = asyncio.create_task(_run_multi_search_background(job.id, req))
    _background_tasks.add(task)
    task.add_done_callback(_background_tasks.discard)

    return {
        "job_id": job.id,
        "status": "pending",
        "search_mode": req.search_mode,
        "query": req.query,
        "platforms": req.platforms,
    }


@app.get("/api/search/runs")
async def list_search_runs(limit: int = 30) -> list[dict]:
    """Lista histórico recente de buscas multiplataforma persistidas no PostgreSQL."""
    return await repository.list_search_runs(limit=limit)


@app.get("/api/search/runs/{search_id}")
async def get_search_run(search_id: str) -> dict:
    """Recupera os resultados completos de uma busca transmídia pelo ID."""
    run = await repository.get_search_run_by_id(search_id)
    if not run:
        raise HTTPException(status_code=404, detail="Busca não encontrada no histórico.")
    return run


@app.delete("/api/search/runs/{search_id}")
async def delete_search_run(search_id: str) -> dict:
    """Exclui uma busca salva do histórico."""
    success = await repository.delete_search_run(search_id)
    if not success:
        raise HTTPException(status_code=404, detail="Busca não encontrada ou já excluída.")
    return {"id": search_id, "deleted": True}


class OmnichannelAiAuditRequest(BaseModel):
    search_data: dict
    provider: str = ""
    model: str = ""
    token: str = ""
    fallback_token: str = ""


@app.post("/api/search/ai/audit")
async def omnichannel_ai_audit(req: OmnichannelAiAuditRequest) -> dict:
    """Gera auditoria transmídia comparativa 360° e ideias de adaptação de formato."""
    if not req.search_data:
        raise HTTPException(status_code=400, detail="Dados de busca não fornecidos.")
    try:
        audit = await ai_service.generate_omnichannel_audit(
            search_data=req.search_data,
            provider=req.provider,
            model=req.model,
            token=req.token,
            fallback_token=req.fallback_token,
        )

        search_id = req.search_data.get("id") or req.search_data.get("db_id")
        query = req.search_data.get("query", "")
        if search_id:
            try:
                rep_id = await repository.save_omnichannel_report(
                    search_run_id=search_id,
                    query=query,
                    provider=audit.get("meta", {}).get("provider", ""),
                    model=audit.get("meta", {}).get("model", ""),
                    executive_summary=audit.get("report", {}).get("executive_summary", ""),
                    report_data=audit.get("report", {}),
                )
                if rep_id:
                    audit["id"] = rep_id
            except Exception as db_err:
                logger.warning(f"Aviso ao persistir relatório omnichannel: {db_err}")

        return audit
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as e:
        logger.error(f"Erro na auditoria omnichannel de IA: {e}", exc_info=True)
        raise HTTPException(status_code=502, detail=f"Erro na IA: {e}")


class OmnichannelAiChatRequest(BaseModel):
    search_data: dict
    messages: list[AiChatMessage]
    provider: str = ""
    model: str = ""
    token: str = ""
    fallback_token: str = ""


@app.post("/api/search/ai/chat")
async def omnichannel_ai_chat(req: OmnichannelAiChatRequest) -> dict:
    """Chat consultor interativo com IA sobre a busca multiplataforma."""
    if not req.search_data or not req.messages:
        raise HTTPException(status_code=400, detail="Dados ou mensagens ausentes.")
    try:
        raw_msgs = [m.model_dump() for m in req.messages]
        return await ai_service.chat_omnichannel(
            search_data=req.search_data,
            messages=raw_msgs,
            provider=req.provider,
            model=req.model,
            token=req.token,
            fallback_token=req.fallback_token,
        )
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as e:
        logger.error(f"Erro no chat omnichannel: {e}", exc_info=True)
        raise HTTPException(status_code=502, detail=f"Erro na IA: {e}")


# =========================================================================
# Rotas Oficiais Argos OSINT, Forense Multi-Formato & Dorking (argos-osint)
# =========================================================================

from collectors.osint_collector import OsintCollector
from collectors.entity_intel import (
    check_pwned_password_kanonymity,
    decode_jwt_token,
    lookup_asn_or_cidr,
    lookup_cep_br,
    lookup_coordinates,
    lookup_crypto_wallet,
    lookup_cve_intel,
    lookup_data_breaches_deep,
    lookup_file_hash_intel,
    lookup_ip_geo_asn,
    lookup_mac_address,
    validate_cpf,
)
from collectors.forensics_engine import (
    MAX_UPLOAD_BYTES,
    analyze_bulk_text,
    analyze_uploaded_file,
    extract_iocs_from_text,
)
from collectors.report_exporter import render_html_dossier, render_markdown_dossier


class OsintDorkRequest(BaseModel):
    query: str = Field(..., min_length=1)
    preset: str = Field("reputation", pattern="^(reputation|media_kit|press|transmedia|judicial|custom)$")
    max_results: int = Field(15, ge=1, le=50)
    custom_dork: Optional[str] = None


class BioResolveRequest(BaseModel):
    url: str = Field(..., min_length=4)


class UsernameScanRequest(BaseModel):
    username: str = Field(..., min_length=1, max_length=60)
    limit_targets: int = Field(50, ge=1, le=100)
    categories: Optional[list[str]] = None


class DomainInspectRequest(BaseModel):
    domain: str = Field(..., min_length=3)


class SubdomainEnumRequest(BaseModel):
    domain: str = Field(..., min_length=3)
    limit: int = Field(40, ge=1, le=150)


class EmailFootprintRequest(BaseModel):
    email: str = Field(..., min_length=5)


class ArchiveLookupRequest(BaseModel):
    url: str = Field(..., min_length=4)
    limit: int = Field(12, ge=1, le=50)


class EntityGraphRequest(BaseModel):
    dossier: dict[str, Any]


class ArgosAiAssessmentRequest(BaseModel):
    dossier: dict[str, Any]
    provider: str = ""
    model: str = ""
    token: str = ""
    fallback_token: str = ""


class OsintDossierRequest(BaseModel):
    target: str = Field(..., min_length=1)
    bio_url: Optional[str] = None
    include_reputation: bool = True
    include_press: bool = True
    include_media_kit: bool = True


class OmniSearchRequest(BaseModel):
    query: str = Field(..., min_length=1, max_length=250)
    case_id: Optional[str] = None
    auto_save: bool = True


class PhoneFootprintRequest(BaseModel):
    phone: str = Field(..., min_length=6, max_length=40)


class CorporateBrRequest(BaseModel):
    cnpj: str = Field(..., min_length=11, max_length=30)


class OsintCaseSaveRequest(BaseModel):
    case_id: Optional[str] = None
    title: Optional[str] = None
    pivots_trail: Optional[list[str]] = None
    analyst_notes: Optional[str] = None
    case_data: dict[str, Any]


@app.post("/api/argos/omni-search")
@app.post("/api/osint/omni-search")
async def argos_omni_search(req: OmniSearchRequest) -> dict:
    """Motor Unificado Estilo Maltego: recebe qualquer input (e-mail, telefone, CNPJ, CPF, IP, domínio, URL, @user, nome)
    e dispara automaticamente todas as Transforms aplicáveis, construindo o grafo de entidades e salvando no PostgreSQL.
    """
    if not req.query or not req.query.strip():
        raise HTTPException(status_code=400, detail="Informe um alvo para investigação.")
    try:
        dossier = await OsintCollector.omni_investigate(req.query)
        if req.auto_save:
            saved_summary = await repository.upsert_osint_case(
                case_data=dossier,
                case_id=req.case_id,
            )
            if saved_summary:
                dossier["case_id"] = saved_summary["id"]
                dossier["sha256_hash"] = saved_summary["sha256_hash"]
                dossier["saved_at"] = saved_summary["updated_at"] or saved_summary["created_at"]
        return dossier
    except Exception as exc:
        logger.error(f"Erro na busca Omni-Hunter: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na investigação Omni-Hunter: {str(exc)}")


@app.post("/api/argos/corporate-br")
@app.post("/api/osint/corporate-br")
async def argos_corporate_br(req: CorporateBrRequest) -> dict:
    """Consulta inteligência corporativa brasileira (CNPJ, Quadro Societário QSA, CNAE, Endereço, Telefones)."""
    try:
        return await OsintCollector.scan_br_corporate_intel(req.cnpj)
    except Exception as exc:
        logger.error(f"Erro na consulta corporativa BR: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na consulta CNPJ: {str(exc)}")


@app.get("/api/argos/cases")
@app.get("/api/osint/cases")
async def argos_list_cases(limit: int = 30) -> list[dict]:
    """Lista Casos de Investigação OSINT salvos no PostgreSQL."""
    return await repository.list_osint_cases(limit=limit)


@app.get("/api/argos/cases/{case_id}")
@app.get("/api/osint/cases/{case_id}")
async def argos_get_case(case_id: str) -> dict:
    """Recupera um Caso de Investigação OSINT completo do PostgreSQL."""
    case = await repository.get_osint_case_by_id(case_id)
    if not case:
        raise HTTPException(status_code=404, detail="Caso OSINT não encontrado no banco de dados.")
    return case


@app.post("/api/argos/cases")
@app.post("/api/osint/cases")
async def argos_save_case(req: OsintCaseSaveRequest) -> dict:
    """Salva ou atualiza um Caso de Investigação OSINT (com grafo fundido, pivôs, notas e Hash SHA-256)."""
    summary = await repository.upsert_osint_case(
        case_data=req.case_data,
        case_id=req.case_id,
        title=req.title,
        pivots_trail=req.pivots_trail,
        analyst_notes=req.analyst_notes,
    )
    if not summary:
        raise HTTPException(status_code=500, detail="Não foi possível persistir o Caso OSINT.")
    return summary


@app.delete("/api/argos/cases/{case_id}")
@app.delete("/api/osint/cases/{case_id}")
async def argos_delete_case(case_id: str) -> dict:
    """Exclui um Caso de Investigação OSINT do PostgreSQL."""
    ok = await repository.delete_osint_case(case_id)
    if not ok:
        raise HTTPException(status_code=404, detail="Caso OSINT não encontrado.")
    return {"id": case_id, "deleted": True}


@app.post("/api/argos/phone-footprint")
@app.post("/api/osint/phone-footprint")
async def argos_phone_footprint(req: PhoneFootprintRequest) -> dict:
    """Audita metadados telefônicos (E.164, DDD/Região, WhatsApp/Telegram e exposição web)."""
    try:
        return await OsintCollector.scan_phone_footprint(req.phone)
    except Exception as exc:
        logger.error(f"Erro na varredura telefônica: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na varredura telefônica: {str(exc)}")


@app.post("/api/argos/dork")
@app.post("/api/osint/dork")
async def argos_dork_search(req: OsintDorkRequest) -> dict:
    """Executa pesquisa web de inteligência com operadores de dorking ou presets especializados."""
    try:
        results = await OsintCollector.search_dork(
            query=req.query,
            preset=req.preset,
            max_results=req.max_results,
            custom_dork=req.custom_dork,
        )
        return {
            "query": req.query,
            "preset": req.preset,
            "dork_used": req.custom_dork or OsintCollector.build_dork(req.query, req.preset),
            "total_found": len(results),
            "results": results,
        }
    except Exception as exc:
        logger.error(f"Erro ao executar busca Dork: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na pesquisa OSINT: {str(exc)}")


@app.post("/api/argos/bio-resolve")
@app.post("/api/osint/bio-resolve")
async def argos_bio_resolve(req: BioResolveRequest) -> dict:
    """Resolve agregadores de links da bio (Linktree, Beacons, Carrd) com proteção SSRF e extração de rastreadores."""
    if not is_safe_url(req.url):
        raise HTTPException(status_code=400, detail="URL bloqueada por política de segurança SSRF.")
    try:
        return await OsintCollector.resolve_bio_url(req.url)
    except Exception as exc:
        logger.error(f"Erro ao resolver bio URL: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro ao resolver bio URL: {str(exc)}")


@app.post("/api/argos/username-scan")
@app.post("/api/osint/username-scan")
async def argos_username_scan(req: UsernameScanRequest) -> dict:
    """Detecta a presença de @username em mais de 100 plataformas web abertas."""
    try:
        return await OsintCollector.scan_username_footprint(
            username=req.username,
            limit_targets=req.limit_targets,
            categories=req.categories,
        )
    except Exception as exc:
        logger.error(f"Erro ao varrer username: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na varredura OSINT: {str(exc)}")


@app.post("/api/argos/domain-inspect")
@app.post("/api/osint/domain-inspect")
async def argos_domain_inspect(req: DomainInspectRequest) -> dict:
    """Audita passivamente DNS (A/MX), certificados SSL e SANs de um domínio."""
    try:
        return await OsintCollector.inspect_domain(req.domain)
    except Exception as exc:
        logger.error(f"Erro na inspeção de domínio: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na inspeção de domínio: {str(exc)}")


@app.post("/api/argos/subdomain-enum")
@app.post("/api/osint/subdomain-enum")
async def argos_subdomain_enum(req: SubdomainEnumRequest) -> dict:
    """Enumera todos os subdomínios históricos via Certificate Transparency (crt.sh)."""
    try:
        return await OsintCollector.enumerate_subdomains(req.domain, limit=req.limit)
    except Exception as exc:
        logger.error(f"Erro ao enumerar subdomínios: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na enumeração de subdomínios: {str(exc)}")


@app.post("/api/argos/email-footprint")
@app.post("/api/osint/email-footprint")
async def argos_email_footprint(req: EmailFootprintRequest) -> dict:
    """Verifica passivamente existência de contas vinculadas a um e-mail em serviços abertos."""
    try:
        return await OsintCollector.scan_email_footprint(req.email)
    except Exception as exc:
        logger.error(f"Erro na varredura de e-mail: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na varredura de e-mail: {str(exc)}")


@app.post("/api/argos/archive-lookup")
@app.post("/api/osint/archive-lookup")
async def argos_archive_lookup(req: ArchiveLookupRequest) -> dict:
    """Consulta capturas históricas da página na Wayback Machine (Internet Archive CDX)."""
    try:
        return await OsintCollector.query_wayback_snapshots(req.url, limit=req.limit)
    except Exception as exc:
        logger.error(f"Erro na consulta à Wayback Machine: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na consulta à Wayback Machine: {str(exc)}")


@app.post("/api/argos/entity-graph")
@app.post("/api/osint/entity-graph")
async def argos_entity_graph(req: EntityGraphRequest) -> dict:
    """Gera estrutura de nós e arestas com centralidade para o grafo visual de conexões."""
    try:
        return OsintCollector.build_entity_graph(req.dossier)
    except Exception as exc:
        logger.error(f"Erro ao gerar grafo de entidades: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro no grafo de entidades: {str(exc)}")


@app.post("/api/argos/dossier")
@app.post("/api/osint/dossier")
async def argos_generate_dossier(req: OsintDossierRequest) -> dict:
    """Consolida um dossiê OSINT 360°: Bio Links + Pegada Digital + Menções + Grafo de Vínculos."""
    try:
        return await OsintCollector.generate_dossier(
            username_or_brand=req.target,
            bio_url=req.bio_url,
            include_reputation=req.include_reputation,
            include_press=req.include_press,
            include_media_kit=req.include_media_kit,
        )
    except Exception as exc:
        logger.error(f"Erro ao compilar dossiê OSINT: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro ao gerar dossiê OSINT: {str(exc)}")


@app.post("/api/argos/ai-assessment")
@app.post("/api/osint/ai-assessment")
async def argos_ai_assessment(req: ArgosAiAssessmentRequest) -> dict:
    """Gera avaliação de inteligência por IA (OPSEC Risk, correlação de identidade e briefing)."""
    try:
        return await ai_service.generate_argos_ai_assessment(
            dossier_data=req.dossier,
            provider=req.provider,
            model=req.model,
            token=req.token,
            fallback_token=req.fallback_token,
        )
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as exc:
        logger.error(f"Erro na avaliação de IA do Argos: {exc}", exc_info=True)
        raise HTTPException(status_code=502, detail=f"Erro na avaliação de IA: {str(exc)}")


# =========================================================================
# Rotas Argos v2.0 — Forense de Arquivos/Mídia, Bulk IOCs, Multi-Formato & Relatórios
# =========================================================================

class BulkForensicsRequest(BaseModel):
    raw_text: str = Field(..., min_length=1, max_length=500_000)
    source_label: str = Field("Lote / Log Bruto", max_length=120)
    auto_save: bool = True


class CryptoLookupRequest(BaseModel):
    address: str = Field(..., min_length=10, max_length=120)


class HashIntelRequest(BaseModel):
    file_hash: str = Field(..., min_length=32, max_length=128)


class CveIntelRequest(BaseModel):
    cve_id: str = Field(..., min_length=8, max_length=32)


class GeoLookupRequest(BaseModel):
    query: str = Field(..., min_length=4, max_length=100)


class AsnCidrRequest(BaseModel):
    resource: str = Field(..., min_length=3, max_length=64)


class TechDecodeRequest(BaseModel):
    kind: Literal["mac", "jwt", "cpf"]
    value: str = Field(..., min_length=6, max_length=8192)


class BreachCheckRequest(BaseModel):
    target: str = Field(..., min_length=2, max_length=250)
    entity_type: str = Field("auto", max_length=32)


class PwnedPasswordRequest(BaseModel):
    password_or_sha1: str = Field(..., min_length=1, max_length=256)


class OsintKeysUpdateRequest(BaseModel):
    keys: dict[str, Optional[str]] = Field(default_factory=dict)


class DeepAggregateRequest(BaseModel):
    query: str = Field(..., min_length=2, max_length=250)
    entity_type: str = Field("auto", max_length=32)


class ReportExportRequest(BaseModel):
    dossier: dict[str, Any]
    format: Literal["html", "markdown"] = "html"
    ai_assessment: Optional[dict[str, Any]] = None
    analyst_notes: str = ""


@app.post("/api/argos/omni-search/async", status_code=202)
@app.post("/api/osint/omni-search/async", status_code=202)
async def argos_omni_search_async(req: OmniSearchRequest) -> dict:
    """Versão assíncrona do Omni-Hunter via JobManager para investigações profundas sem timeout."""
    if not req.query or not req.query.strip():
        raise HTTPException(status_code=400, detail="Informe um alvo para investigação.")

    job = await job_manager.create_job(req.model_dump())

    async def _runner():
        await job_manager.update_status(
            job.id, JobStatus.RUNNING, f"Disparando Transforms OSINT para '{req.query}'...", log_level="info"
        )
        try:
            dossier = await OsintCollector.omni_investigate(req.query)
            if req.auto_save:
                saved = await repository.upsert_osint_case(case_data=dossier, case_id=req.case_id)
                if saved:
                    dossier["case_id"] = saved["id"]
                    dossier["sha256_hash"] = saved["sha256_hash"]
                    dossier["saved_at"] = saved["updated_at"] or saved["created_at"]
            await job_manager.finish_job(
                job.id,
                result_id=dossier.get("case_id") or job.id,
                result_data=dossier,
            )
        except Exception as exc:
            logger.error(f"[{job.id}] Falha no Omni-Hunter assíncrono: {exc}", exc_info=True)
            await job_manager.fail_job(job.id, str(exc))

    task = asyncio.create_task(_runner())
    _background_tasks.add(task)
    task.add_done_callback(_background_tasks.discard)
    return {
        "job_id": job.id,
        "status": "pending",
        "query": req.query,
        "status_url": f"/api/jobs/{job.id}",
    }


@app.post("/api/argos/forensics/file")
@app.post("/api/osint/forensics/file")
async def argos_forensics_file(
    file: UploadFile = File(...),
    check_hash_intel: bool = Form(True),
    auto_save: bool = Form(True),
) -> dict:
    """Analisa forensicamente qualquer formato de arquivo (Imagem/EXIF/GPS, PDF, DOCX/XLSX/PPTX,
    EML, Áudio/Vídeo, ZIP/APK, SQLite, JSON/HAR/CSV, Logs ou Binários PE/ELF) e gera Grafo Maltego.
    """
    try:
        data = await file.read()
        if not data:
            raise HTTPException(status_code=400, detail="Arquivo vazio enviado para análise.")
        if len(data) > MAX_UPLOAD_BYTES:
            raise HTTPException(status_code=413, detail=f"Arquivo excede o limite de {MAX_UPLOAD_BYTES // (1024 * 1024)} MB.")

        result = await analyze_uploaded_file(
            data=data,
            filename=file.filename or "artifact.bin",
            check_hash_threat_intel=check_hash_intel,
        )
        if auto_save:
            saved = await repository.upsert_osint_case(case_data=result)
            if saved:
                result["case_id"] = saved["id"]
                result["saved_at"] = saved["updated_at"] or saved["created_at"]
        return result
    except HTTPException:
        raise
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as exc:
        logger.error(f"Erro na análise forense de arquivo: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na análise forense: {str(exc)}")


@app.post("/api/argos/forensics/bulk")
@app.post("/api/osint/forensics/bulk")
async def argos_forensics_bulk(req: BulkForensicsRequest) -> dict:
    """Extrai e correlaciona automaticamente todos os IOCs/entidades de textos brutos, logs,
    cabeçalhos de e-mail RFC-822 ou dumps mistos e constrói o grafo de vínculos.
    """
    try:
        result = analyze_bulk_text(req.raw_text, source_label=req.source_label)
        if req.auto_save:
            saved = await repository.upsert_osint_case(case_data=result)
            if saved:
                result["case_id"] = saved["id"]
                result["saved_at"] = saved["updated_at"] or saved["created_at"]
        return result
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as exc:
        logger.error(f"Erro na extração em lote de IOCs: {exc}", exc_info=True)
        raise HTTPException(status_code=500, detail=f"Erro na extração em lote: {str(exc)}")


@app.post("/api/argos/crypto-lookup")
@app.post("/api/osint/crypto-lookup")
async def argos_crypto_lookup(req: CryptoLookupRequest) -> dict:
    """Consulta on-chain passiva para carteiras Bitcoin, Ethereum/EVM, Tron e Solana."""
    return await lookup_crypto_wallet(req.address)


@app.post("/api/argos/hash-intel")
@app.post("/api/osint/hash-intel")
async def argos_hash_intel(req: HashIntelRequest) -> dict:
    """Consulta inteligência de ameaças para hashes MD5/SHA-1/SHA-256 (CIRCL NSRL, MalwareBazaar, ThreatFox)."""
    return await lookup_file_hash_intel(req.file_hash)


@app.post("/api/argos/cve-intel")
@app.post("/api/osint/cve-intel")
async def argos_cve_intel(req: CveIntelRequest) -> dict:
    """Consulta metadados oficiais de CVE (CIRCL/NVD) + score preditivo de exploração FIRST EPSS."""
    return await lookup_cve_intel(req.cve_id)


@app.post("/api/argos/geo-lookup")
@app.post("/api/osint/geo-lookup")
async def argos_geo_lookup(req: GeoLookupRequest) -> dict:
    """Geointeligência para coordenadas Lat/Lon (Nominatim + GEOINT) ou CEP brasileiro (BrasilAPI/ViaCEP)."""
    q = req.query.strip()
    coord_m = re.match(r"^\s*(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)\s*$", q)
    if coord_m:
        return await lookup_coordinates(float(coord_m.group(1)), float(coord_m.group(2)))
    return await lookup_cep_br(q)


@app.post("/api/argos/asn-cidr")
@app.post("/api/osint/asn-cidr")
async def argos_asn_cidr(req: AsnCidrRequest) -> dict:
    """Consulta infraestrutura BGP/RIPEstat para Autonomous Systems (ASxxxx) ou blocos CIDR."""
    return await lookup_asn_or_cidr(req.resource)


@app.post("/api/argos/decode-tech")
@app.post("/api/osint/decode-tech")
async def argos_decode_tech(req: TechDecodeRequest) -> dict:
    """Decodificadores forenses técnicos: MAC Address OUI, JWT Offline e Validador/Região Fiscal CPF."""
    if req.kind == "mac":
        return await lookup_mac_address(req.value)
    if req.kind == "jwt":
        return decode_jwt_token(req.value)
    return validate_cpf(req.value)


@app.post("/api/argos/breach-check")
@app.post("/api/osint/breach-check")
async def argos_breach_check(req: BreachCheckRequest) -> dict:
    """Auditoria dedicada multi-fonte de Data Breaches, Infostealers e Combo-Lists."""
    q = req.target.strip()
    etype = req.entity_type
    if etype == "auto":
        etype = OsintCollector.classify_input(q).get("entity_type", "email")
    return await lookup_data_breaches_deep(q, entity_type=etype)


@app.post("/api/argos/pwned-password")
@app.post("/api/osint/pwned-password")
async def argos_pwned_password(req: PwnedPasswordRequest) -> dict:
    """Auditoria segura k-Anonymity de senha ou hash SHA-1 nos +900M registros vazados do HIBP."""
    try:
        return await check_pwned_password_kanonymity(req.password_or_sha1)
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))


class MapsIntelRequest(BaseModel):
    query: str = Field(..., min_length=2, max_length=200)
    location: str = Field("", max_length=120)
    max_results: int = Field(10, ge=1, le=20)


class FacebookIntelRequest(BaseModel):
    target: str = Field(..., min_length=2, max_length=250)


@app.post("/api/argos/maps-intel")
@app.post("/api/osint/maps-intel")
async def argos_maps_intel(req: MapsIntelRequest) -> dict:
    """Inteligência corporativa/geográfica via Google Maps (Apify compass/crawler-google-places)."""
    from collectors.apify_hub import run_google_maps_intel

    try:
        return await run_google_maps_intel(
            query=req.query,
            location=req.location,
            max_results=req.max_results,
        )
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as exc:
        logger.error(f"Erro na consulta Google Maps Intel: {exc}", exc_info=True)
        raise HTTPException(status_code=502, detail=f"Erro no conector Google Maps Apify: {exc}")


@app.post("/api/argos/facebook-intel")
@app.post("/api/osint/facebook-intel")
async def argos_facebook_intel(req: FacebookIntelRequest) -> dict:
    """Extração OSINT de páginas públicas do Facebook (Apify apify/facebook-pages-scraper)."""
    from collectors.apify_hub import run_facebook_page_intel

    try:
        return await run_facebook_page_intel(query_or_url=req.target)
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    except Exception as exc:
        logger.error(f"Erro na consulta Facebook Intel: {exc}", exc_info=True)
        raise HTTPException(status_code=502, detail=f"Erro no conector Facebook Apify: {exc}")


@app.get("/api/argos/keys")
async def argos_get_byok_keys() -> dict:
    """Retorna o status mascarado de todas as chaves opcionais de APIs OSINT (BYOK Vault)."""
    from collectors.deep_osint import get_osint_keys_status
    return get_osint_keys_status()


@app.post("/api/argos/keys")
async def argos_update_byok_keys(req: OsintKeysUpdateRequest) -> dict:
    """Configura ou limpa chaves opcionais de APIs OSINT (VirusTotal, URLScan, OTX, Shodan, GitHub, Transparência) em memória."""
    from collectors.deep_osint import set_osint_keys
    return set_osint_keys(req.keys)


@app.post("/api/argos/deep-agg")
async def argos_deep_aggregate(req: DeepAggregateRequest) -> dict:
    """Executa agregação direta de Notícias (Google News/GDELT), Wikidata, Fóruns, Artigos e Diários Oficiais."""
    from collectors.deep_osint import aggregate_web_intelligence, lookup_brazil_public_records
    q = req.query.strip()
    etype = req.entity_type if req.entity_type != "auto" else OsintCollector.classify_input(q).get("entity_type", "entity")
    web_res, br_res = await asyncio.gather(
        aggregate_web_intelligence(q, etype),
        lookup_brazil_public_records(q, etype),
    )
    return {
        "query": q,
        "entity_type": etype,
        "web_aggregation": web_res,
        "brazil_public_intelligence": br_res,
    }


@app.post("/api/argos/export/report")
@app.post("/api/osint/export/report")
async def argos_export_report(req: ReportExportRequest) -> Response:
    """Exporta o dossiê consolidado em HTML forense (pronto para Imprimir/PDF) ou Markdown."""
    if req.format == "markdown":
        content = render_markdown_dossier(
            dossier=req.dossier,
            ai_assessment=req.ai_assessment,
            analyst_notes=req.analyst_notes,
        )
        return PlainTextResponse(content=content, media_type="text/markdown; charset=utf-8")

    html_content = render_html_dossier(
        dossier=req.dossier,
        ai_assessment=req.ai_assessment,
        analyst_notes=req.analyst_notes,
    )
    return Response(content=html_content, media_type="text/html; charset=utf-8", headers=_EXPORT_HTML_HEADERS)


@app.get("/api/argos/capabilities")
@app.get("/api/osint/capabilities")
async def argos_capabilities() -> dict:
    """Matriz operacional viva de formatos suportados, motores forenses e bibliotecas ativas."""
    def _has_mod(mod_name: str) -> bool:
        try:
            __import__(mod_name)
            return True
        except Exception:
            return False

    from collectors.deep_osint import get_osint_keys_status
    db_health = await database.check_db_health()
    return {
        "version": "2.1.0",
        "status": "operational",
        "database": db_health,
        "byok_keys": get_osint_keys_status(),
        "entity_formats_supported": [
            "email", "phone", "cnpj", "cpf", "ip", "asn", "cidr", "domain", "url",
            "username", "crypto", "hash", "cve", "coordinates", "cep", "mac", "jwt", "entity",
        ],
        "file_formats_supported": [
            "JPG/PNG/WebP/TIFF/GIF/BMP/SVG (EXIF/GPS/XMP/dHash)",
            "PDF (Metadata/JS/OpenAction/URIs/Text)",
            "DOCX/XLSX/PPTX/ODT/ODS/ODP (Authorship/VBA Macros/External Links)",
            "EML / Raw RFC-822 Email Headers (Hops/SPF/DKIM/DMARC/Spoofing/Attachments)",
            "MP3/MP4/MOV/M4A/WAV/FLAC/OGG (Mutagen Tags/Codecs/ISO-6709 GPS)",
            "ZIP/TAR/GZ/APK (Zip-Bomb Guard/Inventory/Certificates)",
            "JSON/HAR/CSV/TSV/XML/SQLite/Logs (Structured & IOC Extraction)",
            "PE/EXE/DLL & ELF Binaries (Static Header & Strings Extraction)",
        ],
        "engines": {
            "dnspython_full_dns": _has_mod("dns"),
            "pillow_image_exif": _has_mod("PIL"),
            "pypdf_document_forensics": _has_mod("pypdf"),
            "openpyxl_excel_forensics": _has_mod("openpyxl"),
            "mutagen_audio_video": _has_mod("mutagen"),
            "phonenumbers_global": _has_mod("phonenumbers"),
            "ddgs_dorking": _has_mod("ddgs"),
            "curl_cffi_tls": _has_mod("curl_cffi"),
        },
        "max_upload_mb": MAX_UPLOAD_BYTES // (1024 * 1024),
    }


from mobile_routes import router as mobile_router

app.include_router(mobile_router)


# =========================================================================
# Servir Frontend Angular SPA compilado diretamente em http://127.0.0.1:8000
# (Mantém compatibilidade total com ng serve na :4200 e Nginx/Docker)
# =========================================================================

_FRONTEND_DIST_CANDIDATES = [
    Path(__file__).resolve().parent.parent / "frontend" / "dist" / "argos" / "browser",
    Path(__file__).resolve().parent.parent / "frontend" / "dist" / "argos",
]


def _get_frontend_dist_dir() -> Optional[Path]:
    for candidate in _FRONTEND_DIST_CANDIDATES:
        if (candidate / "index.html").is_file():
            return candidate.resolve()
    return None


@app.get("/", include_in_schema=False)
async def serve_spa_root():
    dist_dir = _get_frontend_dist_dir()
    if dist_dir:
        return FileResponse(dist_dir / "index.html")
    return {
        "service": "Argos OSINT API",
        "version": "2.0.0",
        "docs": "/docs",
        "hint": "Execute 'npm --prefix frontend run build' ou acesse o dev server em http://localhost:4200",
    }


@app.get("/{full_path:path}", include_in_schema=False)
async def serve_spa_assets_or_fallback(full_path: str):
    if full_path.startswith("api/") or full_path == "api" or full_path in ("docs", "redoc", "openapi.json"):
        raise HTTPException(status_code=404, detail="Endpoint não encontrado.")

    dist_dir = _get_frontend_dist_dir()
    if not dist_dir:
        raise HTTPException(status_code=404, detail="Frontend compilado não encontrado.")

    # Proteção contra path traversal
    target = (dist_dir / full_path).resolve()
    if target.is_relative_to(dist_dir) and target.is_file():
        return FileResponse(target)

    return FileResponse(dist_dir / "index.html")





