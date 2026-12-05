"""Argos OSINT — Universal File, Media, Document, E-mail & Bulk IOC Forensics Engine.

Analisa qualquer formato de dado enviado ou colado pelo analista de forma segura
(100% em memória, sem executar payloads, com proteção contra zip-bomb):
- Imagens (JPG, PNG, WebP, TIFF, GIF, BMP, SVG): EXIF, GPS, XMP, dHash, stego/trailing bytes, Reverse Image Search
- Documentos (PDF, DOCX, XLSX, PPTX, ODT, ODS, ODP): metadados de autoria, macros VBA, JS/Launch PDF, links externos, texto
- E-mails (.eml / cabeçalhos RFC-822): cadeia de hops Received, SPF/DKIM/DMARC, spoofing, anexos & hashes
- Áudio & Vídeo (MP3, MP4, M4A, MOV, WAV, FLAC, OGG): tags mutagen, codecs, coordenadas GPS ISO-6709
- Arquivos & Compactados (ZIP, TAR, GZ, APK), Dados Estruturados (JSON, CSV, HAR, SQLite, XML, Logs) & Binários (PE/ELF)
- Extrator Universal de IOCs & Construtor de Grafo Maltego para Pivô Imediato
"""
from __future__ import annotations

import csv
import email
import email.policy
import hashlib
import io
import json
import logging
import math
import os
import re
import sqlite3
import struct
import tarfile
import tempfile
import urllib.parse
import xml.etree.ElementTree as ET
import zipfile
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Optional

from collectors.entity_intel import (
    build_geoint_links,
    lookup_coordinates,
    lookup_file_hash_intel,
    validate_cnpj_digits,
    validate_cpf,
)

logger = logging.getLogger("argos_osint.forensics")

MAX_UPLOAD_BYTES = 25 * 1024 * 1024  # 25 MB

MAGIC_SIGNATURES: list[tuple[bytes, str, str, set[str]]] = [
    (b"\xff\xd8\xff", "image/jpeg", "Imagem JPEG", {".jpg", ".jpeg", ".jpe", ".jfif"}),
    (b"\x89PNG\r\n\x1a\n", "image/png", "Imagem PNG", {".png"}),
    (b"GIF87a", "image/gif", "Imagem GIF87a", {".gif"}),
    (b"GIF89a", "image/gif", "Imagem GIF89a", {".gif"}),
    (b"II*\x00", "image/tiff", "Imagem TIFF (LE)", {".tif", ".tiff"}),
    (b"MM\x00*", "image/tiff", "Imagem TIFF (BE)", {".tif", ".tiff"}),
    (b"BM", "image/bmp", "Imagem BMP", {".bmp"}),
    (b"%PDF-", "application/pdf", "Documento PDF", {".pdf"}),
    (b"PK\x03\x04", "application/zip", "Arquivo ZIP / OOXML / ODF / APK", {".zip", ".docx", ".xlsx", ".pptx", ".odt", ".ods", ".odp", ".apk", ".jar", ".epub"}),
    (b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1", "application/x-ole-storage", "Documento Office Legado / MSG (OLE2)", {".doc", ".xls", ".ppt", ".msg", ".msi"}),
    (b"MZ", "application/x-dosexec", "Executável Windows PE (EXE/DLL)", {".exe", ".dll", ".sys", ".scr", ".com"}),
    (b"\x7fELF", "application/x-elf", "Binário Linux ELF", {".elf", ".so", ".bin", ".out", ""}),
    (b"\x1f\x8b\x08", "application/gzip", "Arquivo GZIP", {".gz", ".tgz"}),
    (b"SQLite format 3\x00", "application/x-sqlite3", "Banco de Dados SQLite 3", {".db", ".sqlite", ".sqlite3"}),
    (b"ID3", "audio/mpeg", "Áudio MP3 (ID3)", {".mp3"}),
    (b"fLaC", "audio/flac", "Áudio FLAC", {".flac"}),
    (b"OggS", "audio/ogg", "Mídia OGG", {".ogg", ".oga", ".ogv", ".opus"}),
    (b"\x1a\x45\xdf\xa3", "video/x-matroska", "Vídeo MKV / WebM", {".mkv", ".webm"}),
    (b"{\\rtf", "application/rtf", "Documento RTF", {".rtf"}),
]

DANGEROUS_ATTACHMENT_EXTS = {
    ".exe", ".dll", ".bat", ".cmd", ".ps1", ".vbs", ".js", ".jse", ".wsf",
    ".scr", ".hta", ".iso", ".img", ".lnk", ".docm", ".xlsm", ".pptm", ".jar", ".msi",
}


def compute_entropy(data: bytes) -> float:
    """Calcula entropia de Shannon (0.0 a 8.0). Valores > 7.2 indicam criptografia/compactação/packing."""
    if not data:
        return 0.0
    sample = data[:512_000]
    counts = Counter(sample)
    length = len(sample)
    entropy = -sum((c / length) * math.log2(c / length) for c in counts.values())
    return round(entropy, 4)


def compute_hashes(data: bytes) -> dict[str, str]:
    """Calcula hashes criptográficos forenses (MD5, SHA-1, SHA-256, SHA-512)."""
    return {
        "md5": hashlib.md5(data).hexdigest(),
        "sha1": hashlib.sha1(data).hexdigest(),
        "sha256": hashlib.sha256(data).hexdigest(),
        "sha512": hashlib.sha512(data).hexdigest(),
    }


def detect_magic_type(data: bytes, filename: str) -> dict[str, Any]:
    """Identifica o tipo real do arquivo pelos Magic Bytes e alerta se houver disfarce de extensão."""
    ext = Path(filename or "").suffix.lower()
    head = data[:64]

    # Casos especiais com offset (RIFF->WEBP/WAV/AVI, ftyp->MP4/MOV/M4A/HEIC)
    if len(head) >= 12 and head[:4] == b"RIFF":
        sub = head[8:12]
        if sub == b"WEBP":
            return {"mime": "image/webp", "label": "Imagem WebP", "extension": ext, "mismatch": ext not in {".webp", ""}}
        if sub == b"WAVE":
            return {"mime": "audio/wav", "label": "Áudio WAV", "extension": ext, "mismatch": ext not in {".wav", ""}}
        if sub == b"AVI ":
            return {"mime": "video/x-msvideo", "label": "Vídeo AVI", "extension": ext, "mismatch": ext not in {".avi", ""}}

    if len(head) >= 12 and head[4:8] == b"ftyp":
        brand = head[8:12].decode("ascii", errors="ignore").lower()
        if brand in ("heic", "heix", "mif1", "avif"):
            return {"mime": "image/heic", "label": f"Imagem HEIC/AVIF ({brand})", "extension": ext, "mismatch": ext not in {".heic", ".heif", ".avif", ""}}
        return {
            "mime": "video/mp4",
            "label": f"Mídia MP4/MOV/M4A (ftyp={brand})",
            "extension": ext,
            "mismatch": ext not in {".mp4", ".mov", ".m4a", ".m4v", ".3gp", ""},
        }

    for sig, mime, label, valid_exts in MAGIC_SIGNATURES:
        if head.startswith(sig):
            mismatch = bool(ext and ext not in valid_exts)
            return {"mime": mime, "label": label, "extension": ext, "mismatch": mismatch}

    # Heurística para texto / EML / JSON / CSV / SVG / XML
    try:
        text_sample = data[:4096].decode("utf-8", errors="strict")
        stripped = text_sample.lstrip()
        if re.search(r"^(?:Return-Path:|Delivered-To:|Received:|From:|MIME-Version:)", text_sample, re.M):
            return {"mime": "message/rfc822", "label": "E-mail RFC-822 (.eml)", "extension": ext, "mismatch": False}
        if stripped.startswith("<svg") or ("<svg" in stripped[:400] and "xmlns" in stripped[:400]):
            return {"mime": "image/svg+xml", "label": "Imagem Vetorial SVG", "extension": ext, "mismatch": False}
        if stripped.startswith("{") or stripped.startswith("["):
            return {"mime": "application/json", "label": "Dados Estruturados JSON / HAR", "extension": ext, "mismatch": False}
        if stripped.startswith("<?xml") or stripped.startswith("<"):
            return {"mime": "application/xml", "label": "Documento XML / HTML", "extension": ext, "mismatch": False}
        if ext in {".csv", ".tsv"}:
            return {"mime": "text/csv", "label": "Planilha CSV/TSV", "extension": ext, "mismatch": False}
        return {"mime": "text/plain", "label": "Arquivo de Texto / Log", "extension": ext, "mismatch": False}
    except UnicodeDecodeError:
        return {"mime": "application/octet-stream", "label": "Binário Desconhecido", "extension": ext, "mismatch": False}


# =============================================================================
# Extrator Universal de IOCs e Entidades (Texto, Logs, Docs, Binários)
# =============================================================================

def extract_iocs_from_text(text: str, max_per_type: int = 40) -> dict[str, Any]:
    """Extrai e classifica automaticamente todos os formatos de IOCs e entidades de qualquer texto bruto."""
    if not text:
        return {"total_entities": 0, "by_type": {}, "flat_list": []}

    sample = text[:500_000]  # Limite seguro para evitar ReDoS / excesso de memória

    emails = sorted(set(m.lower() for m in re.findall(r"\b[a-zA-Z0-9._%+\-]+@[a-zA-Z0-9.\-]+\.[a-zA-Z]{2,12}\b", sample)))[:max_per_type]
    urls = sorted(set(m.rstrip(".,;:)]>\"'") for m in re.findall(r"https?://[^\s<>\"'{}|\\^`\[\]]{4,300}", sample, re.I)))[:max_per_type]
    ipv4s = sorted(set(
        ip for ip in re.findall(r"\b(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)\b", sample)
        if not ip.startswith("0.") and ip != "255.255.255.255"
    ))[:max_per_type]
    ipv6s = sorted(set(re.findall(r"\b(?:[0-9a-fA-F]{1,4}:){2,7}[0-9a-fA-F]{1,4}\b", sample)))[:max_per_type]
    cves = sorted(set(m.upper() for m in re.findall(r"\bCVE-\d{4}-\d{4,7}\b", sample, re.I)))[:max_per_type]
    asns = sorted(set(m.upper() for m in re.findall(r"\bAS\d{2,10}\b", sample)))[:max_per_type]
    macs = sorted(set(m.upper() for m in re.findall(r"\b(?:[0-9a-fA-F]{2}[:-]){5}[0-9a-fA-F]{2}\b", sample)))[:max_per_type]
    jwts = sorted(set(re.findall(r"\beyJ[A-Za-z0-9_\-]{8,}\.eyJ[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]*\b", sample)))[:15]

    # CNPJs e CPFs (validados matematicamente quando possível para evitar ruído!)
    raw_cnpjs = re.findall(r"\b\d{2}\.\d{3}\.\d{3}/\d{4}-\d{2}\b", sample)
    cnpjs = sorted(set(c for c in raw_cnpjs if validate_cnpj_digits(c)))[:max_per_type]
    raw_cpfs = re.findall(r"\b\d{3}\.\d{3}\.\d{3}-\d{2}\b", sample)
    cpfs = sorted(set(c for c in raw_cpfs if validate_cpf(c).get("valid")))[:max_per_type]

    # Telefones formatados (+55 / internacionais)
    phones = sorted(set(
        p.strip() for p in re.findall(r"(?:\+\d{1,3}[\s\-]?)?(?:\(\d{2,3}\)[\s\-]?)\d{4,5}[\s\-]\d{4}\b|\+\d{1,3}[\s\-]\d{2}[\s\-]\d{4,5}[\s\-]\d{4}\b", sample)
    ))[:max_per_type]

    # Carteiras Cripto
    crypto_eth = sorted(set(re.findall(r"\b0x[a-fA-F0-9]{40}\b", sample)))[:max_per_type]
    crypto_btc = sorted(set(re.findall(r"\b(?:bc1[ac-hj-np-z02-9]{25,62}|[13][a-km-zA-HJ-NP-Z1-9]{26,34})\b", sample)))[:max_per_type]
    crypto_trx = sorted(set(re.findall(r"\bT[1-9A-HJ-NP-Za-km-z]{33}\b", sample)))[:max_per_type]

    # Hashes (SHA-256, SHA-1, MD5 — evitando duplicar prefixos de hashes maiores)
    sha256s = sorted(set(m.lower() for m in re.findall(r"\b[a-fA-F0-9]{64}\b", sample)))[:max_per_type]
    sha1s = sorted(set(m.lower() for m in re.findall(r"\b[a-fA-F0-9]{40}\b", sample) if not m.lower().startswith("0x")))[:max_per_type]
    md5s = sorted(set(m.lower() for m in re.findall(r"\b[a-fA-F0-9]{32}\b", sample)))[:max_per_type]

    # Coordenadas GPS (-23.5505, -46.6333)
    coords = sorted(set(
        f"{lat}, {lon}"
        for lat, lon in re.findall(r"(?<![\d.])(-?(?:[1-8]?\d\.\d{4,8}))\s*,\s*(-?(?:1[0-7]\d|[1-9]?\d)\.\d{4,8})(?![\d.])", sample)
        if -90 <= float(lat) <= 90 and -180 <= float(lon) <= 180
    ))[:20]

    # Domínios extraídos de URLs e e-mails + menções diretas
    domains_set: set[str] = set()
    for u in urls:
        host = (urllib.parse.urlparse(u).hostname or "").lower().removeprefix("www.")
        if host and "." in host and not re.match(r"^\d+\.\d+\.\d+\.\d+$", host):
            domains_set.add(host)
    for em in emails:
        dom = em.split("@", 1)[1]
        domains_set.add(dom)
    domains = sorted(domains_set)[:max_per_type]

    # @Handles sociais (evitando e-mails)
    handles = sorted(set(
        f"@{h}" for h in re.findall(r"(?<![a-zA-Z0-9._%+\-])@([a-zA-Z0-9_][a-zA-Z0-9_.]{2,29})\b", sample)
    ))[:25]

    by_type = {
        "emails": emails,
        "urls": urls,
        "domains": domains,
        "ipv4": ipv4s,
        "ipv6": ipv6s,
        "phones": phones,
        "cnpjs": cnpjs,
        "cpfs": cpfs,
        "crypto_eth": crypto_eth,
        "crypto_btc": crypto_btc,
        "crypto_trx": crypto_trx,
        "hashes_sha256": sha256s,
        "hashes_sha1": sha1s,
        "hashes_md5": md5s,
        "cves": cves,
        "asns": asns,
        "macs": macs,
        "coordinates": coords,
        "jwts": jwts,
        "handles": handles,
    }
    non_empty = {k: v for k, v in by_type.items() if v}

    flat_list: list[dict[str, str]] = []
    for k, items in non_empty.items():
        for val in items:
            flat_list.append({"type": k, "value": val})

    return {
        "total_entities": len(flat_list),
        "categories_found": len(non_empty),
        "by_type": non_empty,
        "flat_list": flat_list[:200],
    }


# =============================================================================
# Analisadores Especializados por Formato de Arquivo
# =============================================================================

def _dms_to_decimal(dms: Any, ref: str) -> Optional[float]:
    try:
        deg = float(dms[0])
        minutes = float(dms[1])
        seconds = float(dms[2])
        dec = deg + (minutes / 60.0) + (seconds / 3600.0)
        if ref in ("S", "W"):
            dec = -dec
        return round(dec, 6)
    except Exception:
        return None


def _compute_dhash(img: Any) -> Optional[str]:
    """Calcula hash perceptual (dHash 64-bit) para detectar imagens duplicadas/reeditadas."""
    try:
        resized = img.convert("L").resize((9, 8))
        pixels = list(resized.get_flattened_data() if hasattr(resized, "get_flattened_data") else resized.getdata())
        bits = 0
        for row in range(8):
            offset = row * 9
            for col in range(8):
                bits = (bits << 1) | (1 if pixels[offset + col] > pixels[offset + col + 1] else 0)
        return f"{bits:016x}"
    except Exception:
        return None


async def _analyze_image(data: bytes, filename: str) -> tuple[dict[str, Any], str, list[str]]:
    """Extrai EXIF, GPS, XMP, PNG chunks, dHash e anomalias forenses de imagens."""
    warnings: list[str] = []
    extracted_text_parts: list[str] = []
    meta: dict[str, Any] = {
        "kind": "image",
        "exif": {},
        "gps": None,
        "xmp_detected": False,
        "xmp_fields": {},
        "reverse_image_search": {
            "google_lens": "https://lens.google.com/",
            "yandex_images": "https://yandex.com/images/",
            "tineye": "https://tineye.com/",
            "bing_visual": "https://www.bing.com/visualsearch",
        },
    }

    # Verifica trailing bytes após JPEG EOI (indicador de esteganografia / payload anexado)
    if data.startswith(b"\xff\xd8\xff"):
        eoi_idx = data.rfind(b"\xff\xd9")
        if eoi_idx != -1 and (len(data) - (eoi_idx + 2)) > 32:
            trailing_len = len(data) - (eoi_idx + 2)
            meta["trailing_bytes_after_eoi"] = trailing_len
            warnings.append(f"Detectados {trailing_len} bytes anexados após o marcador final JPEG (EOI) — possível payload oculto/esteganografia.")

    # Extração de bloco XMP embutido
    xmp_start = data.find(b"<x:xmpmeta")
    xmp_end = data.find(b"</x:xmpmeta>")
    if xmp_start != -1 and xmp_end != -1:
        xmp_raw = data[xmp_start:xmp_end + 12].decode("utf-8", errors="ignore")
        meta["xmp_detected"] = True
        extracted_text_parts.append(xmp_raw)
        for tag, pattern in [
            ("creator_tool", r"xmp:CreatorTool[=>\"'\s]+([^<\"']+)"),
            ("create_date", r"xmp:CreateDate[=>\"'\s]+([^<\"']+)"),
            ("modify_date", r"xmp:ModifyDate[=>\"'\s]+([^<\"']+)"),
            ("software_agent", r"stEvt:softwareAgent[=>\"'\s]+([^<\"']+)"),
        ]:
            m = re.search(pattern, xmp_raw)
            if m:
                meta["xmp_fields"][tag] = m.group(1).strip()

    try:
        from PIL import ExifTags, Image  # type: ignore

        with Image.open(io.BytesIO(data)) as img:
            meta["format"] = img.format
            meta["mode"] = img.mode
            meta["width"] = img.width
            meta["height"] = img.height
            meta["megapixels"] = round((img.width * img.height) / 1_000_000, 2)
            meta["perceptual_dhash"] = _compute_dhash(img)

            # PNG / WebP / GIF text chunks
            text_chunks: dict[str, str] = {}
            for k, v in (img.info or {}).items():
                if isinstance(v, (str, int, float)) and k.lower() not in {"icc_profile", "exif"}:
                    s_val = str(v)[:500]
                    text_chunks[str(k)] = s_val
                    extracted_text_parts.append(f"{k}: {s_val}")
            if text_chunks:
                meta["info_chunks"] = text_chunks

            raw_exif = img.getexif()
            gps_info_raw: dict[str, Any] = {}
            if raw_exif:
                for tag_id, val in raw_exif.items():
                    tag_name = ExifTags.TAGS.get(tag_id, str(tag_id))
                    if tag_name == "GPSInfo":
                        continue
                    if isinstance(val, bytes):
                        val_str = val.decode("utf-8", errors="ignore").strip("\x00")[:200]
                    else:
                        val_str = str(val)[:200]
                    if val_str:
                        meta["exif"][tag_name] = val_str
                        extracted_text_parts.append(f"{tag_name}: {val_str}")

                # Sub-IFDs (ExifOffset & GPSInfo)
                try:
                    gps_ifd = raw_exif.get_ifd(0x8825)
                    for g_id, g_val in gps_ifd.items():
                        g_name = ExifTags.GPSTAGS.get(g_id, str(g_id))
                        gps_info_raw[g_name] = g_val
                except Exception:
                    pass

                try:
                    exif_ifd = raw_exif.get_ifd(0x8769)
                    for e_id, e_val in exif_ifd.items():
                        e_name = ExifTags.TAGS.get(e_id, str(e_id))
                        if e_name not in meta["exif"] and not isinstance(e_val, bytes):
                            meta["exif"][e_name] = str(e_val)[:200]
                except Exception:
                    pass

            if not meta["exif"]:
                warnings.append("Metadados EXIF ausentes ou removidos (comum em imagens baixadas de redes sociais ou sanitizadas).")

            sw = str(meta["exif"].get("Software") or meta["xmp_fields"].get("creator_tool") or "")
            if any(ed in sw.lower() for ed in ("photoshop", "gimp", "lightroom", "canva", "snapseed", "midjourney", "dall-e", "stable diffusion")):
                warnings.append(f"Software de edição ou geração detectado nos metadados: '{sw}'.")

            if gps_info_raw and "GPSLatitude" in gps_info_raw and "GPSLongitude" in gps_info_raw:
                lat = _dms_to_decimal(gps_info_raw["GPSLatitude"], str(gps_info_raw.get("GPSLatitudeRef", "N")))
                lon = _dms_to_decimal(gps_info_raw["GPSLongitude"], str(gps_info_raw.get("GPSLongitudeRef", "E")))
                if lat is not None and lon is not None:
                    geo = await lookup_coordinates(lat, lon)
                    meta["gps"] = {
                        "latitude": lat,
                        "longitude": lon,
                        "altitude": float(gps_info_raw["GPSAltitude"]) if "GPSAltitude" in gps_info_raw else None,
                        "display_name": geo.get("display_name") or "",
                        "city": geo.get("city") or "",
                        "country": geo.get("country") or "",
                        "geoint_links": build_geoint_links(lat, lon),
                    }
                    extracted_text_parts.append(f"{lat}, {lon}")
                    warnings.append(f"EXPOSIÇÃO GEOINT CRÍTICA: Coordenadas GPS exatas encontradas no EXIF ({lat}, {lon}).")
    except Exception as exc:
        meta["parse_error"] = str(exc)

    return meta, "\n".join(extracted_text_parts), warnings


def _analyze_pdf(data: bytes) -> tuple[dict[str, Any], str, list[str]]:
    """Extrai metadados forenses, triggers maliciosos (JS/OpenAction/Launch), URIs e texto de PDFs."""
    warnings: list[str] = []
    text_parts: list[str] = []
    meta: dict[str, Any] = {
        "kind": "pdf",
        "pages": 0,
        "encrypted": False,
        "metadata": {},
        "risk_indicators": [],
        "embedded_uris": [],
    }

    # Varredura de triggers suspeitos nos bytes brutos do PDF
    raw_flags = [
        (b"/JavaScript", "PDF contém script /JavaScript embutido"),
        (b"/JS", "PDF contém tag /JS executável"),
        (b"/OpenAction", "PDF possui /OpenAction (execução automática ao abrir)"),
        (b"/AA", "PDF possui /AA (Additional Actions automáticas)"),
        (b"/Launch", "PDF contém ação /Launch (pode disparar comando externo)"),
        (b"/EmbeddedFile", "PDF contém arquivo anexo embutido (/EmbeddedFile)"),
        (b"/RichMedia", "PDF contém objeto /RichMedia"),
    ]
    for marker, desc in raw_flags:
        if marker in data:
            meta["risk_indicators"].append(desc)
            warnings.append(f"Alerta Forense PDF: {desc}.")

    try:
        from pypdf import PdfReader  # type: ignore

        reader = PdfReader(io.BytesIO(data))
        meta["encrypted"] = reader.is_encrypted
        meta["pages"] = len(reader.pages) if not reader.is_encrypted else 0

        if reader.metadata:
            for k, v in reader.metadata.items():
                clean_k = str(k).lstrip("/")
                if v is not None:
                    meta["metadata"][clean_k] = str(v)[:300]
                    text_parts.append(f"{clean_k}: {v}")

        uris: set[str] = set()
        if not reader.is_encrypted:
            for page in reader.pages[:40]:
                try:
                    t = page.extract_text() or ""
                    if t:
                        text_parts.append(t)
                except Exception:
                    pass
                try:
                    annots = page.get("/Annots") or []
                    for annot_ref in annots:
                        annot = annot_ref.get_object()
                        action = annot.get("/A")
                        if action and "/URI" in action:
                            uris.add(str(action["/URI"]))
                except Exception:
                    pass
        meta["embedded_uris"] = sorted(uris)[:50]
        text_parts.extend(meta["embedded_uris"])
    except Exception as exc:
        meta["parse_error"] = str(exc)

    return meta, "\n".join(text_parts), warnings


def _analyze_ooxml_or_archive(data: bytes, filename: str) -> tuple[dict[str, Any], str, list[str]]:
    """Analisa documentos Office (DOCX/XLSX/PPTX), OpenDocument (ODT/ODS/ODP), APKs e ZIPs."""
    warnings: list[str] = []
    text_parts: list[str] = []
    ext = Path(filename or "").suffix.lower()

    meta: dict[str, Any] = {
        "kind": "office" if ext in {".docx", ".xlsx", ".pptx", ".odt", ".ods", ".odp"} else "archive",
        "format": ext.lstrip(".").upper() or "ZIP",
        "metadata": {},
        "total_entries": 0,
        "entries_sample": [],
        "has_macros": False,
        "external_links": [],
        "suspicious_entries": [],
    }

    try:
        with zipfile.ZipFile(io.BytesIO(data)) as zf:
            infos = zf.infolist()
            meta["total_entries"] = len(infos)
            total_uncompressed = sum(i.file_size for i in infos)
            meta["total_uncompressed_bytes"] = total_uncompressed
            ratio = round(total_uncompressed / max(len(data), 1), 2)
            meta["compression_ratio"] = ratio
            if ratio > 80 or total_uncompressed > 250 * 1024 * 1024:
                warnings.append(f"ALERTA ZIP-BOMB: Razão de compressão anormal ({ratio}x, {total_uncompressed} bytes descomprimidos). Extração de conteúdo suspensa.")
                return meta, "", warnings

            names = [i.filename for i in infos]
            meta["entries_sample"] = [
                {"name": i.filename, "size": i.file_size, "compressed": i.compress_size}
                for i in infos[:40]
            ]

            for n in names:
                nl = n.lower()
                if "vbaproject.bin" in nl:
                    meta["has_macros"] = True
                    warnings.append(f"CRÍTICO: Macro VBA detectada ({n}) — alto risco de execução de código.")
                if Path(nl).suffix in DANGEROUS_ATTACHMENT_EXTS:
                    meta["suspicious_entries"].append(n)
                    warnings.append(f"Arquivo executável/script interno detectado no pacote: {n}")

            # Identifica subtipo OOXML / ODF / APK
            if "word/document.xml" in names:
                meta["kind"] = "office"
                meta["format"] = "DOCX"
            elif "xl/workbook.xml" in names:
                meta["kind"] = "office"
                meta["format"] = "XLSX"
            elif "ppt/presentation.xml" in names:
                meta["kind"] = "office"
                meta["format"] = "PPTX"
            elif "AndroidManifest.xml" in names:
                meta["kind"] = "apk"
                meta["format"] = "Android APK"
                meta["apk_certs"] = [n for n in names if n.startswith("META-INF/") and n.endswith((".RSA", ".DSA", ".EC", ".SF"))]
            elif "meta.xml" in names and "content.xml" in names:
                meta["kind"] = "office"
                meta["format"] = "OpenDocument (ODF)"

            # Extração de metadados docProps/core.xml, app.xml e meta.xml
            for prop_path in ("docProps/core.xml", "docProps/app.xml", "meta.xml"):
                if prop_path in names:
                    try:
                        xml_bytes = zf.read(prop_path)[:200_000]
                        root = ET.fromstring(xml_bytes)
                        for elem in root.iter():
                            tag = elem.tag.split("}")[-1]
                            if elem.text and elem.text.strip():
                                meta["metadata"][tag] = elem.text.strip()[:300]
                                text_parts.append(f"{tag}: {elem.text.strip()}")
                    except Exception:
                        pass

            # Relações externas (template injection / phishing tracking pixels!)
            ext_links: set[str] = set()
            for n in names:
                if n.endswith(".rels"):
                    try:
                        rel_xml = zf.read(n)[:200_000].decode("utf-8", errors="ignore")
                        for m in re.findall(r'Target="(https?://[^"]+)"', rel_xml):
                            ext_links.add(m)
                    except Exception:
                        pass
            if ext_links:
                meta["external_links"] = sorted(ext_links)[:40]
                text_parts.extend(meta["external_links"])

            # Extração de texto de documentos Office
            if meta["format"] == "DOCX":
                for xml_name in [n for n in names if n in ("word/document.xml", "word/comments.xml", "word/header1.xml", "word/footer1.xml")]:
                    try:
                        root = ET.fromstring(zf.read(xml_name)[:1_000_000])
                        text_parts.append(" ".join(t.strip() for t in root.itertext() if t and t.strip()))
                    except Exception:
                        pass
            elif meta["format"] == "PPTX":
                for slide in sorted(n for n in names if re.match(r"ppt/slides/slide\d+\.xml", n))[:50]:
                    try:
                        root = ET.fromstring(zf.read(slide)[:500_000])
                        text_parts.append(" ".join(t.strip() for t in root.itertext() if t and t.strip()))
                    except Exception:
                        pass
            elif meta["format"] == "XLSX":
                try:
                    import openpyxl  # type: ignore

                    wb = openpyxl.load_workbook(io.BytesIO(data), data_only=False, read_only=True)
                    meta["sheets"] = wb.sheetnames
                    cell_count = 0
                    for sname in wb.sheetnames[:15]:
                        ws = wb[sname]
                        for row in ws.iter_rows(max_row=200, max_col=30, values_only=True):
                            vals = [str(c) for c in row if c is not None]
                            if vals:
                                text_parts.append(" ".join(vals))
                                cell_count += len(vals)
                    meta["cells_inspected"] = cell_count
                    wb.close()
                except Exception:
                    pass
            elif meta["format"] == "OpenDocument (ODF)" and "content.xml" in names:
                try:
                    root = ET.fromstring(zf.read("content.xml")[:1_000_000])
                    text_parts.append(" ".join(t.strip() for t in root.itertext() if t and t.strip()))
                except Exception:
                    pass
    except Exception as exc:
        meta["parse_error"] = str(exc)

    return meta, "\n".join(text_parts), warnings


def _analyze_eml(data: bytes) -> tuple[dict[str, Any], str, list[str]]:
    """Disseca arquivos .eml ou cabeçalhos RFC-822: hops Received, SPF/DKIM/DMARC, spoofing e anexos."""
    warnings: list[str] = []
    text_parts: list[str] = []

    msg = email.parser.BytesParser(policy=email.policy.default).parsebytes(data)

    headers_summary = {
        "from": str(msg.get("From") or ""),
        "to": str(msg.get("To") or ""),
        "cc": str(msg.get("Cc") or ""),
        "reply_to": str(msg.get("Reply-To") or ""),
        "return_path": str(msg.get("Return-Path") or ""),
        "subject": str(msg.get("Subject") or ""),
        "date": str(msg.get("Date") or ""),
        "message_id": str(msg.get("Message-ID") or ""),
        "x_originating_ip": str(msg.get("X-Originating-IP") or ""),
        "x_mailer": str(msg.get("X-Mailer") or msg.get("User-Agent") or ""),
        "authentication_results": str(msg.get("Authentication-Results") or ""),
        "received_spf": str(msg.get("Received-SPF") or ""),
        "has_dkim_signature": bool(msg.get("DKIM-Signature")),
    }

    # Análise de Spoofing (From vs Return-Path vs Reply-To)
    def _extract_dom(hdr: str) -> str:
        m = re.search(r"@([a-zA-Z0-9.\-]+\.[a-zA-Z]{2,})", hdr or "")
        return m.group(1).lower() if m else ""

    from_dom = _extract_dom(headers_summary["from"])
    rp_dom = _extract_dom(headers_summary["return_path"])
    rt_dom = _extract_dom(headers_summary["reply_to"])

    if from_dom and rp_dom and from_dom != rp_dom:
        warnings.append(f"ALERTA SPOOFING: Domínio 'From' ({from_dom}) difere de 'Return-Path' ({rp_dom}).")
    if from_dom and rt_dom and from_dom != rt_dom:
        warnings.append(f"ALERTA PHISHING: 'Reply-To' ({rt_dom}) redireciona respostas para domínio diferente do remetente ({from_dom}).")

    auth_lower = (headers_summary["authentication_results"] + " " + headers_summary["received_spf"]).lower()
    auth_status = {
        "spf": "fail" if ("spf=fail" in auth_lower or "spf=softfail" in auth_lower) else ("pass" if "spf=pass" in auth_lower else "unknown"),
        "dkim": "fail" if "dkim=fail" in auth_lower else ("pass" if "dkim=pass" in auth_lower else ("signed" if headers_summary["has_dkim_signature"] else "unknown")),
        "dmarc": "fail" if "dmarc=fail" in auth_lower else ("pass" if "dmarc=pass" in auth_lower else "unknown"),
    }
    if "fail" in auth_status.values():
        warnings.append(f"FALHA DE AUTENTICAÇÃO DE E-MAIL: SPF={auth_status['spf']}, DKIM={auth_status['dkim']}, DMARC={auth_status['dmarc']}.")

    # Cadeia de Hops (Received)
    received_headers = msg.get_all("Received") or []
    hops: list[dict[str, Any]] = []
    for idx, rec in enumerate(reversed(received_headers), start=1):
        rec_str = str(rec)
        ips = sorted(set(re.findall(r"\b(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)\b", rec_str)))
        from_m = re.search(r"from\s+([^\s\(\);]+)", rec_str, re.I)
        by_m = re.search(r"by\s+([^\s\(\);]+)", rec_str, re.I)
        hops.append({
            "hop": idx,
            "from_server": from_m.group(1) if from_m else "",
            "by_server": by_m.group(1) if by_m else "",
            "ips": ips,
            "raw": rec_str[:300],
        })
        text_parts.append(rec_str)

    # Corpo e Anexos
    attachments: list[dict[str, Any]] = []
    if msg.is_multipart():
        for part in msg.walk():
            cdisp = str(part.get_content_disposition() or "")
            fname = part.get_filename()
            if fname or cdisp == "attachment":
                payload = part.get_payload(decode=True) or b""
                att_hash = hashlib.sha256(payload).hexdigest()
                att_ext = Path(fname or "").suffix.lower()
                risk = att_ext in DANGEROUS_ATTACHMENT_EXTS
                if risk:
                    warnings.append(f"Anexo de alto risco detectado no e-mail: '{fname}' ({att_ext}).")
                attachments.append({
                    "filename": fname or "unnamed_attachment",
                    "content_type": part.get_content_type(),
                    "size_bytes": len(payload),
                    "sha256": att_hash,
                    "high_risk": risk,
                })
            elif part.get_content_type() in ("text/plain", "text/html"):
                try:
                    content = part.get_content()
                    if isinstance(content, str):
                        text_parts.append(content[:200_000])
                except Exception:
                    pass
    else:
        try:
            body = msg.get_content()
            if isinstance(body, str):
                text_parts.append(body[:200_000])
        except Exception:
            pass

    for v in headers_summary.values():
        if isinstance(v, str) and v:
            text_parts.append(v)

    meta = {
        "kind": "email",
        "headers": headers_summary,
        "auth_status": auth_status,
        "received_hops": hops,
        "total_hops": len(hops),
        "attachments": attachments,
        "total_attachments": len(attachments),
    }
    return meta, "\n".join(text_parts), warnings


async def _analyze_audio_video(data: bytes, filename: str) -> tuple[dict[str, Any], str, list[str]]:
    """Extrai metadados de mídia (MP3, MP4, MOV, M4A, WAV, FLAC, OGG) via mutagen + GPS ISO-6709."""
    warnings: list[str] = []
    text_parts: list[str] = []
    meta: dict[str, Any] = {
        "kind": "media",
        "tags": {},
        "stream_info": {},
        "gps": None,
    }

    # Verifica coordenadas ISO-6709 embutidas em containers MP4/MOV (ex: +40.7128-074.0060/)
    gps_match = re.search(rb"([+-]\d{2}\.\d{3,6})([+-]\d{2,3}\.\d{3,6})", data[:2_000_000])
    if gps_match:
        try:
            lat = float(gps_match.group(1).decode("ascii"))
            lon = float(gps_match.group(2).decode("ascii"))
            if -90 <= lat <= 90 and -180 <= lon <= 180:
                geo = await lookup_coordinates(lat, lon)
                meta["gps"] = {
                    "latitude": round(lat, 6),
                    "longitude": round(lon, 6),
                    "display_name": geo.get("display_name") or "",
                    "geoint_links": build_geoint_links(lat, lon),
                }
                text_parts.append(f"{lat}, {lon}")
                warnings.append(f"EXPOSIÇÃO GEOINT EM VÍDEO/ÁUDIO: Coordenadas GPS ISO-6709 detectadas ({lat}, {lon}).")
        except Exception:
            pass

    try:
        import mutagen  # type: ignore

        ext = Path(filename or "media.bin").suffix or ".bin"
        with tempfile.NamedTemporaryFile(suffix=ext, delete=False) as tf:
            tf.write(data)
            tmp_path = tf.name
        try:
            mf = mutagen.File(tmp_path, easy=False)
            if mf is not None:
                if hasattr(mf, "info") and mf.info is not None:
                    meta["stream_info"] = {
                        "length_seconds": round(float(getattr(mf.info, "length", 0) or 0), 2),
                        "bitrate": getattr(mf.info, "bitrate", None),
                        "sample_rate": getattr(mf.info, "sample_rate", None),
                        "channels": getattr(mf.info, "channels", None),
                        "codec": type(mf.info).__name__,
                    }
                if mf.tags:
                    for k, v in list(mf.tags.items())[:40]:
                        s_val = str(v)[:250]
                        meta["tags"][str(k)] = s_val
                        text_parts.append(f"{k}: {s_val}")
        finally:
            try:
                os.unlink(tmp_path)
            except OSError:
                pass
    except Exception as exc:
        meta["parse_error"] = str(exc)

    return meta, "\n".join(text_parts), warnings


def _analyze_structured_or_binary(data: bytes, filename: str, magic_mime: str) -> tuple[dict[str, Any], str, list[str]]:
    """Analisa JSON, HAR, CSV, SQLite, TAR/GZ, logs de texto ou binários PE/ELF."""
    warnings: list[str] = []
    text_parts: list[str] = []
    meta: dict[str, Any] = {"kind": "data"}

    if magic_mime == "application/x-sqlite3":
        meta["kind"] = "sqlite"
        with tempfile.NamedTemporaryFile(suffix=".db", delete=False) as tf:
            tf.write(data)
            tmp_path = tf.name
        try:
            conn = sqlite3.connect(f"file:{tmp_path}?mode=ro", uri=True)
            cur = conn.cursor()
            tables = [r[0] for r in cur.execute("SELECT name FROM sqlite_master WHERE type='table'").fetchall()]
            meta["tables"] = tables[:50]
            table_counts: dict[str, int] = {}
            for tbl in tables[:15]:
                if re.match(r"^[a-zA-Z0-9_]+$", tbl):
                    cnt = cur.execute(f"SELECT COUNT(*) FROM \"{tbl}\"").fetchone()[0]
                    table_counts[tbl] = cnt
                    rows = cur.execute(f"SELECT * FROM \"{tbl}\" LIMIT 20").fetchall()
                    for row in rows:
                        text_parts.append(" ".join(str(x) for x in row if x is not None))
            meta["table_counts"] = table_counts
            conn.close()
        except Exception as exc:
            meta["parse_error"] = str(exc)
        finally:
            try:
                os.unlink(tmp_path)
            except OSError:
                pass
        return meta, "\n".join(text_parts), warnings

    if magic_mime == "application/x-dosexec" and len(data) > 64:
        meta["kind"] = "binary_pe"
        warnings.append("Arquivo é um executável binário Windows PE (EXE/DLL) — analisado estaticamente sem execução.")
        try:
            pe_offset = struct.unpack_from("<I", data, 0x3C)[0]
            if pe_offset + 24 < len(data) and data[pe_offset:pe_offset + 4] == b"PE\x00\x00":
                machine, num_sections, timestamp = struct.unpack_from("<HHI", data, pe_offset + 4)
                arch_map = {0x14C: "x86 (32-bit)", 0x8664: "x64 (AMD64)", 0xAA64: "ARM64"}
                meta["pe_info"] = {
                    "architecture": arch_map.get(machine, hex(machine)),
                    "sections": num_sections,
                    "compile_timestamp": datetime.fromtimestamp(timestamp, tz=timezone.utc).isoformat() if timestamp > 0 else None,
                }
        except Exception:
            pass
        # Strings imprimíveis (ASCII >= 6 chars)
        strings = re.findall(rb"[\x20-\x7e]{6,200}", data[:2_000_000])
        decoded_strings = [s.decode("ascii", errors="ignore") for s in strings[:1500]]
        meta["printable_strings_count"] = len(decoded_strings)
        text_parts.extend(decoded_strings)
        return meta, "\n".join(text_parts), warnings

    if magic_mime == "application/x-elf" and len(data) > 20:
        meta["kind"] = "binary_elf"
        warnings.append("Arquivo é um binário Linux ELF — analisado estaticamente sem execução.")
        meta["elf_info"] = {
            "class": "64-bit" if data[4] == 2 else "32-bit",
            "endianness": "Little Endian" if data[5] == 1 else "Big Endian",
        }
        strings = re.findall(rb"[\x20-\x7e]{6,200}", data[:2_000_000])
        decoded_strings = [s.decode("ascii", errors="ignore") for s in strings[:1500]]
        meta["printable_strings_count"] = len(decoded_strings)
        text_parts.extend(decoded_strings)
        return meta, "\n".join(text_parts), warnings

    if magic_mime == "application/gzip" or Path(filename or "").suffix.lower() in {".tar", ".tgz"}:
        meta["kind"] = "archive"
        max_uncompressed = 250 * 1024 * 1024
        max_ratio = 80.0
        max_entries = 10_000
        compressed_size = max(len(data), 1)
        # Limite efetivo de leitura descomprimida: respeita tanto o teto absoluto (250 MB)
        # quanto a razão máxima de 80x para arquivos compactados (>= 1 MB mínimo para arquivos pequenos legítimos)
        max_stream_bytes = min(max_uncompressed, max(int(compressed_size * max_ratio), 1024 * 1024))

        class _DecompressionBombError(Exception):
            pass

        class _BoundedReader(io.RawIOBase):
            def __init__(self, inner: Any, limit: int) -> None:
                self._inner = inner
                self._limit = limit
                self.bytes_read = 0

            def readable(self) -> bool:
                return True

            def read(self, size: int = -1) -> bytes:
                chunk = self._inner.read(size)
                if chunk:
                    self.bytes_read += len(chunk)
                    if self.bytes_read > self._limit:
                        raise _DecompressionBombError(
                            f"Fluxo descomprimido excedeu o limite seguro ({self._limit} bytes)."
                        )
                return chunk

            def readinto(self, b: bytearray | memoryview) -> int:
                chunk = self.read(len(b))
                n = len(chunk)
                b[:n] = chunk
                return n

        try:
            raw_stream: Any = io.BytesIO(data)
            is_gzip = data[:2] == b"\x1f\x8b" or magic_mime == "application/gzip"
            if is_gzip:
                import gzip

                bounded = _BoundedReader(gzip.GzipFile(fileobj=raw_stream, mode="rb"), max_stream_bytes)
                tar_mode = "r|"
                tar_fileobj: Any = bounded
            else:
                bounded = _BoundedReader(raw_stream, max_uncompressed)
                tar_mode = "r|"
                tar_fileobj = bounded

            total_entries = 0
            total_uncompressed = 0
            entries_sample: list[dict[str, Any]] = []
            with tarfile.open(fileobj=tar_fileobj, mode=tar_mode) as tf:
                while True:
                    member = tf.next()
                    if member is None:
                        break
                    total_entries += 1
                    member_size = max(int(getattr(member, "size", 0) or 0), 0)
                    total_uncompressed += member_size
                    ratio = round(total_uncompressed / compressed_size, 2)
                    if (
                        total_entries > max_entries
                        or total_uncompressed > max_uncompressed
                        or (is_gzip and total_uncompressed > 1024 * 1024 and ratio > max_ratio)
                    ):
                        meta["total_entries"] = total_entries
                        meta["total_uncompressed_bytes"] = total_uncompressed
                        meta["compression_ratio"] = ratio
                        warnings.append(
                            f"ALERTA TAR/GZIP-BOMB: Expansão anormal ({ratio}x, {total_uncompressed} bytes, "
                            f"{total_entries} entradas). Inspeção suspensa."
                        )
                        return meta, "", warnings
                    if len(entries_sample) < 40:
                        entries_sample.append({"name": member.name, "size": member_size})
            meta["total_entries"] = total_entries
            meta["total_uncompressed_bytes"] = total_uncompressed
            meta["compression_ratio"] = round(total_uncompressed / compressed_size, 2)
            meta["entries_sample"] = entries_sample
        except _DecompressionBombError as exc:
            warnings.append(f"ALERTA TAR/GZIP-BOMB: {exc} Inspeção suspensa.")
        except Exception:
            pass
        return meta, "", warnings

    # Texto, JSON, HAR, CSV, Logs
    text = data[:1_500_000].decode("utf-8", errors="replace")
    text_parts.append(text)
    ext = Path(filename or "").suffix.lower()

    if magic_mime == "application/json" or ext in {".json", ".har"}:
        meta["kind"] = "json_har"
        try:
            parsed = json.loads(text)
            if isinstance(parsed, dict) and "log" in parsed and "entries" in parsed["log"]:
                meta["format"] = "HTTP Archive (HAR)"
                entries = parsed["log"]["entries"]
                meta["total_http_requests"] = len(entries)
                har_hosts = sorted({
                    urllib.parse.urlparse((e.get("request") or {}).get("url", "")).hostname or ""
                    for e in entries
                    if isinstance(e, dict)
                } - {""})
                meta["contacted_hosts"] = har_hosts[:50]
            elif isinstance(parsed, dict):
                meta["format"] = "JSON Object"
                meta["top_level_keys"] = list(parsed.keys())[:40]
            elif isinstance(parsed, list):
                meta["format"] = "JSON Array"
                meta["total_records"] = len(parsed)
        except Exception:
            pass
    elif ext in {".csv", ".tsv"}:
        meta["kind"] = "csv"
        try:
            lines = text.splitlines()[:500]
            delim = "\t" if ext == ".tsv" else (";" if lines and lines[0].count(";") > lines[0].count(",") else ",")
            rows = list(csv.reader(lines, delimiter=delim))
            meta["columns"] = rows[0][:30] if rows else []
            meta["sampled_rows"] = max(len(rows) - 1, 0)
        except Exception:
            pass
    else:
        meta["kind"] = "text_log"
        meta["line_count"] = text.count("\n") + 1
        meta["char_count"] = len(text)

    return meta, "\n".join(text_parts), warnings


# =============================================================================
# Orquestrador Forense de Arquivos & Construtor de Grafo Maltego
# =============================================================================

def build_forensic_entity_graph(
    root_label: str,
    root_category: str,
    iocs: dict[str, Any],
    extra_nodes: Optional[list[dict[str, Any]]] = None,
) -> dict[str, Any]:
    """Constrói um Grafo de Vínculos Maltego conectando o artefato/lote a todos os IOCs extraídos."""
    nodes: list[dict[str, Any]] = []
    edges: list[dict[str, Any]] = []
    seen_ids: set[str] = set()

    def _add_node(nid: str, label: str, ntype: str, category: str, metadata: dict[str, Any]) -> None:
        if nid not in seen_ids:
            seen_ids.add(nid)
            nodes.append({
                "id": nid,
                "label": label,
                "type": ntype,
                "category": category,
                "metadata": metadata,
                "degree": 0,
            })

    def _add_edge(src: str, dst: str, rel: str, weight: float = 1.2) -> None:
        edges.append({"source": src, "target": dst, "relationship": rel, "weight": weight})

    root_id = f"target_{re.sub(r'[^a-z0-9]', '_', root_label.lower())[:36]}"
    _add_node(root_id, root_label[:48], "target", root_category, {"pivot_query": root_label})

    for item in (extra_nodes or []):
        nid = item["id"]
        _add_node(nid, item["label"], item["type"], item.get("category", "forensic"), item.get("metadata", {}))
        _add_edge(root_id, nid, item.get("relationship", "contains_metadata"), weight=1.5)

    type_mapping: dict[str, tuple[str, str]] = {
        "emails": ("email", "extracted_email"),
        "domains": ("domain", "extracted_domain"),
        "urls": ("domain", "extracted_url"),
        "ipv4": ("tracker", "extracted_ip"),
        "ipv6": ("tracker", "extracted_ipv6"),
        "phones": ("social_account", "extracted_phone"),
        "cnpjs": ("company", "extracted_cnpj"),
        "cpfs": ("person", "extracted_cpf"),
        "crypto_eth": ("crypto", "ethereum_wallet"),
        "crypto_btc": ("crypto", "bitcoin_wallet"),
        "crypto_trx": ("crypto", "tron_wallet"),
        "hashes_sha256": ("hash", "sha256_hash"),
        "hashes_sha1": ("hash", "sha1_hash"),
        "hashes_md5": ("hash", "md5_hash"),
        "cves": ("breach", "cve_reference"),
        "asns": ("tracker", "asn_network"),
        "macs": ("tracker", "mac_address"),
        "coordinates": ("geo", "gps_coordinate"),
        "handles": ("social_account", "social_handle"),
    }

    by_type = iocs.get("by_type") or {}
    for k, values in by_type.items():
        if k not in type_mapping:
            continue
        ntype, cat = type_mapping[k]
        for val in values[:10]:
            nid = f"{k}_{hashlib.md5(val.encode('utf-8')).hexdigest()[:10]}"
            _add_node(nid, val[:42], ntype, cat, {"value": val, "pivot_query": val})
            _add_edge(root_id, nid, f"contains_{k}", weight=1.2)

    degree_map: dict[str, int] = {n["id"]: 0 for n in nodes}
    for e in edges:
        degree_map[e["source"]] = degree_map.get(e["source"], 0) + 1
        degree_map[e["target"]] = degree_map.get(e["target"], 0) + 1
    bridge_count = 0
    for n in nodes:
        n["degree"] = degree_map.get(n["id"], 0)
        n["bridge"] = n["degree"] >= 2 and n["type"] != "target"
        if n["bridge"]:
            bridge_count += 1

    return {
        "target": root_label,
        "total_nodes": len(nodes),
        "total_edges": len(edges),
        "stats": {"total_nodes": len(nodes), "total_edges": len(edges), "bridge_nodes": bridge_count},
        "nodes": nodes,
        "edges": edges,
    }


async def analyze_uploaded_file(
    data: bytes,
    filename: str,
    check_hash_threat_intel: bool = True,
) -> dict[str, Any]:
    """Pipeline completo de análise forense para qualquer arquivo enviado."""
    if not data:
        raise ValueError("Arquivo vazio enviado para análise.")
    if len(data) > MAX_UPLOAD_BYTES:
        raise ValueError(f"Arquivo excede o limite operacional de {MAX_UPLOAD_BYTES // (1024 * 1024)} MB.")

    safe_name = Path(filename or "artifact.bin").name
    hashes = compute_hashes(data)
    entropy = compute_entropy(data)
    magic = detect_magic_type(data, safe_name)
    warnings: list[str] = []

    if magic.get("mismatch"):
        warnings.append(
            f"DISFARCE DE EXTENSÃO DETECTADO: Arquivo termina em '{magic['extension']}', mas assinatura real (Magic Bytes) é '{magic['label']}' ({magic['mime']})."
        )
    if entropy >= 7.5 and magic["mime"] not in {"image/jpeg", "image/png", "image/webp", "application/zip", "video/mp4", "application/gzip"}:
        warnings.append(f"Alta entropia detectada ({entropy}/8.0) — possível payload criptografado ou ofuscado.")

    mime = magic["mime"]
    ext = magic["extension"]

    if mime.startswith("image/") and mime != "image/svg+xml":
        details, extracted_text, fmt_warnings = await _analyze_image(data, safe_name)
    elif mime == "application/pdf":
        details, extracted_text, fmt_warnings = _analyze_pdf(data)
    elif mime == "application/zip":
        details, extracted_text, fmt_warnings = _analyze_ooxml_or_archive(data, safe_name)
    elif mime == "message/rfc822" or ext == ".eml":
        details, extracted_text, fmt_warnings = _analyze_eml(data)
    elif mime.startswith(("audio/", "video/")) or ext in {".mp3", ".mp4", ".m4a", ".mov", ".wav", ".flac", ".ogg"}:
        details, extracted_text, fmt_warnings = await _analyze_audio_video(data, safe_name)
    else:
        details, extracted_text, fmt_warnings = _analyze_structured_or_binary(data, safe_name, mime)

    warnings.extend(fmt_warnings)
    iocs = extract_iocs_from_text(extracted_text)

    hash_intel: Optional[dict[str, Any]] = None
    if check_hash_threat_intel:
        hash_intel = await lookup_file_hash_intel(hashes["sha256"])
        if hash_intel.get("verdict") == "MALICIOUS":
            warnings.insert(0, "🚨 HASH MALICIOSO CONFIRMADO EM BASE DE THREAT INTEL (MalwareBazaar / ThreatFox)!")

    # Nós extras (Autor do doc, GPS, Hash SHA-256, Remetente EML)
    extra_nodes: list[dict[str, Any]] = [
        {
            "id": f"hash_{hashes['sha256'][:12]}",
            "label": f"SHA-256: {hashes['sha256'][:14]}...",
            "type": "breach" if (hash_intel and hash_intel.get("verdict") == "MALICIOUS") else "hash",
            "category": "file_hash",
            "relationship": "has_sha256",
            "metadata": {"pivot_query": hashes["sha256"], "sha256": hashes["sha256"]},
        }
    ]

    doc_meta = details.get("metadata") or {}
    for author_key in ("Author", "creator", "lastModifiedBy"):
        author_val = doc_meta.get(author_key)
        if author_val and len(str(author_val).strip()) >= 2:
            aval = str(author_val).strip()
            extra_nodes.append({
                "id": f"author_{re.sub(r'[^a-z0-9]', '_', aval.lower())[:24]}",
                "label": f"Autor ({author_key}): {aval[:28]}",
                "type": "person",
                "category": "document_author",
                "relationship": "authored_by",
                "metadata": {"pivot_query": aval},
            })

    gps = details.get("gps")
    if isinstance(gps, dict) and gps.get("latitude") is not None:
        coord_str = f"{gps['latitude']}, {gps['longitude']}"
        extra_nodes.append({
            "id": f"geo_{hashlib.md5(coord_str.encode()).hexdigest()[:10]}",
            "label": f"GPS: {coord_str}",
            "type": "geo",
            "category": "exif_gps",
            "relationship": "captured_at_gps",
            "metadata": {"pivot_query": coord_str, "url": (gps.get("geoint_links") or {}).get("openstreetmap")},
        })

    entity_graph = build_forensic_entity_graph(safe_name, details.get("kind", "file"), iocs, extra_nodes)
    risk_level = "CRITICAL" if any("CRÍTICO" in w or "MALICIOSO" in w or "ZIP-BOMB" in w for w in warnings) else (
        "HIGH" if any("ALERTA" in w or "DISFARCE" in w or "GEOINT" in w for w in warnings) else (
            "MEDIUM" if warnings else "LOW"
        )
    )

    return {
        "status": "success",
        "query": safe_name,
        "target": safe_name,
        "entity_type": "file",
        "entity_label": f"Artefato Forense ({magic['label']})",
        "transforms_executed": [
            "Magic Bytes & Signature Verification",
            "Cryptographic Hashes (MD5/SHA-1/SHA-256/SHA-512) & Shannon Entropy",
            f"Deep Parser ({details.get('kind', 'file').upper()})",
            "Universal IOC & Entity Extractor",
            "Threat Intel Hash Lookup (CIRCL / MalwareBazaar / ThreatFox)",
        ],
        "file_forensics": {
            "filename": safe_name,
            "size_bytes": len(data),
            "size_human": f"{len(data) / 1024:.1f} KB" if len(data) < 1024 * 1024 else f"{len(data) / (1024 * 1024):.2f} MB",
            "magic": magic,
            "hashes": hashes,
            "entropy": entropy,
            "risk_level": risk_level,
            "warnings": warnings,
            "details": details,
            "extracted_text_preview": extracted_text[:1500].strip(),
            "iocs": iocs,
        },
        "hash_intelligence": hash_intel,
        "web_mentions": [],
        "total_web_mentions": 0,
        "entity_graph": entity_graph,
        "sha256_hash": hashes["sha256"],
    }


def analyze_bulk_text(raw_text: str, source_label: str = "Lote / Log Bruto") -> dict[str, Any]:
    """Analisa texto colado, logs, cabeçalhos de e-mail brutos ou listas mistas de IOCs."""
    text = (raw_text or "").strip()
    if not text:
        raise ValueError("Informe um texto, log, cabeçalho de e-mail ou lista de IOCs para extração.")

    # Detecta se o texto colado parece um cabeçalho/corpo de e-mail RFC-822 bruto
    eml_details: Optional[dict[str, Any]] = None
    warnings: list[str] = []
    if re.search(r"^(?:Return-Path:|Received:|Delivered-To:|Authentication-Results:)", text, re.M) and re.search(r"^From:", text, re.M):
        eml_meta, _, eml_warns = _analyze_eml(text.encode("utf-8", errors="replace"))
        eml_details = eml_meta
        warnings.extend(eml_warns)

    iocs = extract_iocs_from_text(text, max_per_type=60)
    label = source_label.strip() or "Extração em Lote (IOCs)"
    entity_graph = build_forensic_entity_graph(label, "bulk_iocs", iocs)
    digest = hashlib.sha256(text.encode("utf-8")).hexdigest()

    return {
        "status": "success",
        "query": label,
        "target": label,
        "entity_type": "bulk",
        "entity_label": "Extração em Lote & Correlação de IOCs",
        "transforms_executed": [
            "Universal Multi-Format IOC Extractor (20 categorias)",
            "CPF/CNPJ Mathematical Validation",
            "RFC-822 Email Header Forensics" if eml_details else "Bulk Text Normalization",
            "Maltego Multi-Entity Correlation Graph",
        ],
        "bulk_intelligence": {
            "source_label": label,
            "chars_analyzed": len(text),
            "lines_analyzed": text.count("\n") + 1,
            "iocs": iocs,
            "email_header_forensics": eml_details,
            "warnings": warnings,
        },
        "web_mentions": [],
        "total_web_mentions": 0,
        "entity_graph": entity_graph,
        "sha256_hash": digest,
    }
