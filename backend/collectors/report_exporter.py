"""Argos OSINT — Gerador de Relatórios Forenses Estruturados (HTML Print-to-PDF & Markdown).

Produz dossiês autônomos de inteligência prontos para arquivo, auditoria ou impressão em PDF,
incluindo Cadeia de Custódia SHA-256, classificação TLP, resumo executivo de IA, tabelas de
evidências multi-formato e notas do analista.
"""
from __future__ import annotations

import html
from datetime import datetime, timezone
from typing import Any, Optional


def _esc(val: Any) -> str:
    return html.escape(str(val if val is not None else ""))


def render_markdown_dossier(
    dossier: dict[str, Any],
    ai_assessment: Optional[dict[str, Any]] = None,
    analyst_notes: str = "",
) -> str:
    """Compila o dossiê completo em Markdown limpo."""
    now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M:%S UTC")
    target = dossier.get("target") or dossier.get("query") or "Alvo"
    etype = dossier.get("entity_label") or dossier.get("entity_type") or "OSINT"
    sha = dossier.get("sha256_hash") or "N/A"
    graph = dossier.get("entity_graph") or {}
    transforms = dossier.get("transforms_executed") or []

    lines: list[str] = [
        f"# Dossiê de Inteligência OSINT — {target}",
        "",
        f"- **Gerado em:** {now_iso}",
        f"- **Tipo de Entidade:** {etype}",
        f"- **Hash Forense (SHA-256):** `{sha}`",
        f"- **Grafo de Vínculos:** {graph.get('total_nodes', 0)} nós • {graph.get('total_edges', 0)} conexões",
        "",
    ]

    if analyst_notes.strip():
        lines.extend(["## Notas do Analista", "", analyst_notes.strip(), ""])

    if transforms:
        lines.append("## Transforms Executadas")
        lines.append("")
        for t in transforms:
            lines.append(f"- {t}")
        lines.append("")

    if ai_assessment and isinstance(ai_assessment.get("assessment"), dict):
        a = ai_assessment["assessment"]
        lines.extend([
            "## Avaliação Executiva de IA & Risco OPSEC",
            "",
            f"- **Classificação TLP:** `{a.get('tlp_classification', 'TLP:AMBER')}`",
            f"- **Risco OPSEC:** `{str(a.get('opsec_risk_level', 'medium')).upper()}`",
            f"- **Score de Confiança:** `{a.get('identity_confidence_score', 0)}%`",
            "",
            str(a.get("executive_summary") or ""),
            "",
        ])
        if a.get("key_findings"):
            lines.append("### Principais Achados Evidenciados")
            for kf in a["key_findings"]:
                lines.append(f"- {kf}")
            lines.append("")
        if a.get("exposed_vectors"):
            lines.append("### Vetores de Exposição")
            for v in a["exposed_vectors"]:
                lines.append(f"- {v}")
            lines.append("")
        if a.get("mitigation_actions"):
            lines.append("### Plano de Mitigação & Defesa")
            for ma in a["mitigation_actions"]:
                lines.append(f"- {ma}")
            lines.append("")
        if a.get("pivot_recommendations"):
            lines.append("### Recomendações de Pivô")
            for p in a["pivot_recommendations"]:
                lines.append(f"- {p}")
            lines.append("")

    # Data Breaches, Infostealers & Exposição de Credenciais
    ti = dossier.get("threat_intelligence")
    if isinstance(ti, dict):
        lines.extend([
            "## Data Breaches, Infostealers & Exposição de Credenciais",
            "",
            f"- **Risco de Credenciais:** `{ti.get('risk_level', 'LOW')}` (Score: `{ti.get('risk_score', 0)}/100`)",
            f"- **Incidentes (Data Breaches):** `{ti.get('breaches_found', 0)}`",
            f"- **Infecções por Infostealer:** `{ti.get('stealers_found', 0)}`",
            f"- **Registros em Combo-Lists:** `{ti.get('combo_exposures_count', 0)}`",
        ])
        if ti.get("exposed_data_classes"):
            lines.append(f"- **Classes de Dados Expostos:** {', '.join(ti['exposed_data_classes'])}")
        lines.append("")
        if ti.get("breach_details"):
            lines.append("### Incidentes de Vazamento Confirmados")
            for bd in ti["breach_details"][:20]:
                dt = f" ({bd.get('date')})" if bd.get("date") else ""
                dc = ", ".join(bd.get("data_classes") or [])
                lines.append(f"- **{bd.get('name')}**{dt} — Fonte: {bd.get('source_engine', 'OSINT')} • Dados: {dc or 'E-mails'}")
            lines.append("")
        if ti.get("stealers"):
            lines.append("### Hosts Comprometidos por Malware Infostealer")
            for st in ti["stealers"][:10]:
                lines.append(f"- **{st.get('computer_name')}** ({st.get('operating_system')}) — Malware: `{st.get('malware_path')}` em {str(st.get('date_compromised') or '')[:10]}")
            lines.append("")
        dsi = ti.get("domain_stealer_intel")
        if isinstance(dsi, dict) and int(dsi.get("total_compromised") or 0) > 0:
            lines.extend([
                "### Detalhamento Corporativo de Infostealers (HudsonRock Cavalier)",
                f"- **Total Comprometido:** `{dsi.get('total_compromised')}` (`{dsi.get('employees_compromised', 0)}` colaboradores • `{dsi.get('users_compromised', 0)}` clientes/usuários • `{dsi.get('third_parties_compromised', 0)}` terceiros)",
                f"- **Último Colaborador Infectado:** `{dsi.get('last_employee_compromised') or 'N/A'}` • **Senhas Fracas:** `{dsi.get('weak_employee_passwords_pct') if dsi.get('weak_employee_passwords_pct') is not None else 'N/A'}%`",
                f"- **Prova JSON Oficial:** {dsi.get('raw_api_proof_url')}",
            ])
            if dsi.get("stealer_families"):
                fams = ", ".join(f"{f.get('family')} ({f.get('count')})" for f in dsi["stealer_families"][:8])
                lines.append(f"- **Famílias de Malware:** {fams}")
            portal_urls = (dsi.get("employees_urls") or [])[:8] + (dsi.get("clients_urls") or [])[:5]
            if portal_urls:
                lines.append("- **Portais / URLs de Autenticação Afetados:**")
                for pu in portal_urls[:10]:
                    lines.append(f"  - `{pu.get('url')}` — `{pu.get('occurrence')}` ocorrência(s) ({pu.get('type')})")
            lines.append("")
        if ti.get("sources_audited"):
            lines.append("### Fontes de Vazamento Auditadas")
            for src in ti["sources_audited"]:
                proof_str = f" — [Prova JSON]({src['proof_url']})" if src.get("proof_url") else ""
                lines.append(f"- **{src.get('engine')}**: `{str(src.get('status', '')).upper()}` — {src.get('detail')}{proof_str}")
            lines.append("")

    # Inteligência Corporativa BR
    corp = dossier.get("corporate_intelligence")
    if isinstance(corp, dict) and corp.get("status") == "success":
        lines.extend([
            "## Inteligência Corporativa (CNPJ & QSA)",
            "",
            f"- **Razão Social:** {corp.get('razao_social')} (`{corp.get('formatted_cnpj')}`)",
            f"- **Situação:** {corp.get('situacao_cadastral')} • **Abertura:** {corp.get('data_inicio_atividade')}",
            f"- **Capital Social:** R$ {corp.get('capital_social', 0):,.2f}",
            f"- **CNAE:** {corp.get('cnae_principal')}",
            f"- **Endereço:** {(corp.get('endereco') or {}).get('full_address', '')}",
            "",
        ])
        if corp.get("qsa"):
            lines.append("### Quadro de Sócios (QSA)")
            for s in corp["qsa"]:
                lines.append(f"- **{s.get('nome')}** — {s.get('qualificacao')} ({s.get('documento_mascarado') or 'N/A'})")
            lines.append("")

    # Cripto
    crypto = dossier.get("crypto_intelligence")
    if isinstance(crypto, dict) and crypto.get("status") == "success":
        lines.extend([
            "## Inteligência Blockchain / Cripto",
            "",
            f"- **Rede:** {str(crypto.get('blockchain', '')).upper()}",
            f"- **Endereço:** `{crypto.get('address')}`",
            f"- **Saldo:** {crypto.get('balance')} {crypto.get('unit')}",
            f"- **Transações:** {crypto.get('tx_count')}",
            "",
        ])

    # Forense de Arquivo
    ff = dossier.get("file_forensics")
    if isinstance(ff, dict):
        lines.extend([
            "## Forense de Arquivo / Mídia",
            "",
            f"- **Arquivo:** `{ff.get('filename')}` ({ff.get('size_human')})",
            f"- **Tipo Real (Magic Bytes):** {(ff.get('magic') or {}).get('label')} (`{(ff.get('magic') or {}).get('mime')}`)",
            f"- **Entropia Shannon:** `{ff.get('entropy')}/8.0` • **Risco:** `{ff.get('risk_level')}`",
            f"- **SHA-256:** `{(ff.get('hashes') or {}).get('sha256')}`",
            f"- **MD5:** `{(ff.get('hashes') or {}).get('md5')}`",
            "",
        ])
        if ff.get("warnings"):
            lines.append("### Alertas Forenses")
            for w in ff["warnings"]:
                lines.append(f"- {w}")
            lines.append("")
        iocs = (ff.get("iocs") or {}).get("by_type") or {}
        if iocs:
            lines.append("### IOCs & Entidades Extraídas")
            for cat, vals in iocs.items():
                lines.append(f"- **{cat} ({len(vals)}):** {', '.join(f'`{v}`' for v in vals[:15])}")
            lines.append("")

    # Pegada Digital
    fp = dossier.get("digital_footprint")
    if isinstance(fp, dict) and fp.get("found"):
        lines.extend([f"## Pegada Digital ({len(fp['found'])} contas confirmadas)", ""])
        for acc in fp["found"]:
            lines.append(f"- **{acc.get('name')}** ({acc.get('category')}): {acc.get('url')}")
        lines.append("")

    # Menções Web
    mentions = dossier.get("web_mentions") or []
    if mentions:
        lines.extend([f"## Menções Web & Dorks ({len(mentions)})", ""])
        for m in mentions[:25]:
            lines.append(f"- [{m.get('title') or m.get('url')}]({m.get('url')}) — {m.get('snippet', '')[:160]}")
        lines.append("")

    # Identidade Digital Profunda (Commits, Keybase, Gravatar, Bluesky)
    id_deep = dossier.get("identity_deep_intelligence")
    if isinstance(id_deep, dict):
        if id_deep.get("commit_emails"):
            lines.extend(["## E-mails Revelados em Commits Públicos (GitHub)", ""])
            for ce in id_deep["commit_emails"]:
                lines.append(f"- `{ce.get('email')}` — **{ce.get('name')}** ({ce.get('source')})")
            lines.append("")
        if id_deep.get("profiles_extracted"):
            lines.extend(["## Perfis Enriquecidos (Bio, Localização & Métricas)", ""])
            for pr in id_deep["profiles_extracted"]:
                lines.append(f"- **{pr.get('platform')}** (`{pr.get('handle')}`): {pr.get('display_name') or ''} — {pr.get('bio') or ''} ({pr.get('profile_url')})")
            lines.append("")

    # OSINT Brasil — Diários Oficiais (Querido Diário) & Sanções
    br_pub = dossier.get("brazil_public_intelligence")
    if isinstance(br_pub, dict) and br_pub.get("official_gazettes"):
        lines.extend([f"## Diários Oficiais Municipais — Querido Diário ({len(br_pub['official_gazettes'])})", ""])
        for gz in br_pub["official_gazettes"]:
            lines.append(f"- **{gz.get('territory_name')}/{gz.get('state_code')}** ({gz.get('date')}): {gz.get('excerpt', '')[:200]} — {gz.get('url')}")
        lines.append("")

    # Agregador de Notícias, Wikidata & Comunidades
    web_agg = dossier.get("web_aggregation")
    if isinstance(web_agg, dict):
        kg = web_agg.get("knowledge_graph")
        if isinstance(kg, dict) and kg.get("wikidata_id"):
            lines.extend([
                f"## Knowledge Graph Wikidata ({kg.get('wikidata_id')})",
                "",
                f"- **{kg.get('label')}** — {kg.get('description')}",
                f"- {kg.get('extract')}",
                "",
            ])
        if web_agg.get("news_articles"):
            lines.extend([f"## Notícias Indexadas (Google News & GDELT — {len(web_agg['news_articles'])})", ""])
            for na in web_agg["news_articles"][:12]:
                lines.append(f"- **{na.get('publisher')}** ({na.get('published_at')}): {na.get('title')} — {na.get('url')}")
            lines.append("")

    return "\n".join(lines)


def render_html_dossier(
    dossier: dict[str, Any],
    ai_assessment: Optional[dict[str, Any]] = None,
    analyst_notes: str = "",
) -> str:
    """Gera relatório HTML autônomo estilizado (pronto para abrir ou Imprimir -> PDF)."""
    md_text = render_markdown_dossier(dossier, ai_assessment=ai_assessment, analyst_notes=analyst_notes)
    target = _esc(dossier.get("target") or dossier.get("query") or "Alvo")
    etype = _esc(dossier.get("entity_label") or dossier.get("entity_type") or "OSINT")
    sha = _esc(dossier.get("sha256_hash") or "N/A")
    now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M:%S UTC")
    graph = dossier.get("entity_graph") or {}
    total_nodes = _esc(graph.get("total_nodes", 0)) if isinstance(graph, dict) else "0"
    total_edges = _esc(graph.get("total_edges", 0)) if isinstance(graph, dict) else "0"
    tlp = _esc(((ai_assessment or {}).get("assessment") or {}).get("tlp_classification") or "TLP:AMBER")

    # Converte seções simples do Markdown em blocos HTML seguros
    html_blocks: list[str] = []
    in_list = False
    for raw_line in md_text.splitlines():
        line = raw_line.strip()
        if not line:
            if in_list:
                html_blocks.append("</ul>")
                in_list = False
            continue
        if line.startswith("# "):
            continue  # Cabeçalho já renderizado no banner
        if line.startswith("## "):
            if in_list:
                html_blocks.append("</ul>")
                in_list = False
            html_blocks.append(f"<h2>{_esc(line[3:])}</h2>")
        elif line.startswith("### "):
            if in_list:
                html_blocks.append("</ul>")
                in_list = False
            html_blocks.append(f"<h3>{_esc(line[4:])}</h3>")
        elif line.startswith("- "):
            if not in_list:
                html_blocks.append("<ul>")
                in_list = True
            html_blocks.append(f"<li>{_esc(line[2:])}</li>")
        else:
            if in_list:
                html_blocks.append("</ul>")
                in_list = False
            html_blocks.append(f"<p>{_esc(line)}</p>")
    if in_list:
        html_blocks.append("</ul>")

    body_html = "\n".join(html_blocks)
    return f"""<!DOCTYPE html>
<html lang="pt-BR">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
<title>Dossiê Argos OSINT — {target}</title>
<style>
  body {{ font-family: 'Segoe UI', Inter, system-ui, sans-serif; background: #0b1120; color: #e2e8f0; margin: 0; padding: 32px; line-height: 1.6; }}
  .sheet {{ max-width: 960px; margin: 0 auto; background: #0f172a; border: 1px solid #1e293b; border-radius: 14px; padding: 32px 38px; }}
  .banner {{ border-bottom: 2px solid #3b82f6; padding-bottom: 18px; margin-bottom: 24px; display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; flex-wrap: wrap; }}
  .eyebrow {{ font-size: 11px; text-transform: uppercase; letter-spacing: 0.1em; color: #38bdf8; font-weight: 700; }}
  h1 {{ margin: 6px 0 4px 0; font-size: 24px; color: #ffffff; }}
  .tlp {{ background: rgba(245, 158, 11, 0.18); border: 1px solid #f59e0b; color: #fde68a; font-weight: 800; font-size: 12px; padding: 4px 10px; border-radius: 6px; }}
  .custody {{ background: #1e293b; border-left: 4px solid #10b981; padding: 12px 16px; border-radius: 8px; font-size: 12px; margin-bottom: 22px; }}
  .custody code {{ color: #34d399; word-break: break-all; }}
  h2 {{ font-size: 16px; color: #60a5fa; border-bottom: 1px solid #1e293b; padding-bottom: 6px; margin-top: 26px; }}
  h3 {{ font-size: 14px; color: #cbd5e1; margin-top: 16px; }}
  ul {{ padding-left: 20px; }}
  li {{ margin-bottom: 5px; font-size: 13.5px; color: #cbd5e1; }}
  p {{ font-size: 13.5px; color: #cbd5e1; }}
  .footer {{ margin-top: 32px; padding-top: 14px; border-top: 1px solid #1e293b; font-size: 11px; color: #64748b; display: flex; justify-content: space-between; }}
  @media print {{
    body {{ background: #ffffff; color: #0f172a; padding: 0; }}
    .sheet {{ background: #ffffff; border: none; padding: 12px; }}
    h1, h2, h3, li, p {{ color: #0f172a; }}
    .custody {{ background: #f1f5f9; color: #0f172a; }}
    .custody code {{ color: #047857; }}
  }}
</style>
</head>
<body>
  <div class="sheet">
    <div class="banner">
      <div>
        <div class="eyebrow">Argos OSINT Suite • Dossiê Forense de Inteligência</div>
        <h1>{target}</h1>
        <div style="font-size:13px;color:#94a3b8;">Entidade: {etype} • Grafo: {total_nodes} nós / {total_edges} vínculos</div>
      </div>
      <div class="tlp">{tlp}</div>
    </div>
    <div class="custody">
      <strong>Cadeia de Custódia Forense (SHA-256):</strong> <code>{sha}</code><br/>
      <strong>Timestamp UTC:</strong> {now_iso}
    </div>
    {body_html}
    <div class="footer">
      <span>Argos OSINT Open-Source Intelligence Platform</span>
      <span>Emitido em {now_iso}</span>
    </div>
  </div>
</body>
</html>"""
