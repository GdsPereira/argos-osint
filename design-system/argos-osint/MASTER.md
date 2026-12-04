# Argos OSINT — Design System Master v2.1 (Web & Mobile)

> **Princípio Central:** Precision Dark Cyber-Intelligence ("Obsidian Glass") — máxima legibilidade para dados densos (KPIs, IOCs, grafos, posts), contraste WCAG 2.1 AA, zero emojis como ícones funcionais e consistência estrita entre **Argos Web (Angular 19)** e **Argos Mobile (Jetpack Compose)**.

---

## 1. Paleta Oficial (Argos Precision Dark)

| Token | Hex | Uso Web (`styles.scss`) | Uso Mobile (`ArgosColors`) |
| :--- | :--- | :--- | :--- |
| **Canvas** | `#060912` | `--bg-canvas` | `BgCanvas` |
| **Surface** | `#0B1120` | `--bg-surface` | `BgSurface` |
| **Card** | `#0F172A` | `--bg-card` | `BgCard` |
| **Card Hover** | `#16213A` | `--bg-card-hover` | `BgCardHover` |
| **Elevated** | `#131C31` | `--bg-surface-elevated` | `BgElevated` |
| **Input** | `#070C18` | `--bg-input` | `BgInput` |
| **Border Subtle** | `#1E293B` | `--border-subtle` | `BorderSubtle` |
| **Border Default** | `#334155` | `--border-default` | `BorderDefault` |
| **Text Primary** | `#F8FAFC` | `--text-primary` | `TextPrimary` |
| **Text Secondary** | `#94A3B8` | `--text-secondary` | `TextSecondary` |
| **Text Muted** | `#64748B` | `--text-muted` | `TextMuted` |
| **Accent Cyan** | `#38BDF8` | `--accent-cyan` | `AccentCyan` |
| **Accent Indigo** | `#6366F1` | `--brand-indigo` | `AccentIndigo` |
| **Accent Emerald** | `#10B981` | `--accent-emerald` | `AccentEmerald` |
| **Accent Amber** | `#F59E0B` | `--accent-amber` | `AccentAmber` |
| **Accent Rose** | `#F43F5E` | `--accent-rose` | `AccentRose` |
| **Instagram Accent** | `#833AB4 → #E1306C → #F77737` | `--ig-gradient` | `ArgosBrushes.InstagramAccent` |

---

## 2. Tipografia & Números Tabulares

- **Web:** `'Plus Jakarta Sans', 'Inter', sans-serif` (UI/títulos) + `'JetBrains Mono', monospace` (hashes SHA-256, IOCs, IPs, KPIs).
- **Mobile:** Material 3 `ArgosTypography` + `MonoFont` (`FontFamily.Monospace`).
- **Regra obrigatória para KPIs e métricas:** usar `font-variant-numeric: tabular-nums` (Web) e `fontFeatureSettings = "tnum"` (Compose), com formatação compacta (`1.2K`, `1.4M`) no mobile.
- **Títulos:** `text-wrap: balance` no Web para evitar linhas órfãs.

---

## 3. Regras de UI, UX & Acessibilidade

1. **Zero Emojis como Ícones:** usar exclusivamente ícones SVG (`app-icon` no Web) e Material Icons vetoriais (`Icons.Rounded.*` no Android).
2. **Alvos de Toque & Navegação:**
   - **Mobile:** altura mínima de `48.dp` em botões primários de ação e espaçamento mínimo de `8.dp` entre alvos clicáveis.
   - **Web:** `focus-visible` nítido (`2px solid #38bdf8`), `aria-label` em grids/ícones, `aria-current="page"` na navegação ativa e suporte a teclado (`Enter` / `Tab` / `Escape`).
3. **Chips & Badges:** sempre em linha única (`white-space: nowrap` no Web; `maxLines = 1, softWrap = false` no Android).
4. **Feedback & Prevenção de Erros:**
   - Desabilitar botões de disparo quando o campo obrigatório (`@username`, alvo OSINT) estiver vazio.
   - Skeleton loaders escuros durante carregamento de listas (Casos / Histórico) no lugar de telas em branco.
5. **Reduced Motion:** respeitar `@media (prefers-reduced-motion: reduce)` no Web e manter animações sutis e rápidas no Mobile (`AnimatedContent`).
