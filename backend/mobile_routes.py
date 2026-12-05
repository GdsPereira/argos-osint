"""Router BFF Mobile (/api/mobile/*) — Thin-Client Server-Offload para Argos Mobile & AGY MCP.

Executa coleta, consolidação por IA e exportação integralmente no servidor,
retornando apenas projeções JSON enxutas e paginadas por ID.
"""
from __future__ import annotations

import logging
import os
from typing import Any, Literal, Optional

from fastapi import APIRouter, HTTPException, Query, Response
from fastapi.responses import PlainTextResponse
from pydantic import BaseModel, Field

import ai_service
import repository
from collectors.report_exporter import render_html_dossier, render_markdown_dossier

logger = logging.getLogger("argos.mobile")

router = APIRouter(prefix="/api/mobile", tags=["mobile"])


# ==========================================
# Schemas de Requisição Enxutos
# ==========================================

class MobileCaseNotesPatch(BaseModel):
    analyst_notes: Optional[str] = None
    add_pivot: Optional[str] = None


class MobileInstagramScanRequest(BaseModel):
    username: str = Field(..., min_length=1)
    max_posts: int = Field(15, ge=1, le=100)
    mode: Literal["auto", "apify", "insta", "own", "discovery"] = "auto"
    with_comments: bool = False
    with_stories: bool = True
    with_highlights: bool = True
    with_tagged: bool = True


class MobileInstagramChatRequest(BaseModel):
    message: str = Field(..., min_length=1)
    history: list[dict[str, str]] = Field(default_factory=list)


class MobileMultiSearchRequest(BaseModel):
    query: str = Field(..., min_length=1)
    search_mode: Literal["topic", "profile"] = "topic"
    platforms: list[str] = Field(
        default_factory=lambda: ["youtube", "reddit", "tiktok", "twitter", "threads", "instagram", "web"]
    )
    limit: int = Field(20, ge=1, le=50)


# ==========================================
# Helpers de Projeção Enxuta (Zero Bloat)
# ==========================================

def _extract_case_meta_from_summary(case_item: dict[str, Any]) -> tuple[str, bool]:
    """Extrai risk_level e has_ai_report se já disponíveis no resumo."""
    risk = str(case_item.get("risk_level") or "UNKNOWN").upper()
    has_ai = bool(case_item.get("has_ai_report"))
    return risk, has_ai


async def _enrich_cases_metadata(case_ids: list[str]) -> dict[str, tuple[str, bool]]:
    """Consulta leve no banco apenas para extrair risk_level e has_ai_report sem retornar case_data."""
    if not case_ids:
        return {}
    try:
        from sqlalchemy import select
        from database import get_db_session
        from models import OsintCaseModel

        out: dict[str, tuple[str, bool]] = {}
        async with get_db_session() as session:
            stmt = select(OsintCaseModel.id, OsintCaseModel.case_data).where(OsintCaseModel.id.in_(case_ids))
            res = await session.execute(stmt)
            for cid, cdata in res.all():
                if not isinstance(cdata, dict):
                    continue
                mob_ai = cdata.get("mobile_ai_report")
                legacy_ai = cdata.get("ai_assessment")
                if isinstance(mob_ai, dict) and mob_ai.get("executive_summary"):
                    out[cid] = (str(mob_ai.get("risk_level") or "MEDIUM").upper(), True)
                elif isinstance(legacy_ai, dict) and legacy_ai:
                    inner = legacy_ai.get("assessment") if isinstance(legacy_ai.get("assessment"), dict) else legacy_ai
                    out[cid] = (str(inner.get("opsec_risk_level") or "MEDIUM").upper(), True)
                else:
                    ti = cdata.get("threat_intelligence") or {}
                    risk = str(ti.get("risk_level") or "LOW").upper() if ti else "UNKNOWN"
                    out[cid] = (risk, False)
        return out
    except Exception:
        return {}


def _project_case_detail(case_id: str, case_data: dict[str, Any]) -> dict[str, Any]:
    """Projeta um dossiê completo salvo no banco em um resumo enxuto para leitura móvel."""
    distilled = ai_service.distill_osint_dossier(case_data)
    target = str(case_data.get("target") or case_data.get("query") or case_data.get("root_query") or case_id)
    entity_type = str(case_data.get("entity_type") or distilled.get("tipo_entidade") or "entity")
    title = str(case_data.get("title") or f"Caso OSINT: {target}")

    graph = case_data.get("entity_graph") or case_data.get("graph") or {}
    nodes_count = int(graph.get("total_nodes") or len(graph.get("nodes") or []))
    edges_count = int(graph.get("total_edges") or len(graph.get("edges") or graph.get("links") or []))

    summary_lines: list[str] = [f"Alvo: {target} ({entity_type.upper()})"]
    if nodes_count > 0:
        summary_lines.append(f"Grafo: {nodes_count} nós e {edges_count} vínculos")

    raw_summary = case_data.get("summary")
    if isinstance(raw_summary, dict):
        for k, v in list(raw_summary.items())[:8]:
            if v is not None and str(v).strip() and str(v) != "null":
                summary_lines.append(f"{k}: {str(v)[:140]}")

    top_findings: list[str] = []
    raw_findings = case_data.get("findings")
    if isinstance(raw_findings, list):
        for item in raw_findings[:12]:
            if isinstance(item, dict):
                lbl = item.get("title") or item.get("label") or item.get("source") or "Achado"
                det = item.get("detail") or item.get("value") or item.get("url") or ""
                top_findings.append(f"{lbl}: {str(det)[:140]}".strip(": "))
            elif isinstance(item, str) and item.strip():
                top_findings.append(item.strip()[:160])

    # Complementa achados e IOCs a partir dos módulos destilados caso findings brutos estejam vazios
    ti = distilled.get("ameacas_e_vazamentos") or {}
    if ti:
        breaches = int(ti.get("vazamentos") or 0)
        stealers = int(ti.get("infostealers") or 0)
        if breaches > 0 or stealers > 0:
            top_findings.append(
                f"Exposição: {breaches} vazamentos e {stealers} infostealers (Risco {ti.get('risco_credenciais', 'LOW')})"
            )
        for bd in (ti.get("detalhes_vazamentos") or [])[:4]:
            if isinstance(bd, dict) and bd.get("nome"):
                top_findings.append(f"Breach: {bd['nome']} ({bd.get('data') or 's/d'})")

    infra = distilled.get("infraestrutura_e_recon") or {}
    iocs_summary: list[str] = []
    for ip in (infra.get("dns_a") or [])[:5]:
        iocs_summary.append(f"IP: {ip}")
    for sub in (infra.get("subdominios_amostra") or [])[:5]:
        iocs_summary.append(f"Subdomínio: {sub}")
    for host in (infra.get("shodan_hosts") or [])[:4]:
        if isinstance(host, dict) and host.get("ip"):
            iocs_summary.append(f"Host: {host['ip']} portas={host.get('ports') or []}")

    ff = case_data.get("file_forensics") or {}
    if isinstance(ff, dict) and ff.get("hashes"):
        sha = (ff.get("hashes") or {}).get("sha256")
        if sha:
            iocs_summary.append(f"SHA-256 Arquivo: {sha}")
        by_type = (ff.get("iocs") or {}).get("by_type") or {}
        if isinstance(by_type, dict):
            for ioc_type, vals in list(by_type.items())[:5]:
                if isinstance(vals, list) and vals:
                    iocs_summary.append(f"{ioc_type} ({len(vals)}): {', '.join(str(x) for x in vals[:3])}")

    # Inclui resumo do AI report se já existir
    ai_report = case_data.get("mobile_ai_report")
    if not isinstance(ai_report, dict):
        legacy_ai = case_data.get("ai_assessment")
        if isinstance(legacy_ai, dict):
            inner = legacy_ai.get("assessment") if isinstance(legacy_ai.get("assessment"), dict) else legacy_ai
            if inner.get("executive_summary"):
                ai_report = {
                    "risk_level": str(inner.get("opsec_risk_level") or "MEDIUM").upper(),
                    "risk_score": int(inner.get("identity_confidence_score") or 50),
                    "executive_summary": str(inner.get("executive_summary") or ""),
                    "key_findings": (inner.get("key_findings") or [])[:8],
                    "iocs": (inner.get("exposed_vectors") or [])[:12],
                    "recommended_pivots": (inner.get("pivot_recommendations") or [])[:6],
                    "confidence": "HIGH",
                    "generated_at": case_data.get("saved_at"),
                }

    return {
        "id": case_id,
        "title": title,
        "entity_type": entity_type,
        "sha256_hash": case_data.get("sha256_hash"),
        "nodes_count": nodes_count,
        "edges_count": edges_count,
        "summary_lines": summary_lines[:15],
        "top_findings": top_findings[:12],
        "iocs_summary": iocs_summary[:15],
        "analyst_notes": case_data.get("analyst_notes") or "",
        "pivots_trail": case_data.get("pivots_trail") or [target],
        "ai_report": ai_report,
        "updated_at": case_data.get("updated_at") or case_data.get("saved_at"),
    }


def _project_post_media_items(p: dict[str, Any], fallback_img: Optional[str], fallback_vid: Optional[str], fallback_is_vid: bool) -> list[dict[str, Any]]:
    raw_items = p.get("media_items") or []
    items: list[dict[str, Any]] = []
    if isinstance(raw_items, list):
        for it in raw_items[:10]:
            if not isinstance(it, dict):
                continue
            im = str(it.get("image_url") or "").strip() or None
            vd = str(it.get("video_url") or "").strip() or None
            if im or vd:
                items.append({
                    "image_url": im,
                    "video_url": vd,
                    "is_video": bool(it.get("is_video") or vd),
                })
    if not items and (fallback_img or fallback_vid):
        items.append({
            "image_url": fallback_img,
            "video_url": fallback_vid,
            "is_video": fallback_is_vid,
        })
    return items


def _project_instagram_summary(analysis: dict[str, Any]) -> dict[str, Any]:
    """Projeta uma análise completa do Instagram em perfil + KPIs + posts + stories + destaques + sinais para mobile."""
    info = analysis.get("info") or {}
    summary = analysis.get("summary") or {}
    extra = analysis.get("extra") or {}
    raw_posts = analysis.get("top_posts") or analysis.get("posts") or []

    top_posts: list[dict[str, Any]] = []
    for p in raw_posts[:12]:
        if not isinstance(p, dict):
            continue
        shortcode = str(p.get("shortcode") or "")
        caption = str(p.get("legenda") or p.get("caption") or "").strip().replace("\n", " ")
        post_url = str(p.get("url") or (f"https://www.instagram.com/p/{shortcode}/" if shortcode else ""))
        img_url = str(p.get("image_url") or p.get("display_url") or p.get("thumbnail_url") or "").strip() or None
        vid_url = str(p.get("video_url") or "").strip() or None
        is_vid = bool(p.get("is_video") or vid_url or str(p.get("tipo") or "").lower() in ("video", "graphvideo"))
        top_posts.append({
            "shortcode": shortcode,
            "url": post_url,
            "image_url": img_url,
            "video_url": vid_url,
            "media_items": _project_post_media_items(p, img_url, vid_url, is_vid),
            "caption": caption[:180],
            "likes": int(p.get("curtidas") if p.get("curtidas") is not None else (p.get("likes") or 0)),
            "comments": int(p.get("comentarios") if p.get("comentarios") is not None else (p.get("comments") or 0)),
            "media_type": str(p.get("tipo") or p.get("media_type") or "post"),
            "is_video": is_vid,
            "timestamp": p.get("data") or p.get("timestamp"),
            "location": str(p.get("local") or p.get("location") or "").strip() or None,
        })

    stories: list[dict[str, Any]] = []
    for s in (extra.get("stories") or [])[:12]:
        if not isinstance(s, dict):
            continue
        st_vid = str(s.get("video_url") or "").strip() or None
        st_img = str(s.get("image_url") or s.get("thumbnail_url") or s.get("display_url") or s.get("url") or s.get("media_url") or "").strip() or None
        stories.append({
            "url": str(s.get("url") or s.get("media_url") or ""),
            "image_url": st_img,
            "video_url": st_vid,
            "is_video": bool(s.get("is_video") or st_vid),
            "timestamp": s.get("data") or s.get("timestamp"),
            "caption": str(s.get("legenda") or s.get("caption") or "").strip()[:120] or None,
            "link_sticker": str(s.get("link_sticker") or "").strip() or None,
        })

    highlights: list[dict[str, Any]] = []
    for h in (extra.get("highlights") or [])[:10]:
        if not isinstance(h, dict):
            continue
        h_items = h.get("items") or h.get("stories") or []
        projected_items: list[dict[str, Any]] = []
        if isinstance(h_items, list):
            for hi in h_items[:8]:
                if not isinstance(hi, dict):
                    continue
                hi_vid = str(hi.get("video_url") or "").strip() or None
                hi_img = str(hi.get("thumbnail_url") or hi.get("image_url") or hi.get("media_url") or "").strip() or None
                projected_items.append({
                    "url": str(hi.get("media_url") or hi.get("url") or ""),
                    "image_url": hi_img,
                    "video_url": hi_vid,
                    "is_video": bool(hi.get("is_video") or hi_vid),
                    "timestamp": hi.get("timestamp") or hi.get("data"),
                    "caption": str(hi.get("caption") or "").strip()[:120] or None,
                    "link_sticker": str(hi.get("link_sticker") or "").strip() or None,
                })
        highlights.append({
            "title": str(h.get("title") or h.get("nome") or "Destaque").strip(),
            "url": str(h.get("url") or "").strip(),
            "cover_url": str(h.get("cover") or h.get("coverImageUrl") or h.get("cover_url") or "").strip() or None,
            "items_count": int(h.get("items_count") if h.get("items_count") is not None else len(h_items)),
            "items": projected_items,
        })

    tagged_posts: list[dict[str, Any]] = []
    for t in (extra.get("tagged") or [])[:8]:
        if not isinstance(t, dict):
            continue
        t_code = str(t.get("shortcode") or "")
        t_vid = str(t.get("video_url") or "").strip() or None
        t_img = str(t.get("image_url") or t.get("display_url") or t.get("thumbnail_url") or "").strip() or None
        t_is_vid = bool(t.get("is_video") or t_vid)
        tagged_posts.append({
            "shortcode": t_code,
            "url": str(t.get("url") or (f"https://www.instagram.com/p/{t_code}/" if t_code else "")),
            "image_url": t_img,
            "video_url": t_vid,
            "media_items": _project_post_media_items(t, t_img, t_vid, t_is_vid),
            "caption": str(t.get("legenda") or t.get("caption") or "").strip().replace("\n", " ")[:120],
            "likes": int(t.get("curtidas") if t.get("curtidas") is not None else (t.get("likes") or 0)),
            "comments": int(t.get("comentarios") if t.get("comentarios") is not None else (t.get("comments") or 0)),
            "media_type": str(t.get("tipo") or t.get("media_type") or "tagged"),
            "is_video": t_is_vid,
            "timestamp": t.get("data") or t.get("timestamp"),
            "location": str(t.get("local") or "").strip() or None,
        })

    hashtags_raw = ((analysis.get("hashtags") or {}).get("top") or [])[:10]
    top_hashtags = [str(x.get("item") if isinstance(x, dict) else x) for x in hashtags_raw if x]
    mentions_raw = (analysis.get("mentions") or [])[:8]
    top_mentions = [str(x.get("item") if isinstance(x, dict) else x) for x in mentions_raw if x]
    locations_raw = (analysis.get("locations") or [])[:6]
    top_locations = [str(x.get("item") if isinstance(x, dict) else x) for x in locations_raw if x]
    comments_obj = analysis.get("comments") or {}
    sentiment = comments_obj.get("sentiment") or {}

    ai_rep = analysis.get("ai_report") or {}
    ai_summary = str(ai_rep.get("executive_summary") or "").strip() if isinstance(ai_rep, dict) else ""

    return {
        "id": analysis.get("id") or analysis.get("db_id") or "",
        "username": str(info.get("username") or "").lstrip("@"),
        "full_name": str(info.get("nome_completo") or info.get("full_name") or ""),
        "biography": str(info.get("biografia") or info.get("bio") or info.get("biography") or "")[:320],
        "is_verified": bool(info.get("verificado") or info.get("is_verified")),
        "is_private": bool(info.get("privado") or info.get("is_private")),
        "is_business": bool(info.get("conta_business") or info.get("is_business")),
        "category": str(info.get("categoria_business") or info.get("category") or "").strip() or None,
        "external_url": str(info.get("link_externo") or info.get("external_url") or "").strip() or None,
        "profile_pic_url": str(info.get("foto_perfil") or info.get("profile_pic_url") or "").strip() or None,
        "followers": int(info.get("seguidores") or info.get("followers") or 0),
        "following": int(info.get("seguindo") or info.get("following") or 0),
        "posts_count": int(info.get("posts") or info.get("posts_count") or len(analysis.get("posts") or [])),
        "engagement_rate": float(summary.get("taxa_engajamento") or 0.0),
        "avg_likes": float(summary.get("media_curtidas") or 0.0),
        "avg_comments": float(summary.get("media_comentarios") or 0.0),
        "posts_per_week": summary.get("posts_por_semana"),
        "best_day": summary.get("melhor_dia"),
        "best_hour": summary.get("melhor_hora"),
        "total_interactions": int(summary.get("total_interacoes") or 0),
        "top_posts": top_posts,
        "stories": stories,
        "highlights": highlights,
        "tagged_posts": tagged_posts,
        "top_hashtags": top_hashtags,
        "top_mentions": top_mentions,
        "top_locations": top_locations,
        "comments_sentiment": {
            "total": int(comments_obj.get("total") or 0),
            "positivo": int(sentiment.get("positivo") or 0),
            "neutro": int(sentiment.get("neutro") or 0),
            "negativo": int(sentiment.get("negativo") or 0),
        },
        "ai_summary": ai_summary or None,
        "created_at": analysis.get("db_saved_at") or analysis.get("created_at"),
    }


# ==========================================
# Endpoints de Casos & Investigação OSINT
# ==========================================

@router.get("/cases")
async def mobile_list_cases(
    limit: int = Query(20, ge=1, le=100),
    offset: int = Query(0, ge=0),
    q: str = Query(""),
) -> list[dict[str, Any]]:
    """Lista enxuta e paginada de Casos OSINT salvos no servidor."""
    fetch_limit = min(max(limit + offset + (50 if q.strip() else 0), limit + offset), 200)
    raw_cases = await repository.list_osint_cases(limit=fetch_limit)

    needle = q.strip().lower()
    if needle:
        raw_cases = [
            c for c in raw_cases
            if needle in str(c.get("title") or "").lower()
            or needle in str(c.get("root_query") or "").lower()
            or needle in str(c.get("entity_type") or "").lower()
        ]

    sliced = raw_cases[offset: offset + limit]
    meta_map = await _enrich_cases_metadata([str(c.get("id") or "") for c in sliced if c.get("id")])

    results: list[dict[str, Any]] = []
    for c in sliced:
        cid = str(c.get("id") or "")
        risk_default, has_ai_default = _extract_case_meta_from_summary(c)
        risk_level, has_ai_report = meta_map.get(cid, (risk_default, has_ai_default))
        results.append({
            "id": cid,
            "title": c.get("title") or f"Caso OSINT: {c.get('root_query', cid)}",
            "entity_type": c.get("entity_type") or "entity",
            "risk_level": risk_level,
            "nodes_count": int(c.get("total_nodes") or 0),
            "edges_count": int(c.get("total_edges") or 0),
            "has_ai_report": has_ai_report,
            "updated_at": c.get("updated_at") or c.get("created_at"),
        })
    return results


@router.get("/cases/{case_id}")
async def mobile_get_case(case_id: str) -> dict[str, Any]:
    """Retorna visão resumida de um caso específico sem trafegar grafos ou payloads brutos."""
    case_data = await repository.get_osint_case_by_id(case_id)
    if not case_data:
        raise HTTPException(status_code=404, detail="Caso de investigação não encontrado.")
    return _project_case_detail(case_id, case_data)


@router.patch("/cases/{case_id}/notes")
async def mobile_patch_case_notes(case_id: str, req: MobileCaseNotesPatch) -> dict[str, Any]:
    """Atualiza notas do analista e/ou trilha de pivôs de um caso no servidor."""
    case_data = await repository.get_osint_case_by_id(case_id)
    if not case_data:
        raise HTTPException(status_code=404, detail="Caso de investigação não encontrado.")

    notes = req.analyst_notes if req.analyst_notes is not None else case_data.get("analyst_notes")
    trail = list(case_data.get("pivots_trail") or [])
    if req.add_pivot and req.add_pivot.strip():
        pivot = req.add_pivot.strip()
        if pivot not in trail:
            trail.append(pivot)

    updated = await repository.upsert_osint_case(
        case_data=case_data,
        case_id=case_id,
        title=case_data.get("title"),
        pivots_trail=trail,
        analyst_notes=notes,
    )
    if not updated:
        raise HTTPException(status_code=500, detail="Falha ao atualizar notas do caso.")

    case_data["analyst_notes"] = notes
    case_data["pivots_trail"] = trail
    return _project_case_detail(case_id, case_data)


@router.delete("/cases/{case_id}")
async def mobile_delete_case(case_id: str) -> dict[str, Any]:
    """Remove um caso do banco de dados do servidor."""
    deleted = await repository.delete_osint_case(case_id)
    if not deleted:
        raise HTTPException(status_code=404, detail="Caso não encontrado ou já excluído.")
    return {"deleted": True, "id": case_id}


@router.post("/cases/{case_id}/consolidate")
async def mobile_consolidate_case(case_id: str) -> dict[str, Any]:
    """Consolida o caso direto do banco via IA e persiste o relatório estruturado no servidor."""
    case_data = await repository.get_osint_case_by_id(case_id)
    if not case_data:
        raise HTTPException(status_code=404, detail="Caso de investigação não encontrado.")

    case_record = {
        "id": case_id,
        "title": case_data.get("title") or f"Caso OSINT: {case_data.get('query') or case_id}",
        "root_query": case_data.get("query") or case_data.get("target") or "",
        "entity_type": case_data.get("entity_type") or "entity",
        "analyst_notes": case_data.get("analyst_notes") or "",
        "pivots_trail": case_data.get("pivots_trail") or [],
        "case_data": case_data,
    }
    ai_report = await ai_service.consolidate_case_report(case_record)

    case_data["mobile_ai_report"] = ai_report
    await repository.upsert_osint_case(
        case_data=case_data,
        case_id=case_id,
        title=case_data.get("title"),
        pivots_trail=case_data.get("pivots_trail"),
        analyst_notes=case_data.get("analyst_notes"),
    )

    return {
        "case_id": case_id,
        "ai_report": ai_report,
    }


@router.get("/cases/{case_id}/export")
async def mobile_export_case(
    case_id: str,
    format: Literal["md", "html"] = Query("md"),
) -> Response:
    """Exporta o dossiê consolidado (incluindo relatório IA) em Markdown ou HTML pronto para compartilhamento."""
    case_data = await repository.get_osint_case_by_id(case_id)
    if not case_data:
        raise HTTPException(status_code=404, detail="Caso de investigação não encontrado.")

    analyst_notes = str(case_data.get("analyst_notes") or "")
    ai_assessment = case_data.get("ai_assessment")
    mob_ai = case_data.get("mobile_ai_report")

    if not ai_assessment and isinstance(mob_ai, dict):
        ai_assessment = {
            "assessment": {
                "tlp_classification": "TLP:AMBER",
                "opsec_risk_level": str(mob_ai.get("risk_level") or "MEDIUM").lower(),
                "identity_confidence_score": int(mob_ai.get("risk_score") or 50),
                "executive_summary": mob_ai.get("executive_summary") or "",
                "key_findings": mob_ai.get("key_findings") or [],
                "exposed_vectors": mob_ai.get("iocs") or [],
                "pivot_recommendations": mob_ai.get("recommended_pivots") or [],
            }
        }

    if format == "md":
        content = render_markdown_dossier(
            dossier=case_data,
            ai_assessment=ai_assessment if isinstance(ai_assessment, dict) else None,
            analyst_notes=analyst_notes,
        )
        return PlainTextResponse(content=content, media_type="text/markdown; charset=utf-8")

    html_content = render_html_dossier(
        dossier=case_data,
        ai_assessment=ai_assessment if isinstance(ai_assessment, dict) else None,
        analyst_notes=analyst_notes,
    )
    return Response(
        content=html_content,
        media_type="text/html; charset=utf-8",
        headers={
            "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; img-src data:;",
            "X-Content-Type-Options": "nosniff",
        },
    )


# ==========================================
# Endpoints de Instagram Scan & IA por ID
# ==========================================

@router.post("/instagram/scan", status_code=202)
async def mobile_instagram_scan(req: MobileInstagramScanRequest) -> dict[str, Any]:
    """Dispara scan assíncrono de perfil Instagram no servidor e retorna job_id leve."""
    import main as app_main

    clean_user = req.username.strip().lstrip("@")
    if not clean_user:
        raise HTTPException(status_code=400, detail="Informe um @username válido.")

    if req.mode == "auto":
        selected_source = "apify" if os.getenv("APIFY_TOKEN", "").strip() else "insta"
    else:
        selected_source = req.mode

    analyze_req = app_main.AnalyzeRequest(
        source=selected_source,
        username=clean_user,
        max_posts=req.max_posts,
        with_comments=req.with_comments,
        with_stories=req.with_stories,
        with_highlights=req.with_highlights,
        with_tagged=req.with_tagged,
    )
    job_resp = await app_main.analyze_async(analyze_req)
    return {
        "job_id": job_resp["job_id"],
        "status": job_resp.get("status", "queued"),
        "source": selected_source,
        "username": clean_user,
    }


@router.get("/instagram/jobs/{job_id}")
async def mobile_instagram_job_status(job_id: str) -> dict[str, Any]:
    """Polling enxuto do job de scan Instagram: retorna resumo compacto ao concluir."""
    import main as app_main

    job = await app_main.job_manager.get_job(job_id)
    if not job:
        raise HTTPException(status_code=404, detail="Job não encontrado.")

    status_val = job.status.value
    if status_val == "completed":
        result = job.result or {}
        report_id = result.get("id") or result.get("db_id") or ""
        return {
            "job_id": job.id,
            "status": "completed",
            "progress": job.progress,
            "report_id": report_id,
            "summary": _project_instagram_summary(result),
        }

    if status_val in ("failed", "cancelled"):
        return {
            "job_id": job.id,
            "status": status_val,
            "progress": job.progress,
            "error": job.error or "Job não concluído.",
        }

    return {
        "job_id": job.id,
        "status": status_val,
        "progress": job.progress,
    }


@router.get("/instagram/reports")
async def mobile_list_instagram_reports(
    limit: int = Query(20, ge=1, le=100),
    offset: int = Query(0, ge=0),
) -> list[dict[str, Any]]:
    """Lista enxuta de relatórios do Instagram salvos no PostgreSQL."""
    rows = await repository.list_analyses(limit=limit, offset=offset)
    return [
        {
            "id": r.get("id"),
            "username": r.get("username"),
            "full_name": r.get("full_name") or "",
            "followers": int(r.get("followers") or 0),
            "following": int(r.get("following") or 0),
            "posts_count": int(r.get("posts_count") or 0),
            "engagement_rate": float(r.get("engagement_rate") or 0.0),
            "avg_likes": float(r.get("avg_likes") or 0.0),
            "avg_comments": float(r.get("avg_comments") or 0.0),
            "has_ai_reports": bool(r.get("has_ai_reports")),
            "created_at": r.get("created_at"),
        }
        for r in rows
    ]


@router.get("/instagram/reports/{report_id}")
async def mobile_get_instagram_report(report_id: str) -> dict[str, Any]:
    """Retorna resumo enxuto (KPIs + Top 5 posts + IA) de um relatório do Instagram por ID."""
    analysis = await repository.get_analysis_by_id(report_id)
    if not analysis:
        raise HTTPException(status_code=404, detail="Relatório do Instagram não encontrado.")
    projected = _project_instagram_summary(analysis)
    if isinstance(analysis.get("ai_report"), dict):
        projected["ai_diagnosis"] = analysis["ai_report"]
    return projected


@router.post("/instagram/reports/{report_id}/ai-diagnose")
async def mobile_instagram_ai_diagnose(report_id: str) -> dict[str, Any]:
    """Gera diagnóstico estratégico de IA direto pelo report_id salvo no servidor."""
    analysis = await repository.get_analysis_by_id(report_id)
    if not analysis:
        raise HTTPException(status_code=404, detail="Relatório do Instagram não encontrado.")

    try:
        diagnosis = await ai_service.generate_diagnosis(analysis_data=analysis, focus="general")
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    except Exception as exc:
        logger.error(f"Erro no diagnóstico IA mobile para {report_id}: {exc}", exc_info=True)
        raise HTTPException(status_code=502, detail=f"Erro ao gerar diagnóstico IA: {exc}")

    username = (analysis.get("info") or {}).get("username") or ""
    meta = diagnosis.get("meta") or {}
    try:
        await repository.save_ai_report(
            username=username,
            focus="general",
            provider=meta.get("provider") or ai_service.get_ai_config().get("provider", ""),
            model=meta.get("model") or ai_service.get_ai_config().get("model", ""),
            diagnosis_data=diagnosis,
            analysis_id=report_id,
        )
    except Exception as db_err:
        logger.warning(f"Aviso ao persistir diagnóstico IA mobile: {db_err}")

    return {
        "report_id": report_id,
        "health_score": diagnosis.get("health_score"),
        "executive_summary": diagnosis.get("executive_summary") or "",
        "quick_wins": (diagnosis.get("quick_wins") or [])[:5],
        "swot": diagnosis.get("swot") or {},
        "meta": meta,
    }


@router.post("/instagram/reports/{report_id}/ai-chat")
async def mobile_instagram_ai_chat(report_id: str, req: MobileInstagramChatRequest) -> dict[str, Any]:
    """Chat consultor IA contextualizado pelo report_id salvo no servidor (sem upload de análise)."""
    analysis = await repository.get_analysis_by_id(report_id)
    if not analysis:
        raise HTTPException(status_code=404, detail="Relatório do Instagram não encontrado.")

    messages = list(req.history[-10:]) + [{"role": "user", "content": req.message.strip()}]
    try:
        res = await ai_service.chat_with_profile(analysis_data=analysis, messages=messages)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    except Exception as exc:
        logger.error(f"Erro no chat IA mobile para {report_id}: {exc}", exc_info=True)
        raise HTTPException(status_code=502, detail=f"Erro no chat IA: {exc}")

    meta = res.get("meta") or {}
    return {
        "report_id": report_id,
        "reply": res.get("reply") or "",
        "provider": meta.get("provider") or "",
        "model": meta.get("model") or "",
    }


# ==========================================
# Endpoints de Grafo Enxuto & Multi-Rede 360°
# ==========================================

def _infer_node_risk(node: dict[str, Any]) -> str:
    raw_risk = str(node.get("risk") or (node.get("metadata") or {}).get("risk") or "").upper()
    if raw_risk in ("LOW", "MEDIUM", "HIGH", "CRITICAL"):
        return raw_risk
    ntype = str(node.get("type") or "").lower()
    cat = str(node.get("category") or "").lower()
    if any(k in ntype or k in cat for k in ("breach", "stealer", "leak", "vuln", "alert")):
        return "HIGH"
    if any(k in ntype or k in cat for k in ("email", "phone", "port", "subdomain")):
        return "MEDIUM"
    return "LOW"


def _project_case_graph(case_id: str, case_data: dict[str, Any]) -> dict[str, Any]:
    """Projeta grafo de entidades enxuto (máx 40 nós / 60 arestas) para Canvas móvel."""
    target = str(case_data.get("target") or case_data.get("query") or case_data.get("root_query") or case_id)
    graph = case_data.get("entity_graph") or case_data.get("graph") or {}
    raw_nodes = graph.get("nodes") if isinstance(graph, dict) else None
    raw_edges = (graph.get("edges") or graph.get("links")) if isinstance(graph, dict) else None

    if not raw_nodes:
        try:
            from collectors.osint_collector import OsintCollector

            rebuilt = OsintCollector.build_entity_graph(case_data)
            if isinstance(rebuilt, dict):
                raw_nodes = rebuilt.get("nodes") or []
                raw_edges = rebuilt.get("edges") or rebuilt.get("links") or []
        except Exception as exc:
            logger.debug(f"Falha ao reconstruir grafo para {case_id}: {exc}")
            raw_nodes = []
            raw_edges = []

    projected_nodes: list[dict[str, Any]] = []
    seen_ids: set[str] = set()
    for n in (raw_nodes or [])[:40]:
        if not isinstance(n, dict):
            continue
        nid = str(n.get("id") or n.get("label") or "").strip()
        if not nid or nid in seen_ids:
            continue
        seen_ids.add(nid)
        meta = n.get("metadata") if isinstance(n.get("metadata"), dict) else {}
        val = str(n.get("value") or meta.get("value") or n.get("label") or nid)
        projected_nodes.append({
            "id": nid,
            "label": str(n.get("label") or nid)[:48],
            "type": str(n.get("type") or n.get("category") or "entity").lower(),
            "risk": _infer_node_risk(n),
            "value": val[:120],
        })

    projected_edges: list[dict[str, Any]] = []
    for e in (raw_edges or []):
        if len(projected_edges) >= 60:
            break
        if not isinstance(e, dict):
            continue
        src = str(e.get("source") or e.get("from") or "").strip()
        dst = str(e.get("target") or e.get("to") or "").strip()
        if src in seen_ids and dst in seen_ids and src != dst:
            projected_edges.append({
                "source": src,
                "target": dst,
                "label": str(e.get("label") or e.get("relation") or "")[:36],
            })

    total_nodes = int((graph.get("total_nodes") if isinstance(graph, dict) else None) or len(projected_nodes))
    total_edges = int((graph.get("total_edges") if isinstance(graph, dict) else None) or len(projected_edges))
    return {
        "case_id": case_id,
        "target": target,
        "total_nodes": total_nodes,
        "total_edges": total_edges,
        "nodes": projected_nodes,
        "edges": projected_edges,
    }


def _project_multi_search_result(run_data: dict[str, Any]) -> dict[str, Any]:
    """Projeta resultado de busca multiplataforma em JSON compacto para mobile."""
    search_id = str(run_data.get("db_id") or run_data.get("id") or "")
    platforms = list(run_data.get("platforms_requested") or run_data.get("platforms") or [])
    raw_posts = run_data.get("posts") or run_data.get("items") or []

    platform_counts: dict[str, int] = {}
    summaries = run_data.get("platform_summaries")
    if isinstance(summaries, dict):
        for plat, val in summaries.items():
            if isinstance(val, dict):
                platform_counts[str(plat)] = int(val.get("count") or val.get("items_count") or val.get("total") or 0)
            elif isinstance(val, int):
                platform_counts[str(plat)] = val

    if not platform_counts and isinstance(raw_posts, list):
        for p in raw_posts:
            if isinstance(p, dict):
                plat = str(p.get("platform") or "web")
                platform_counts[plat] = platform_counts.get(plat, 0) + 1

    top_items: list[dict[str, Any]] = []
    for p in (raw_posts or [])[:15]:
        if not isinstance(p, dict):
            continue
        likes = int(p.get("likes") or 0)
        comments = int(p.get("comments_count") or p.get("comments") or 0)
        views = int(p.get("views") or 0)
        engagement = views if views > 0 else (likes + comments)
        title = str(p.get("title") or p.get("content") or p.get("text") or "").strip()
        top_items.append({
            "platform": str(p.get("platform") or "web"),
            "title": title[:160],
            "author": str(p.get("author_username") or p.get("author") or "")[:64],
            "url": str(p.get("url") or p.get("post_url") or ""),
            "engagement": engagement,
            "published_at": str(p.get("published_at") or p.get("timestamp") or ""),
        })

    return {
        "search_id": search_id,
        "query": str(run_data.get("query") or ""),
        "search_mode": str(run_data.get("search_mode") or "topic"),
        "platforms": platforms,
        "total_items": int(run_data.get("total_items") or len(raw_posts)),
        "platform_counts": platform_counts,
        "top_items": top_items,
    }


@router.get("/cases/{case_id}/graph")
async def mobile_get_case_graph(case_id: str) -> dict[str, Any]:
    """Retorna projeção enxuta de grafo (nós e arestas) para visualização nativa no app."""
    case_data = await repository.get_osint_case_by_id(case_id)
    if not case_data:
        raise HTTPException(status_code=404, detail="Caso de investigação não encontrado.")
    return _project_case_graph(case_id, case_data)


@router.post("/multi-search", status_code=202)
async def mobile_multi_search(req: MobileMultiSearchRequest) -> dict[str, Any]:
    """Dispara busca transmídia multiplataforma assíncrona no servidor e retorna job_id."""
    import asyncio
    import main as app_main

    clean_query = req.query.strip()
    if not clean_query:
        raise HTTPException(status_code=400, detail="Termo de busca ou perfil não informado.")
    clean_platforms = [p.strip().lower() for p in req.platforms if p.strip()]
    if not clean_platforms:
        raise HTTPException(status_code=400, detail="Selecione pelo menos uma plataforma.")

    full_req = app_main.MultiSearchRequest(
        search_mode=req.search_mode,
        query=clean_query,
        platforms=clean_platforms,
        limit=req.limit,
    )
    job = await app_main.job_manager.create_job(full_req.model_dump())
    task = asyncio.create_task(app_main._run_multi_search_background(job.id, full_req))
    app_main._background_tasks.add(task)
    task.add_done_callback(app_main._background_tasks.discard)

    return {
        "job_id": job.id,
        "status": "pending",
        "query": clean_query,
        "search_mode": req.search_mode,
        "platforms": clean_platforms,
    }


@router.get("/multi-search/jobs/{job_id}")
async def mobile_multi_search_job_status(job_id: str) -> dict[str, Any]:
    """Polling enxuto do job de busca multiplataforma."""
    import main as app_main

    job = await app_main.job_manager.get_job(job_id)
    if not job:
        raise HTTPException(status_code=404, detail="Job Multi-Rede não encontrado.")

    status_val = job.status.value
    if status_val == "completed":
        result = job.result or {}
        return {
            "job_id": job.id,
            "status": "completed",
            "progress": job.progress,
            "summary": _project_multi_search_result(result),
        }

    if status_val in ("failed", "cancelled"):
        return {
            "job_id": job.id,
            "status": status_val,
            "progress": job.progress,
            "error": job.error or "Job Multi-Rede não concluído.",
        }

    return {
        "job_id": job.id,
        "status": status_val,
        "progress": job.progress,
    }


@router.get("/multi-search/runs")
async def mobile_list_multi_search_runs(
    limit: int = Query(15, ge=1, le=50),
) -> dict[str, Any]:
    """Lista histórico enxuto de buscas multiplataforma persistidas no servidor."""
    rows = await repository.list_search_runs(limit=limit)
    items = [
        {
            "id": str(r.get("id") or ""),
            "query": str(r.get("query") or ""),
            "search_mode": str(r.get("search_mode") or "topic"),
            "platforms": list(r.get("platforms") or []),
            "total_items": int(r.get("total_items") or 0),
            "created_at": r.get("created_at"),
        }
        for r in rows
    ]
    return {"items": items, "count": len(items)}


@router.get("/multi-search/runs/{search_id}")
async def mobile_get_multi_search_run(search_id: str) -> dict[str, Any]:
    """Retorna projeção enxuta de uma busca multiplataforma salva pelo ID."""
    run = await repository.get_search_run_by_id(search_id)
    if not run:
        raise HTTPException(status_code=404, detail="Busca multiplataforma não encontrada.")
    return _project_multi_search_result(run)


@router.post("/multi-search/runs/{search_id}/ai-audit")
async def mobile_multi_search_ai_audit(search_id: str) -> dict[str, Any]:
    """Executa auditoria 360° por IA a partir de um search_id salvo no servidor (com fallback heurístico)."""
    run = await repository.get_search_run_by_id(search_id)
    if not run:
        raise HTTPException(status_code=404, detail="Busca multiplataforma não encontrada.")

    query = str(run.get("query") or search_id)
    projected = _project_multi_search_result(run)

    try:
        audit = await ai_service.generate_omnichannel_audit(search_data=run)
        report = audit.get("report") if isinstance(audit.get("report"), dict) else {}
        meta = audit.get("meta") if isinstance(audit.get("meta"), dict) else {}
        executive_summary = str(report.get("executive_summary") or "").strip()
        key_insights = [str(x) for x in (report.get("strategic_recommendations") or [])[:6]]
        content_ideas: list[str] = []
        for idea in (report.get("content_repurpose_ideas") or [])[:5]:
            if isinstance(idea, dict):
                src = idea.get("source_platform") or ""
                dst = idea.get("target_platform") or ""
                concept = idea.get("concept") or idea.get("hook_3s") or ""
                if concept:
                    content_ideas.append(f"{src} -> {dst}: {concept}".strip(" :>"))
            elif isinstance(idea, str):
                content_ideas.append(idea)
        provider = str(meta.get("provider") or "")
        model = str(meta.get("model") or "")
        try:
            await repository.save_omnichannel_report(
                search_run_id=search_id,
                query=query,
                provider=provider,
                model=model,
                executive_summary=executive_summary,
                report_data=report,
            )
        except Exception as db_err:
            logger.warning(f"Aviso ao persistir auditoria omnichannel mobile: {db_err}")
    except Exception as exc:
        logger.info(f"Fallback determinístico na auditoria multi-rede ({search_id}): {exc}")
        plat_summary = ", ".join(f"{k}: {v}" for k, v in projected["platform_counts"].items()) or "sem contagem"
        executive_summary = (
            f"Auditoria automática para '{query}' ({projected['search_mode']}): "
            f"{projected['total_items']} registros agregados ({plat_summary})."
        )
        key_insights = [
            f"Total de itens coletados: {projected['total_items']}",
            f"Redes com sinal: {', '.join(projected['platform_counts'].keys()) or 'nenhuma'}",
        ]
        content_ideas = [
            f"Cruzar menções de {query} com os casos OSINT ativos para identificar perfis-ponte."
        ]
        provider = "argos-heuristic"
        model = "deterministic-v1"

    return {
        "search_id": search_id,
        "executive_summary": executive_summary,
        "key_insights": key_insights,
        "content_ideas": content_ideas,
        "provider": provider,
        "model": model,
    }
