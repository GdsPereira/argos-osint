import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../../services/api.service';
import { IconComponent, IconName } from '../ui/icon/icon.component';
import { EntityGraphComponent } from '../ui/entity-graph/entity-graph.component';
import {
  ArgosAiAssessmentResponse,
  ArgosCapabilitiesResponse,
  BreachDetailItem,
  BreachSourceAudit,
  BreachVerificationPortal,
  ByokKeysStatusResponse,
  DiscoveredPlatformAccount,
  EntityGraphData,
  GraphEdge,
  GraphNode,
  OmniEntityType,
  OmniSearchResponse,
  OsintCaseSummary,
  OsintWebResult,
  PwnedPasswordResponse,
  ThreatIntelResponse,
} from '../../models/osint.model';

type InputWorkbenchMode = 'omni' | 'breach' | 'file' | 'bulk';
type WorkspacePerspective =
  | 'overview'
  | 'breaches'
  | 'identity'
  | 'corporate'
  | 'infra'
  | 'forensics'
  | 'ai';

interface LiveClassificationPreview {
  type: OmniEntityType;
  badgeText: string;
  icon: IconName;
  accentColor: string;
  transforms: string[];
}

@Component({
  selector: 'app-osint-explorer',
  standalone: true,
  imports: [CommonModule, FormsModule, IconComponent, EntityGraphComponent],
  template: `
    <div class="workbench-root">
      <!-- =====================================================================
           1. COMMAND DECK COMPACTO (4 MODOS OPERACIONAIS)
           ===================================================================== -->
      <header class="command-deck">
        <div class="deck-topbar">
          <div class="deck-brand">
            <span class="deck-status-dot"></span>
            <span class="deck-eyebrow">ARGOS CYBER-INTELLIGENCE WORKBENCH</span>
            <span class="deck-cap-pill" *ngIf="capabilities">
              v{{ capabilities.version }} • {{ capabilities.entity_formats_supported.length }} formatos • Forense {{ capabilities.max_upload_mb }}MB
            </span>
          </div>

          <div class="deck-controls">
            <!-- Trilha de Pivôs Ativa -->
            <div class="pivot-trail" *ngIf="investigationTrail.length > 0" aria-label="Trilha de investigação">
              <span class="trail-lbl">Trilha:</span>
              <ng-container *ngFor="let step of investigationTrail; let last = last">
                <button
                  type="button"
                  class="trail-node"
                  [class.current]="last"
                  (click)="pivotToTarget(step, false)">
                  {{ step }}
                </button>
                <span class="trail-sep" *ngIf="!last">/</span>
              </ng-container>
            </div>

            <button
              type="button"
              class="btn-cases-toggle"
              [class.active]="showByokDrawer"
              (click)="toggleByokDrawer()">
              <app-icon name="key" [size]="13"></app-icon>
              <span>Chaves OSINT ({{ byokStatus?.total_configured || 0 }}/{{ byokStatus?.total_supported || 6 }})</span>
            </button>

            <button
              type="button"
              class="btn-cases-toggle"
              [class.active]="showCasesDrawer"
              (click)="toggleCasesDrawer()">
              <app-icon name="database" [size]="13"></app-icon>
              <span>Casos Salvos ({{ savedCases.length }})</span>
            </button>
          </div>
        </div>

        <!-- GAVETA DO COFRE DE CHAVES OSINT OPCIONAIS (BYOK VAULT) -->
        <div class="cases-drawer" *ngIf="showByokDrawer">
          <div class="drawer-head">
            <div class="drawer-title">
              <app-icon name="key" [size]="14" customClass="text-amber"></app-icon>
              <strong>Cofre de Chaves Opcionais OSINT (BYOK — Armazenamento Mascarado em Memória)</strong>
            </div>
            <button type="button" class="btn-icon-close" (click)="showByokDrawer = false" aria-label="Fechar cofre de chaves">✕</button>
          </div>
          <p class="syn-desc mb-2">
            O Argos já opera <strong>100% sem chaves</strong> usando mais de 25 APIs abertas. Opcionalmente, adicione chaves gratuitas abaixo para desbloquear VirusTotal v3, AlienVault OTX completo, Portal da Transparência Federal (CEIS/CNEP), Shodan e limites ampliados no GitHub/URLScan.
          </p>
          <div class="cases-grid" *ngIf="byokStatus?.keys?.length">
            <div class="case-item" *ngFor="let k of byokStatus?.keys">
              <div class="case-item-top">
                <strong>{{ k.label }}</strong>
                <span class="status-pill" [class.st-clean]="k.configured">
                  {{ k.configured ? (k.source === 'env' ? '.ENV ATIVO' : 'ATIVA') : 'OPCIONAL' }}
                </span>
              </div>
              <small style="font-size:0.69rem;color:#94a3b8;">{{ k.description }}</small>
              <div class="case-item-meta" *ngIf="k.configured">
                <span>Preview seguro:</span>
                <code>{{ k.masked_preview }}</code>
              </div>
              <div class="bp-input-row mt-1">
                <input
                  type="password"
                  class="bp-input"
                  style="padding:0.28rem 0.5rem;font-size:0.72rem;min-width:120px;"
                  [(ngModel)]="byokDraftInputs[k.key_id]"
                  [placeholder]="k.configured ? 'Substituir chave...' : 'Colar chave gratuita...'"
                  [attr.aria-label]="k.label"
                />
                <a [href]="k.docs_url" target="_blank" rel="noopener noreferrer" class="btn-mini-act" title="Obter chave gratuita">Obter ↗</a>
              </div>
            </div>
          </div>
          <div class="ta-right mt-2">
            <button type="button" class="btn-primary-run" style="padding:0.38rem 0.85rem;font-size:0.74rem;" (click)="saveByokKeys()">
              <app-icon name="check" [size]="13"></app-icon>
              <span>{{ byokSavedFeedback ? 'Chaves Aplicadas ✓' : 'Salvar Chaves na Sessão' }}</span>
            </button>
          </div>
        </div>

        <!-- GAVETA DE CASOS SALVOS -->
        <div class="cases-drawer" *ngIf="showCasesDrawer">
          <div class="drawer-head">
            <div class="drawer-title">
              <app-icon name="database" [size]="14" customClass="text-cyan"></app-icon>
              <strong>Casos Persistidos com Cadeia de Custódia SHA-256</strong>
            </div>
            <button type="button" class="btn-icon-close" (click)="showCasesDrawer = false" aria-label="Fechar gaveta de casos">✕</button>
          </div>
          <div class="drawer-empty" *ngIf="savedCases.length === 0">
            Nenhum caso registrado ainda. Qualquer investigação executada é salva automaticamente com hash SHA-256.
          </div>
          <div class="cases-grid" *ngIf="savedCases.length > 0">
            <div class="case-item" *ngFor="let c of savedCases">
              <div class="case-item-top">
                <strong>{{ c.root_query }}</strong>
                <span class="pill-mini">{{ c.entity_type | uppercase }}</span>
              </div>
              <div class="case-item-meta">
                <span>{{ c.total_nodes }} nós • {{ c.total_edges }} vínculos</span>
                <code title="Hash Forense SHA-256">{{ c.sha256_hash | slice:0:12 }}…</code>
              </div>
              <div class="case-item-actions">
                <button type="button" class="btn-load-case" (click)="loadSavedCase(c.id)">Carregar Investigação</button>
                <button type="button" class="btn-del-case" (click)="deleteSavedCase(c.id, $event)" aria-label="Remover caso">
                  <app-icon name="trash" [size]="12"></app-icon>
                </button>
              </div>
            </div>
          </div>
        </div>

        <!-- ABAS DE MODO DE ENTRADA -->
        <div class="mode-selector-bar" role="tablist" aria-label="Modo de entrada da bancada">
          <button
            type="button"
            role="tab"
            [attr.aria-selected]="inputMode === 'omni'"
            class="mode-tab"
            [class.active]="inputMode === 'omni'"
            (click)="inputMode = 'omni'">
            <app-icon name="zap" [size]="14"></app-icon>
            <span>Investigação 360° (17 Formatos)</span>
          </button>

          <button
            type="button"
            role="tab"
            [attr.aria-selected]="inputMode === 'breach'"
            class="mode-tab mode-breach"
            [class.active]="inputMode === 'breach'"
            (click)="inputMode = 'breach'">
            <app-icon name="shield" [size]="14"></app-icon>
            <span>Data Breaches &amp; Senhas Vazadas</span>
            <span class="badge-hot">HIBP • XON • LeakCheck</span>
          </button>

          <button
            type="button"
            role="tab"
            [attr.aria-selected]="inputMode === 'file'"
            class="mode-tab"
            [class.active]="inputMode === 'file'"
            (click)="inputMode = 'file'">
            <app-icon name="upload" [size]="14"></app-icon>
            <span>Forense de Arquivo &amp; Mídia</span>
          </button>

          <button
            type="button"
            role="tab"
            [attr.aria-selected]="inputMode === 'bulk'"
            class="mode-tab"
            [class.active]="inputMode === 'bulk'"
            (click)="inputMode = 'bulk'">
            <app-icon name="terminal" [size]="14"></app-icon>
            <span>Extrator de IOCs &amp; Headers</span>
          </button>
        </div>

        <!-- MODO 1: OMNIBOX 360° -->
        <form *ngIf="inputMode === 'omni'" class="omni-form" (ngSubmit)="runOmniSearch()" novalidate>
          <div class="omni-bar" [style.--omni-accent]="liveClassification.accentColor">
            <div class="detected-entity-chip" [style.borderColor]="liveClassification.accentColor">
              <app-icon [name]="liveClassification.icon" [size]="14"></app-icon>
              <span>{{ liveClassification.badgeText }}</span>
            </div>

            <input
              id="argosOmniInput"
              name="omniQuery"
              type="text"
              class="omni-text-input"
              [(ngModel)]="omniQuery"
              (keydown)="onOmniKeydown($event)"
              placeholder="Digite e-mail, domínio, CNPJ/CPF, IP, ASN, telefone, &#64;username, carteira BTC/ETH, hash, CVE, GPS, CEP, JWT..."
              autocomplete="off"
              spellcheck="false"
              required
            />

            <button
              *ngIf="omniQuery"
              type="button"
              class="btn-clear-input"
              (click)="clearSearch()"
              aria-label="Limpar busca">
              <app-icon name="x" [size]="14"></app-icon>
            </button>

            <button
              type="submit"
              class="btn-primary-run"
              [disabled]="isLoadingOmni || !omniQuery.trim()">
              <app-icon *ngIf="!isLoadingOmni" name="zap" [size]="15"></app-icon>
              <app-icon *ngIf="isLoadingOmni" name="refresh-cw" [size]="15" class="spin"></app-icon>
              <span>{{ isLoadingOmni ? 'Coletando...' : 'Investigar Alvo' }}</span>
            </button>
          </div>

          <div class="omni-subbar">
            <div class="transforms-strip">
              <span class="strip-label">Motores acionados:</span>
              <span class="tr-pill" *ngFor="let tr of liveClassification.transforms">{{ tr }}</span>
            </div>

            <div class="quick-presets">
              <span class="strip-label">Exemplos:</span>
              <button type="button" class="preset-chip" (click)="tryPreset('torvalds&#64;linux-foundation.org')">E-mail + Leaks</button>
              <button type="button" class="preset-chip" (click)="tryPreset('petrobras.com.br')">Domínio .br + QSA</button>
              <button type="button" class="preset-chip" (click)="tryPreset('00.000.000/0001-91')">CNPJ</button>
              <button type="button" class="preset-chip" (click)="tryPreset('8.8.8.8')">IP + Shodan</button>
              <button type="button" class="preset-chip" (click)="tryPreset('CVE-2024-3094')">CVE + EPSS</button>
              <button type="button" class="preset-chip" (click)="tryPreset('0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045')">Carteira ETH</button>
            </div>
          </div>
        </form>

        <!-- MODO 2: CONSULTA DIRETA DE DATA BREACHES & VERIFICADOR K-ANONYMITY DE SENHA -->
        <div *ngIf="inputMode === 'breach'" class="breach-workbench-split">
          <!-- Coluna Esquerda: E-mail / Username / Domínio / Telefone -->
          <form class="breach-panel-box" (ngSubmit)="runStandaloneBreachLookup()" novalidate>
            <div class="bp-head">
              <app-icon name="shield" [size]="15" customClass="text-rose"></app-icon>
              <div>
                <strong>Auditoria Multi-Fonte de Vazamentos (E-mail, Username, Domínio)</strong>
                <small>Consulta simultânea: XposedOrNot Analytics, LeakCheck Public, HudsonRock Infostealers &amp; COMB Index + 7 Portais.</small>
              </div>
            </div>
            <div class="bp-input-row">
              <input
                type="text"
                name="breachTargetInput"
                class="bp-input"
                [(ngModel)]="breachTargetInput"
                placeholder="Ex: usuario&#64;empresa.com.br, &#64;username ou empresa.com.br"
                aria-label="Identificador para consulta de vazamentos"
              />
              <button
                type="submit"
                class="btn-breach-run"
                [disabled]="isLoadingBreachCheck || !breachTargetInput.trim()">
                <app-icon *ngIf="!isLoadingBreachCheck" name="search" [size]="14"></app-icon>
                <app-icon *ngIf="isLoadingBreachCheck" name="refresh-cw" [size]="14" class="spin"></app-icon>
                <span>{{ isLoadingBreachCheck ? 'Auditando...' : 'Consultar Breaches' }}</span>
              </button>
            </div>
          </form>

          <!-- Coluna Direita: Verificador k-Anonymity de Senha / Hash SHA-1 -->
          <form class="breach-panel-box pwd-box" (ngSubmit)="runPwnedPasswordAudit()" novalidate>
            <div class="bp-head">
              <app-icon name="key" [size]="15" customClass="text-amber"></app-icon>
              <div>
                <strong>Auditoria Segura de Senha Vazada (HIBP k-Anonymity • +900M Hashes)</strong>
                <small>Privacidade Zero-Knowledge: apenas os 5 primeiros caracteres do SHA-1 são transmitidos.</small>
              </div>
            </div>
            <div class="bp-input-row">
              <input
                [type]="showPasswordPlain ? 'text' : 'password'"
                name="pwnedPasswordInput"
                class="bp-input"
                [(ngModel)]="pwnedPasswordInput"
                placeholder="Digite uma senha ou hash SHA-1 de 40 caracteres..."
                autocomplete="off"
                aria-label="Senha ou hash SHA-1 para verificação k-Anonymity"
              />
              <button
                type="button"
                class="btn-eye-toggle"
                (click)="showPasswordPlain = !showPasswordPlain"
                [title]="showPasswordPlain ? 'Ocultar' : 'Mostrar'"
                aria-label="Alternar visibilidade da senha">
                <app-icon name="eye" [size]="14"></app-icon>
              </button>
              <button
                type="submit"
                class="btn-pwd-run"
                [disabled]="isLoadingPasswordCheck || !pwnedPasswordInput.trim()">
                <app-icon *ngIf="!isLoadingPasswordCheck" name="lock" [size]="14"></app-icon>
                <app-icon *ngIf="isLoadingPasswordCheck" name="refresh-cw" [size]="14" class="spin"></app-icon>
                <span>{{ isLoadingPasswordCheck ? 'Checando...' : 'Testar Senha' }}</span>
              </button>
            </div>

            <!-- Resultado Imediato k-Anonymity -->
            <div
              *ngIf="passwordCheckResult as pwr"
              class="pwd-result-banner"
              [class.pwned]="pwr.is_pwned"
              [class.safe]="pwr.status === 'success' && !pwr.is_pwned">
              <div class="pwd-res-main">
                <strong>{{ pwr.is_pwned ? '🚨 SENHA VAZADA!' : (pwr.status === 'error' ? '⚠️ Indisponível' : '✓ SENHA NÃO ENCONTRADA EM VAZAMENTOS') }}</strong>
                <span>{{ pwr.verdict || pwr.error }}</span>
              </div>
              <code class="pwd-hash-tag" *ngIf="pwr.sha1_masked">SHA-1: {{ pwr.sha1_masked }} (Prefixo k-Anonymity: {{ pwr.sha1_prefix_sent }})</code>
            </div>
          </form>
        </div>

        <!-- MODO 3: FORENSE DE ARQUIVO -->
        <div *ngIf="inputMode === 'file'" class="file-workbench-bar"
             [class.dragging]="isDraggingFile"
             (dragover)="onFileDragOver($event)"
             (dragleave)="isDraggingFile = false"
             (drop)="onFileDrop($event)">
          <input #fileInput type="file" class="sr-only" (change)="onFileSelected($event)" aria-label="Selecionar arquivo forense" />
          <div class="fw-left">
            <app-icon name="upload" [size]="22" customClass="text-cyan"></app-icon>
            <div>
              <strong>{{ selectedFile ? selectedFile.name + ' (' + (selectedFile.size / 1024).toFixed(1) + ' KB)' : 'Arraste um arquivo aqui ou selecione do computador (até 25 MB)' }}</strong>
              <small>EXIF/GPS de Imagens • PDF (JS/URIs) • Office (Macros/Autoria) • E-mail .EML (SPF/DKIM/Hops) • Áudio/Vídeo • ZIP/APK • PE/ELF</small>
            </div>
          </div>
          <div class="fw-actions">
            <label class="chk-inline">
              <input type="checkbox" [(ngModel)]="checkUploadedHashThreatIntel" />
              <span>Consultar MalwareBazaar / NSRL</span>
            </label>
            <button type="button" class="btn-outline" (click)="fileInput.click()">Escolher Arquivo</button>
            <button
              *ngIf="selectedFile"
              type="button"
              class="btn-primary-run"
              [disabled]="isLoadingOmni"
              (click)="runFileForensics()">
              <app-icon name="zap" [size]="14"></app-icon>
              <span>Dissecar Artefato</span>
            </button>
          </div>
        </div>

        <!-- MODO 4: EXTRATOR DE IOCs EM LOTE -->
        <div *ngIf="inputMode === 'bulk'" class="bulk-workbench-box">
          <div class="bulk-head-row">
            <input
              type="text"
              class="bp-input"
              style="max-width: 340px;"
              [(ngModel)]="bulkSourceLabel"
              placeholder="Identificação do lote (ex: E-mail Suspeito #12, Log Firewall)"
              aria-label="Rótulo do lote"
            />
            <button type="button" class="preset-chip" (click)="fillBulkSample()">Preencher Amostra de Incidente</button>
          </div>
          <textarea
            class="bulk-area"
            rows="4"
            [(ngModel)]="bulkRawText"
            placeholder="Cole cabeçalhos brutos de e-mail (Received/SPF/DKIM), logs de servidor, listas de IPs, e-mails, CNPJs, hashes SHA-256, carteiras cripto ou URLs..."
            aria-label="Texto bruto para extração de IOCs"
          ></textarea>
          <div class="bulk-foot-row">
            <small>Extrai 20 categorias de IOCs automaticamente, verifica spoofing de e-mail e constrói o grafo de conexões.</small>
            <button
              type="button"
              class="btn-primary-run"
              [disabled]="isLoadingOmni || !bulkRawText.trim()"
              (click)="runBulkForensics()">
              <app-icon name="zap" [size]="14"></app-icon>
              <span>Extrair IOCs &amp; Montar Grafo</span>
            </button>
          </div>
        </div>
      </header>

      <!-- =====================================================================
           PROGRESSO E ALERTAS DE ERRO
           ===================================================================== -->
      <section class="loading-ribbon" *ngIf="isLoadingOmni || isLoadingBreachCheck" aria-live="polite">
        <div class="spinner-ring"></div>
        <div class="loading-copy">
          <strong>Executando coleta assíncrona em fontes abertas...</strong>
          <span>Consultando infraestrutura DNS/RDAP, bases de Data Breach, pegada digital e correlações para montar o dossiê e o grafo.</span>
        </div>
      </section>

      <div class="error-strip" *ngIf="errorMessage" role="alert">
        <app-icon name="alert-triangle" [size]="16"></app-icon>
        <span><strong>Erro operacional:</strong> {{ errorMessage }}</span>
        <button type="button" class="btn-icon-close" (click)="errorMessage = null" aria-label="Fechar erro">✕</button>
      </div>

      <!-- =====================================================================
           2. ESTADO INICIAL (LAUNCHPAD OPERACIONAL QUANDO SEM BUSCA ATIVA)
           ===================================================================== -->
      <section class="launchpad-grid" *ngIf="!omniResult && !standaloneBreachResult && !isLoadingOmni && !isLoadingBreachCheck">
        <div class="lp-card">
          <div class="lp-head">
            <app-icon name="shield" [size]="16" customClass="text-rose"></app-icon>
            <h3>Data Breaches, Vazamentos &amp; Credenciais</h3>
          </div>
          <p>Descubra imediatamente se um e-mail, username ou domínio sofreu vazamento, em qual serviço ocorreu, quais dados foram expostos e consulte bases globais.</p>
          <div class="lp-actions">
            <button type="button" class="lp-btn" (click)="openQuickBreachDemo('bill.gates&#64;microsoft.com')">
              <span>Testar Auditoria de E-mail Vazado</span>
              <app-icon name="arrow-right" [size]="13"></app-icon>
            </button>
            <button type="button" class="lp-btn" (click)="inputMode = 'breach'">
              <span>Abrir Verificador k-Anonymity de Senhas</span>
              <app-icon name="key" [size]="13"></app-icon>
            </button>
          </div>
        </div>

        <div class="lp-card">
          <div class="lp-head">
            <app-icon name="network" [size]="16" customClass="text-cyan"></app-icon>
            <h3>Grafo Topológico 3.0 &amp; Pivôs de 2º Grau</h3>
          </div>
          <p>Correlacione empresas (CNPJ/QSA), titulares Registro.br, subdomínios, IPs/CVEs, carteiras cripto e contas sociais em layouts Radial, Árvore ou Física.</p>
          <div class="lp-actions">
            <button type="button" class="lp-btn" (click)="tryPreset('petrobras.com.br')">
              <span>Mapear Domínio Corporativo .BR + QSA</span>
              <app-icon name="arrow-right" [size]="13"></app-icon>
            </button>
            <button type="button" class="lp-btn" (click)="tryPreset('8.8.8.8')">
              <span>Mapear IP + Portas Shodan + ASN</span>
              <app-icon name="arrow-right" [size]="13"></app-icon>
            </button>
          </div>
        </div>

        <div class="lp-card">
          <div class="lp-head">
            <app-icon name="layers" [size]="16" customClass="text-emerald"></app-icon>
            <h3>Forense Multi-Formato &amp; Cadeia SHA-256</h3>
          </div>
          <p>Extraia metadados ocultos de fotos (GPS), documentos PDF/Office, cabeçalhos de phishing (.EML) e gere relatórios prontos para auditoria/PDF.</p>
          <div class="lp-actions">
            <button type="button" class="lp-btn" (click)="inputMode = 'file'">
              <span>Enviar Arquivo / Mídia para Perícia</span>
              <app-icon name="upload" [size]="13"></app-icon>
            </button>
            <button type="button" class="lp-btn" (click)="inputMode = 'bulk'; fillBulkSample()">
              <span>Testar Extrator de Incidente Phishing</span>
              <app-icon name="terminal" [size]="13"></app-icon>
            </button>
          </div>
        </div>
      </section>

      <!-- =====================================================================
           3. WORKSPACE EXECUTIVO DE RESULTADOS
           ===================================================================== -->
      <ng-container *ngIf="(omniResult || standaloneBreachResult) && !isLoadingOmni">
        <!-- FAIXA DE TELEMETRIA EXECUTIVA (5 CARTÕES CLICÁVEIS + AÇÕES DE RELATÓRIO) -->
        <section class="telemetry-strip" *ngIf="omniResult as res">
          <div class="telemetry-kpis">
            <!-- KPI 1: Alvo & Custódia -->
            <div class="tkpi-card">
              <span class="tkpi-label">Alvo Investigado</span>
              <strong class="tkpi-val" [title]="res.target">{{ res.target }}</strong>
              <div class="tkpi-foot">
                <span class="pill-mini">{{ res.entity_label }}</span>
                <code *ngIf="res.sha256_hash" class="hash-mini" title="Hash SHA-256 da Cadeia de Custódia">
                  SHA: {{ res.sha256_hash | slice:0:10 }}…
                </code>
              </div>
            </div>

            <!-- KPI 2: Score de Risco & Exposição -->
            <div class="tkpi-card clickable" (click)="activeTab = 'breaches'">
              <span class="tkpi-label">Nível de Exposição</span>
              <div class="risk-meter-row">
                <strong class="tkpi-val" [ngClass]="getRiskColorClass()">
                  {{ getEffectiveRiskLevel() }} ({{ getEffectiveRiskScore() }}/100)
                </strong>
              </div>
              <div class="risk-bar-track">
                <div class="risk-bar-fill" [ngClass]="getRiskColorClass()" [style.width.%]="getEffectiveRiskScore()"></div>
              </div>
            </div>

            <!-- KPI 3: Data Breaches & Stealers (SEMPRE VISÍVEL E ACIONÁVEL!) -->
            <div
              class="tkpi-card clickable"
              [class.tkpi-alert]="totalBreachSignals > 0"
              (click)="activeTab = 'breaches'">
              <span class="tkpi-label">Data Breaches &amp; Leaks</span>
              <strong class="tkpi-val" [class.text-rose]="totalBreachSignals > 0" [class.text-emerald]="totalBreachSignals === 0">
                {{ totalBreachSignals > 0 ? totalBreachSignals + ' Exposição(ões)' : '0 em Bases Abertas' }}
              </strong>
              <span class="tkpi-sub">
                {{ (activeThreatIntel?.breaches_found || 0) }} breaches • {{ (activeThreatIntel?.stealers_found || 0) }} stealers • Ver fontes →
              </span>
            </div>

            <!-- KPI 4: Grafo Topológico -->
            <div class="tkpi-card clickable" (click)="activeTab = 'overview'">
              <span class="tkpi-label">Grafo de Vínculos</span>
              <strong class="tkpi-val text-cyan">{{ currentGraphData?.total_nodes || 0 }} entidades</strong>
              <span class="tkpi-sub">{{ currentGraphData?.total_edges || 0 }} conexões mapeadas →</span>
            </div>

            <!-- KPI 5: Pegada & Superfície -->
            <div class="tkpi-card clickable" (click)="activeTab = getTotalConfirmedAccounts() > 0 ? 'identity' : 'infra'">
              <span class="tkpi-label">Contas &amp; Infraestrutura</span>
              <strong class="tkpi-val">{{ getTotalConfirmedAccounts() }} contas • {{ getTotalInfraItems() }} infra</strong>
              <span class="tkpi-sub">{{ res.total_web_mentions }} menções web indexadas</span>
            </div>
          </div>

          <!-- Barra de Ações Executivas e Exportação -->
          <div class="telemetry-actions-row">
            <div class="ta-left">
              <button
                type="button"
                class="btn-exec-primary"
                [disabled]="isPivotingNode"
                (click)="runAutoPivotSecondDegree()"
                title="Expande automaticamente os 2 nós mais estratégicos descobertos (2º Grau)">
                <app-icon *ngIf="!isPivotingNode" name="network" [size]="14"></app-icon>
                <app-icon *ngIf="isPivotingNode" name="refresh-cw" [size]="14" class="spin"></app-icon>
                <span>{{ isPivotingNode ? 'Expandindo 2º Grau...' : 'Auto-Pivot 2º Grau' }}</span>
              </button>

              <button
                type="button"
                class="btn-exec-ai"
                [disabled]="isLoadingAiAssessment"
                (click)="runAiAssessment()">
                <app-icon *ngIf="!isLoadingAiAssessment" name="sparkles" [size]="14"></app-icon>
                <app-icon *ngIf="isLoadingAiAssessment" name="refresh-cw" [size]="14" class="spin"></app-icon>
                <span>{{ isLoadingAiAssessment ? 'Gerando Briefing...' : 'Briefing IA & OPSEC' }}</span>
              </button>

              <!-- Nota Forense Compacta -->
              <div class="inline-note-box">
                <input
                  type="text"
                  class="note-input"
                  [(ngModel)]="analystNotes"
                  placeholder="Nota forense do analista para o relatório..."
                  aria-label="Nota forense do analista"
                />
                <button type="button" class="btn-note-save" (click)="persistCurrentCase()">
                  {{ caseSavedFeedback ? '✓ Salvo' : 'Salvar' }}
                </button>
              </div>
            </div>

            <div class="ta-right">
              <button type="button" class="btn-export" (click)="exportForensicHtml()" title="Baixar Dossiê HTML pronto para Imprimir em PDF">
                <app-icon name="file-text" [size]="13"></app-icon>
                <span>Relatório HTML/PDF</span>
              </button>
              <button type="button" class="btn-export" (click)="exportForensicMarkdown()">
                <app-icon name="download" [size]="13"></app-icon>
                <span>MD</span>
              </button>
              <button type="button" class="btn-export" (click)="exportOmniJson()">
                <app-icon name="download" [size]="13"></app-icon>
                <span>JSON</span>
              </button>
            </div>
          </div>
        </section>

        <!-- NAVEGAÇÃO DE PERSPECTIVAS ORGANIZADAS (SEM SCROLL INFINITO CAÓTICO) -->
        <nav class="perspective-nav" role="tablist" aria-label="Perspectivas analíticas do dossiê" *ngIf="omniResult">
          <button
            type="button"
            role="tab"
            [attr.aria-selected]="activeTab === 'overview'"
            class="p-tab"
            [class.active]="activeTab === 'overview'"
            (click)="activeTab = 'overview'">
            <app-icon name="network" [size]="14"></app-icon>
            <span>Grafo &amp; Síntese 360°</span>
          </button>

          <button
            type="button"
            role="tab"
            [attr.aria-selected]="activeTab === 'breaches'"
            class="p-tab"
            [class.active]="activeTab === 'breaches'"
            [class.p-tab-alert]="totalBreachSignals > 0"
            (click)="activeTab = 'breaches'">
            <app-icon name="shield" [size]="14"></app-icon>
            <span>Data Breaches &amp; Onde Consultar</span>
            <span class="tab-counter" [class.danger]="totalBreachSignals > 0">
              {{ totalBreachSignals }}
            </span>
          </button>

          <button
            type="button"
            role="tab"
            [attr.aria-selected]="activeTab === 'identity'"
            class="p-tab"
            [class.active]="activeTab === 'identity'"
            (click)="activeTab = 'identity'">
            <app-icon name="users" [size]="14"></app-icon>
            <span>Identidade &amp; Contas</span>
            <span class="tab-counter">{{ getTotalConfirmedAccounts() }}</span>
          </button>

          <button
            type="button"
            role="tab"
            [attr.aria-selected]="activeTab === 'corporate'"
            class="p-tab"
            [class.active]="activeTab === 'corporate'"
            (click)="activeTab = 'corporate'">
            <app-icon name="briefcase" [size]="14"></app-icon>
            <span>Corporativo, QSA &amp; RDAP</span>
            <span class="tab-counter" *ngIf="hasCorporateOrLegalData()">✓</span>
          </button>

          <button
            type="button"
            role="tab"
            [attr.aria-selected]="activeTab === 'infra'"
            class="p-tab"
            [class.active]="activeTab === 'infra'"
            (click)="activeTab = 'infra'">
            <app-icon name="cpu" [size]="14"></app-icon>
            <span>Infra, Rede, Cripto &amp; Técnico</span>
            <span class="tab-counter">{{ getTotalInfraItems() }}</span>
          </button>

          <button
            type="button"
            role="tab"
            [attr.aria-selected]="activeTab === 'forensics'"
            class="p-tab"
            [class.active]="activeTab === 'forensics'"
            (click)="activeTab = 'forensics'">
            <app-icon name="file-text" [size]="14"></app-icon>
            <span>Forense, Dorks &amp; Wayback</span>
            <span class="tab-counter">{{ omniResult.total_web_mentions + (omniResult.archive_intelligence?.total_snapshots || 0) }}</span>
          </button>

          <button
            type="button"
            role="tab"
            [attr.aria-selected]="activeTab === 'ai'"
            class="p-tab"
            [class.active]="activeTab === 'ai'"
            (click)="activeTab = 'ai'">
            <app-icon name="sparkles" [size]="14"></app-icon>
            <span>Briefing IA &amp; OPSEC</span>
            <span class="tab-counter" *ngIf="aiAssessment">✓</span>
          </button>
        </nav>

        <!-- ===================================================================
             PERSPECTIVA 1: GRAFO 3.0 + SÍNTESE EXECUTIVA EM 3 COLUNAS
             =================================================================== -->
        <section class="perspective-pane" *ngIf="omniResult && activeTab === 'overview'">
          <div class="pivot-banner" *ngIf="isPivotingNode">
            <app-icon name="refresh-cw" [size]="14" class="spin"></app-icon>
            <span>Executando Transform em <strong>{{ pivotingNodeLabel }}</strong> e mesclando conexões ao grafo...</span>
          </div>

          <app-entity-graph
            *ngIf="currentGraphData"
            [graphData]="currentGraphData"
            (nodePivot)="onGraphNodePivot($event)"
            (breachInspect)="onGraphBreachInspect($event)"
            (graphModified)="onGraphModified($event)">
          </app-entity-graph>

          <!-- SÍNTESE EXECUTIVA COMPACTA ABAIXO DO GRAFO (SEM POLUIÇÃO VISUAL) -->
          <div class="exec-synthesis-grid">
            <!-- Síntese 1: Resumo de Data Breaches -->
            <div class="syn-card" [class.syn-danger]="totalBreachSignals > 0">
              <div class="syn-head">
                <div class="syn-title">
                  <app-icon name="shield" [size]="15" [customClass]="totalBreachSignals > 0 ? 'text-rose' : 'text-emerald'"></app-icon>
                  <h4>Teve Data Breach / Vazamento?</h4>
                </div>
                <span class="verdict-pill" [class.vp-danger]="totalBreachSignals > 0" [class.vp-clean]="totalBreachSignals === 0">
                  {{ totalBreachSignals > 0 ? 'SIM — EXPOSTO' : 'NÃO DETECTADO' }}
                </span>
              </div>

              <p class="syn-desc" *ngIf="totalBreachSignals > 0">
                Foram identificados <strong>{{ activeThreatIntel?.breaches_found || 0 }} incidente(s)</strong> corporativos,
                <strong>{{ activeThreatIntel?.stealers_found || 0 }} infostealer(s)</strong> e
                <strong>{{ activeThreatIntel?.combo_exposures_count || 0 }} registro(s) em combo-lists</strong>.
              </p>
              <p class="syn-desc" *ngIf="totalBreachSignals === 0">
                Nenhuma exposição direta retornada pelas APIs públicas consultadas ({{ activeThreatIntel?.sources_audited?.length || 1 }} fonte(s) auditada(s)). Consulte os portais profundos para validação complementar.
              </p>

              <div class="tag-cloud" *ngIf="activeThreatIntel?.exposed_data_classes?.length">
                <span class="tag-danger" *ngFor="let dc of activeThreatIntel?.exposed_data_classes | slice:0:6">{{ dc }}</span>
              </div>

              <div class="mini-list" *ngIf="activeThreatIntel?.breach_details?.length">
                <div class="mini-row" *ngFor="let bd of activeThreatIntel?.breach_details | slice:0:3">
                  <strong>🔓 {{ bd.name }}</strong>
                  <span>{{ bd.date || bd.source_engine }}</span>
                </div>
              </div>

              <button type="button" class="btn-syn-jump" (click)="activeTab = 'breaches'">
                <span>Ver Onde Vazou &amp; Como Consultar ({{ activeThreatIntel?.verification_portals?.length || 7 }} Portais)</span>
                <app-icon name="arrow-right" [size]="13"></app-icon>
              </button>
            </div>

            <!-- Síntese 2: Contas, Identidades & Sócios Descobertos -->
            <div class="syn-card">
              <div class="syn-head">
                <div class="syn-title">
                  <app-icon name="users" [size]="15" customClass="text-cyan"></app-icon>
                  <h4>Principais Vínculos &amp; Contas</h4>
                </div>
                <span class="pill-mini">{{ getTotalConfirmedAccounts() }} ativos</span>
              </div>

              <div class="mini-list" *ngIf="getTopDiscoveredLinks().length > 0; else noTopLinks">
                <div class="mini-row" *ngFor="let item of getTopDiscoveredLinks()">
                  <div class="mr-left">
                    <span class="mr-cat">{{ item.badge }}</span>
                    <strong class="mr-label">{{ item.label }}</strong>
                  </div>
                  <div class="mr-actions">
                    <button type="button" class="btn-mini-act" (click)="pivotToTarget(item.pivot, true)" title="Expandir no grafo">⚡</button>
                    <a *ngIf="item.url" [href]="item.url" target="_blank" rel="noopener noreferrer" class="btn-mini-act" title="Abrir link externo">↗</a>
                  </div>
                </div>
              </div>
              <ng-template #noTopLinks>
                <p class="syn-desc">Nenhuma conta social ou quadro societário direto retornado para este formato de identificador.</p>
              </ng-template>

              <button
                type="button"
                class="btn-syn-jump"
                (click)="activeTab = omniResult.corporate_intelligence?.qsa?.length ? 'corporate' : 'identity'">
                <span>Explorar Identidade &amp; Quadro Societário</span>
                <app-icon name="arrow-right" [size]="13"></app-icon>
              </button>
            </div>

            <!-- Síntese 3: Infraestrutura, Cripto, Forense & Menções -->
            <div class="syn-card">
              <div class="syn-head">
                <div class="syn-title">
                  <app-icon name="cpu" [size]="15" customClass="text-emerald"></app-icon>
                  <h4>Superfície Técnica &amp; Dorks</h4>
                </div>
                <span class="pill-mini">{{ omniResult.transforms_executed.length }} transforms</span>
              </div>

              <div class="mini-list">
                <div class="mini-row" *ngIf="omniResult.domain_intelligence as dom">
                  <span>Domínio / HTTP OWASP</span>
                  <strong>{{ dom.domain }} (Grade {{ dom.http_security?.security_grade || 'N/A' }})</strong>
                </div>
                <div class="mini-row" *ngIf="omniResult.subdomains?.total_unique">
                  <span>Subdomínios (crt.sh)</span>
                  <strong>{{ omniResult.subdomains?.total_unique }} encontrados</strong>
                </div>
                <div class="mini-row" *ngIf="omniResult.ip_threat_intelligence as ipt">
                  <span>Shodan InternetDB</span>
                  <strong>{{ ipt.total_open_ports }} portas • {{ ipt.total_vulns }} CVEs</strong>
                </div>
                <div class="mini-row" *ngIf="omniResult.ip_geo_intelligence as ipg">
                  <span>Rede / Operadora</span>
                  <strong>{{ ipg.asn || 'IP' }} • {{ ipg.org || ipg.country }}</strong>
                </div>
                <div class="mini-row" *ngIf="omniResult.crypto_intelligence as cr">
                  <span>Carteira {{ cr.blockchain | uppercase }}</span>
                  <strong>{{ cr.balance ?? 'N/A' }} {{ cr.unit }} ({{ cr.tx_count ?? 0 }} TXs)</strong>
                </div>
                <div class="mini-row" *ngIf="omniResult.cve_intelligence as cv">
                  <span>Vulnerabilidade {{ cv.cve }}</span>
                  <strong class="text-rose">CVSS {{ cv.cvss_score ?? 'N/A' }} • EPSS {{ cv.epss_probability_pct ?? 0 }}%</strong>
                </div>
                <div class="mini-row" *ngIf="omniResult.file_forensics as ff">
                  <span>Perícia de Arquivo</span>
                  <strong>{{ ff.magic.label }} • {{ ff.iocs.total_entities }} IOCs</strong>
                </div>
                <div class="mini-row">
                  <span>Menções Web &amp; Dorks</span>
                  <strong>{{ omniResult.total_web_mentions }} resultado(s)</strong>
                </div>
              </div>

              <button
                type="button"
                class="btn-syn-jump"
                (click)="activeTab = (omniResult.file_forensics || omniResult.bulk_intelligence) ? 'forensics' : 'infra'">
                <span>Inspecionar Dados Técnicos &amp; Evidências</span>
                <app-icon name="arrow-right" [size]="13"></app-icon>
              </button>
            </div>
          </div>
        </section>

        <!-- ===================================================================
             PERSPECTIVA 2: CENTRAL DE DATA BREACHES, STEALERS & ONDE CONSULTAR
             (TAMBÉM EXIBIDA QUANDO O USUÁRIO RODA BUSCA STANDALONE DE BREACH!)
             =================================================================== -->
        <section class="perspective-pane" *ngIf="activeTab === 'breaches' || (!omniResult && standaloneBreachResult)">
          <ng-container *ngIf="activeThreatIntel as ti">
            <!-- Barra de Re-Consulta Direta na Própria Aba -->
            <form class="inline-breach-bar" (ngSubmit)="runStandaloneBreachLookup()" novalidate>
              <div class="ibb-label">
                <app-icon name="shield" [size]="15" customClass="text-rose"></app-icon>
                <span>Auditar outro e-mail, username ou domínio:</span>
              </div>
              <input
                type="text"
                name="inlineBreachTarget"
                class="bp-input"
                [(ngModel)]="breachTargetInput"
                placeholder="Digite outro e-mail, &#64;username ou domínio para checar vazamentos..."
              />
              <button type="submit" class="btn-breach-run" [disabled]="isLoadingBreachCheck || !breachTargetInput.trim()">
                <span>{{ isLoadingBreachCheck ? 'Consultando...' : 'Auditar Vazamentos' }}</span>
              </button>
            </form>

            <!-- A. BANNER DE VEREDITO CLARO: TEVE DATA BREACH? -->
            <div class="breach-verdict-hero" [class.has-breach]="totalBreachSignals > 0" [class.clean-breach]="totalBreachSignals === 0">
              <div class="bvh-left">
                <div class="bvh-eyebrow">
                  <span class="verdict-pill" [class.vp-danger]="totalBreachSignals > 0" [class.vp-clean]="totalBreachSignals === 0">
                    {{ totalBreachSignals > 0 ? '🚨 EXPOSIÇÃO DETECTADA' : '✓ NENHUM VAZAMENTO EM APIS PÚBLICAS' }}
                  </span>
                  <span class="pill-mini">Alvo: {{ ti.target }} ({{ ti.entity_type | uppercase }})</span>
                  <span class="pill-mini">Score de Risco: {{ ti.risk_score || 0 }}/100 ({{ ti.risk_level }})</span>
                </div>

                <h3 class="bvh-title" *ngIf="totalBreachSignals > 0">
                  Confirmamos {{ ti.breaches_found }} incidente(s) de Data Breach, {{ ti.stealers_found }} infecção(ões) por Malware Infostealer e {{ ti.combo_exposures_count || 0 }} registro(s) em Combo-Lists.
                </h3>
                <h3 class="bvh-title" *ngIf="totalBreachSignals === 0">
                  O identificador "{{ ti.target }}" não retornou vazamentos diretos nas bases abertas consultadas automaticamente.
                </h3>

                <p class="bvh-sub">
                  Abaixo você confere <strong>exatamente quais fontes foram auditadas</strong>, <strong>onde e quando cada vazamento ocorreu</strong>, <strong>quais dados foram expostos</strong> e os <strong>links diretos pré-preenchidos</strong> para consulta profunda em bases restritas (Have I Been Pwned, IntelX, DeHashed, HudsonRock e GitHub).
                </p>

                <div class="tag-cloud mt-2" *ngIf="ti.exposed_data_classes?.length">
                  <span class="strip-label">Dados Expostos Confirmados:</span>
                  <span class="tag-danger" *ngFor="let dc of ti.exposed_data_classes">{{ dc }}</span>
                </div>
              </div>

              <div class="bvh-stats">
                <div class="bvh-stat-box">
                  <strong>{{ ti.breaches_found }}</strong>
                  <span>Breaches</span>
                </div>
                <div class="bvh-stat-box">
                  <strong>{{ ti.stealers_found }}</strong>
                  <span>Infostealers</span>
                </div>
                <div class="bvh-stat-box">
                  <strong>{{ ti.combo_exposures_count || 0 }}</strong>
                  <span>Combos</span>
                </div>
              </div>
            </div>

            <!-- B. FONTES AUDITADAS AUTOMATICAMENTE (TRANSPARÊNCIA TOTAL) -->
            <div class="panel-card" *ngIf="ti.sources_audited?.length">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="activity" [size]="16" customClass="text-cyan"></app-icon> Telemetria das Bases Auditadas Automaticamente</h3>
                  <small>Status em tempo real de cada motor público de Threat Intelligence consultado pelo Argos.</small>
                </div>
              </div>

              <div class="data-table-wrap">
                <table class="argos-table">
                  <thead>
                    <tr>
                      <th>Motor / Fonte de Vazamento</th>
                      <th>Status da Consulta</th>
                      <th>Registros</th>
                      <th>Diagnóstico Técnico</th>
                      <th>Validação &amp; Prova Bruta</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr *ngFor="let src of ti.sources_audited">
                      <td><strong>{{ src.engine }}</strong></td>
                      <td>
                        <span
                          class="status-pill"
                          [class.st-hit]="src.status === 'hit'"
                          [class.st-clean]="src.status === 'clean' || src.status === 'checked'"
                          [class.st-warn]="src.status === 'unavailable'">
                          {{ src.status === 'hit' ? 'VAZAMENTO ENCONTRADO' : (src.status === 'unavailable' ? 'RATE-LIMIT / OFFLINE' : 'LIMPO / SEM HIT') }}
                        </span>
                      </td>
                      <td><code>{{ src.hits }}</code></td>
                      <td>{{ src.detail }}</td>
                      <td>
                        <div class="kv-inline-act">
                          <a
                            *ngIf="src.proof_url"
                            [href]="src.proof_url"
                            target="_blank"
                            rel="noopener noreferrer"
                            class="btn-mini-act"
                            title="Abrir resposta JSON oficial diretamente na API da fonte para auditar a prova bruta">
                            JSON Oficial ↗
                          </a>
                          <a
                            *ngIf="src.portal_url"
                            [href]="src.portal_url"
                            target="_blank"
                            rel="noopener noreferrer"
                            class="btn-mini-act"
                            title="Abrir portal oficial para validação cruzada">
                            Portal Web ↗
                          </a>
                        </div>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>

            <!-- B2. EVIDÊNCIAS DETALHADAS DE INFOSTEALERS EM DOMÍNIO CORPORATIVO (HUDSONROCK) -->
            <div class="panel-card border-danger" *ngIf="ti.domain_stealer_intel as dsi">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="alert-triangle" [size]="16" customClass="text-rose"></app-icon> Detalhamento Forense das {{ dsi.total_compromised | number }} Credenciais Comprometidas (HudsonRock)</h3>
                  <small>Evidências extraídas de logs reais de malwares ladrões de senha (Infostealers) associados ao domínio <strong>{{ ti.target }}</strong>.</small>
                </div>
                <a [href]="dsi.raw_api_proof_url" target="_blank" rel="noopener noreferrer" class="btn-export">
                  <span>Inspecionar Prova JSON Oficial ↗</span>
                </a>
              </div>

              <!-- KPIs de Exposição Corporativa -->
              <div class="kv-strip-grid">
                <div class="kv-cell">
                  <span>Funcionários Infectados</span>
                  <strong class="text-rose">{{ dsi.employees_compromised | number }} contas</strong>
                </div>
                <div class="kv-cell">
                  <span>Usuários / Clientes</span>
                  <strong class="text-amber">{{ dsi.users_compromised | number }} contas</strong>
                </div>
                <div class="kv-cell">
                  <span>Terceiros / Fornecedores</span>
                  <strong>{{ dsi.third_parties_compromised | number }} contas</strong>
                </div>
                <div class="kv-cell" *ngIf="dsi.last_employee_compromised">
                  <span>Último Funcionário Infectado</span>
                  <strong class="text-rose">{{ dsi.last_employee_compromised }}</strong>
                </div>
                <div class="kv-cell" *ngIf="dsi.weak_employee_passwords_pct !== null && dsi.weak_employee_passwords_pct !== undefined">
                  <span>Senhas Corporativas Fracas</span>
                  <strong class="text-rose">{{ dsi.weak_employee_passwords_pct }}% fracas</strong>
                </div>
              </div>

              <!-- Famílias de Malware Detectadas -->
              <div class="tag-cloud" *ngIf="dsi.stealer_families.length">
                <span class="strip-label">Malwares Ladrões Identificados:</span>
                <span class="tag-danger" *ngFor="let mf of dsi.stealer_families">
                  🦠 {{ mf.family }}: {{ mf.count | number }}
                </span>
              </div>

              <!-- Tabela de Sistemas e URLs de Login onde as Senhas Foram Roubadas -->
              <div *ngIf="dsi.employees_urls.length || dsi.clients_urls.length">
                <h4 class="sub-table-title">URLs e Portais Internos/SSO Onde as Credenciais Foram Capturadas</h4>
                <div class="data-table-wrap">
                  <table class="argos-table">
                    <thead>
                      <tr>
                        <th>Perfil</th>
                        <th>Endpoint / Portal de Autenticação Afetado</th>
                        <th>Ocorrências em Logs</th>
                        <th>Ações de Validação</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr *ngFor="let eu of dsi.employees_urls">
                        <td><span class="status-pill st-hit">{{ eu.type }}</span></td>
                        <td><code>{{ eu.url }}</code></td>
                        <td><strong>{{ eu.occurrence }}x</strong></td>
                        <td>
                          <div class="kv-inline-act">
                            <button type="button" class="btn-mini-pivot" (click)="pivotToTarget(eu.url, true)">⚡ Pivotar URL</button>
                            <a [href]="eu.url" target="_blank" rel="noopener noreferrer" class="btn-mini-act">Testar Portal ↗</a>
                          </div>
                        </td>
                      </tr>
                      <tr *ngFor="let cu of dsi.clients_urls | slice:0:8">
                        <td><span class="status-pill st-warn">{{ cu.type }}</span></td>
                        <td><code>{{ cu.url }}</code></td>
                        <td><strong>{{ cu.occurrence }}x</strong></td>
                        <td>
                          <div class="kv-inline-act">
                            <button type="button" class="btn-mini-pivot" (click)="pivotToTarget(cu.url, true)">⚡ Pivotar URL</button>
                          </div>
                        </td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </div>

              <!-- Ecossistema SaaS / Terceiros Vinculados nos Mesmos Logs -->
              <div class="tag-cloud" *ngIf="dsi.third_party_domains.length">
                <span class="strip-label">Domínios SaaS / Terceiros nos Mesmos Hosts:</span>
                <span class="piv-pill" *ngFor="let td of dsi.third_party_domains">
                  <code>{{ td.domain }} ({{ td.occurrence }})</code>
                  <button type="button" (click)="pivotToTarget(td.domain, true)" title="Pivotar domínio terceiro">⚡</button>
                </span>
              </div>
            </div>

            <!-- C. ONDE VAZOU? LINHA DO TEMPO DETALHADA DE INCIDENTES (BREACH DETAILS) -->
            <div class="panel-card" *ngIf="ti.breach_details?.length">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="database" [size]="16" customClass="text-rose"></app-icon> Onde Vazou? Incidentes Corporativos Identificados ({{ ti.breach_details?.length }})</h3>
                  <small>Detalhamento por plataforma afetada, período do incidente, risco de senha e classes de dados comprometidos.</small>
                </div>
              </div>

              <div class="breach-incidents-grid">
                <article class="breach-incident-card" *ngFor="let bd of ti.breach_details">
                  <div class="bic-top">
                    <div>
                      <h4 class="bic-name">🔓 {{ bd.name }}</h4>
                      <span class="bic-domain" *ngIf="bd.domain">{{ bd.domain }} • {{ bd.industry }}</span>
                    </div>
                    <div class="bic-badges">
                      <span class="pill-mini" *ngIf="bd.date">📅 {{ bd.date }}</span>
                      <span class="pill-mini">{{ bd.source_engine }}</span>
                    </div>
                  </div>

                  <p class="bic-desc" *ngIf="bd.description">{{ bd.description }}</p>

                  <div class="bic-meta-row">
                    <span *ngIf="bd.records_count">Contas no dump: <strong>{{ bd.records_count | number }}</strong></span>
                    <span *ngIf="bd.password_risk && bd.password_risk !== 'unknown'">
                      Risco de Senha: <strong class="text-rose">{{ bd.password_risk | uppercase }}</strong>
                    </span>
                  </div>

                  <div class="tag-cloud" *ngIf="bd.data_classes?.length">
                    <span class="tag-danger" *ngFor="let dc of bd.data_classes">{{ dc }}</span>
                  </div>

                  <div class="bic-actions" *ngIf="bd.domain">
                    <button type="button" class="btn-mini-pivot" (click)="pivotToTarget(bd.domain, true)">
                      ⚡ Investigar Domínio {{ bd.domain }}
                    </button>
                  </div>
                </article>
              </div>
            </div>

            <!-- D. LOGS DE MALWARE INFOSTEALER & AMOSTRAS MASCARADAS DE COMBO-LISTS -->
            <div class="two-col-grid" *ngIf="ti.stealers?.length || ti.combo_samples?.length">
              <!-- Infostealers -->
              <div class="panel-card border-danger" *ngIf="ti.stealers?.length">
                <div class="panel-head">
                  <div>
                    <h3><app-icon name="alert-triangle" [size]="16" customClass="text-rose"></app-icon> Máquinas Infectadas por Infostealer ({{ ti.stealers.length }})</h3>
                    <small>Malwares ladrões de sessão/cookies detectados pelo HudsonRock Cavalier.</small>
                  </div>
                </div>
                <div class="mini-list">
                  <div class="stealer-card" *ngFor="let st of ti.stealers">
                    <div class="sc-top">
                      <strong>💻 {{ st.computer_name }} ({{ st.operating_system }})</strong>
                      <span class="tag-danger">{{ st.date_compromised | slice:0:10 }}</span>
                    </div>
                    <div class="sc-meta">
                      <span>Malware: <code>{{ st.malware_path }}</code></span>
                      <span *ngIf="st.ip">IP: <code>{{ st.ip }}</code></span>
                      <span>Credenciais Corp/User: <strong>{{ st.total_corporate_services }} / {{ st.total_user_services }}</strong></span>
                    </div>
                  </div>
                </div>
              </div>

              <!-- Combo Samples (Mascaradas conforme OWASP/AppSec) -->
              <div class="panel-card" *ngIf="ti.combo_samples?.length">
                <div class="panel-head">
                  <div>
                    <h3><app-icon name="key" [size]="16" customClass="text-amber"></app-icon> Registros em Combo-Lists ({{ ti.combo_exposures_count }})</h3>
                    <small>Credenciais parciais mascaradas localizadas em compilações públicas de vazamentos (COMB).</small>
                  </div>
                </div>
                <div class="data-table-wrap">
                  <table class="argos-table">
                    <thead>
                      <tr>
                        <th>Identidade Encontrada</th>
                        <th>Credencial Vazada (Mascarada)</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr *ngFor="let cs of ti.combo_samples">
                        <td><code>{{ cs.identity }}</code></td>
                        <td><code class="text-rose">{{ cs.masked_credential }}</code></td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </div>
            </div>

            <!-- E. AUDITORIA K-ANONYMITY DE SENHA DIRETO NA CENTRAL -->
            <div class="panel-card">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="lock" [size]="16" customClass="text-amber"></app-icon> Verificar se uma Senha Específica Vazou (HIBP k-Anonymity)</h3>
                  <small>Teste qualquer senha suspeita com segurança criptográfica: apenas os 5 primeiros dígitos do hash SHA-1 saem da sua máquina.</small>
                </div>
              </div>
              <form class="bp-input-row" (ngSubmit)="runPwnedPasswordAudit()" novalidate>
                <input
                  [type]="showPasswordPlain ? 'text' : 'password'"
                  name="hubPwdInput"
                  class="bp-input"
                  [(ngModel)]="pwnedPasswordInput"
                  placeholder="Digite uma senha ou hash SHA-1 para checar nos +900 milhões de vazamentos do HIBP..."
                  autocomplete="off"
                />
                <button type="button" class="btn-eye-toggle" (click)="showPasswordPlain = !showPasswordPlain" aria-label="Mostrar ou ocultar senha">
                  <app-icon name="eye" [size]="14"></app-icon>
                </button>
                <button type="submit" class="btn-pwd-run" [disabled]="isLoadingPasswordCheck || !pwnedPasswordInput.trim()">
                  <span>{{ isLoadingPasswordCheck ? 'Consultando HIBP...' : 'Checar Senha Agora' }}</span>
                </button>
              </form>
              <div
                *ngIf="passwordCheckResult as pwr"
                class="pwd-result-banner mt-2"
                [class.pwned]="pwr.is_pwned"
                [class.safe]="pwr.status === 'success' && !pwr.is_pwned">
                <div class="pwd-res-main">
                  <strong>{{ pwr.is_pwned ? '🚨 COMPROMETIDA!' : '✓ NÃO CONSTA EM VAZAMENTOS CONHECIDOS' }}</strong>
                  <span>{{ pwr.verdict || pwr.error }}</span>
                </div>
                <code class="pwd-hash-tag" *ngIf="pwr.sha1_masked">SHA-1: {{ pwr.sha1_masked }}</code>
              </div>
            </div>

            <!-- F. COMO E ONDE CONSULTAR MAIS FUNDO (7 PORTAIS OFICIAIS PRÉ-PREENCHIDOS) -->
            <div class="panel-card" *ngIf="ti.verification_portals?.length">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="compass" [size]="16" customClass="text-cyan"></app-icon> Onde e Como Consultar Vazamentos Profundos (Portais Diretos)</h3>
                  <small>Algumas bases exigem verificação humana ou licença dedicada. Clique em qualquer portal abaixo para abrir a busca já pré-preenchida para "{{ ti.target }}".</small>
                </div>
              </div>

              <div class="portals-grid">
                <div class="portal-card" *ngFor="let p of ti.verification_portals">
                  <div class="pc-top">
                    <span class="pc-cat">{{ p.category }}</span>
                    <h4>{{ p.name }}</h4>
                  </div>
                  <p class="pc-how">{{ p.how_to_use }}</p>
                  <a [href]="p.url" target="_blank" rel="noopener noreferrer" class="btn-portal-launch">
                    <span>Consultar em {{ p.name }}</span>
                    <app-icon name="external-link" [size]="13"></app-icon>
                  </a>
                </div>
              </div>
            </div>
          </ng-container>
        </section>

        <!-- ===================================================================
             PERSPECTIVA 3: IDENTIDADE, E-MAIL, TELEFONE & PEGADA DIGITAL (100+ REDES)
             =================================================================== -->
        <section class="perspective-pane" *ngIf="omniResult && activeTab === 'identity'">
          <!-- Identidade Profunda: Commits GitHub, Perfis Reais (Bio/Avatar) & Provas Keybase/Gravatar -->
          <ng-container *ngIf="omniResult.identity_deep_intelligence as idp">
            <!-- E-mails Ocultos Revelados em Commits Públicos -->
            <div class="panel-card border-danger" *ngIf="idp.commit_emails.length">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="terminal" [size]="16" customClass="text-rose"></app-icon> E-mails Revelados em Commits Públicos Git ({{ idp.commit_emails.length }})</h3>
                  <small>Endereços extraídos diretamente de metadados de autoria de commits (GitHub Commit Miner).</small>
                </div>
              </div>
              <div class="data-table-wrap">
                <table class="argos-table">
                  <thead>
                    <tr>
                      <th>E-mail Encontrado</th>
                      <th>Nome no Git Config</th>
                      <th>Repositório / Origem</th>
                      <th>Ações Táticas</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr *ngFor="let ce of idp.commit_emails">
                      <td><code class="text-amber">{{ ce.email }}</code></td>
                      <td><strong>{{ ce.name || '—' }}</strong></td>
                      <td>{{ ce.source }}</td>
                      <td>
                        <div class="kv-inline-act">
                          <button type="button" class="btn-mini-pivot" (click)="pivotToTarget(ce.email, true)">⚡ Expandir no Grafo</button>
                          <button type="button" class="btn-mini-pivot" (click)="onGraphBreachInspect(ce.email)">🔍 Checar Leaks</button>
                        </div>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>

            <!-- Perfis Enriquecidos (Avatar, Nome Real, Bio, Localização, Seguidores) -->
            <div class="panel-card" *ngIf="idp.profiles_extracted.length">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="user" [size]="16" customClass="text-cyan"></app-icon> Perfis Enriquecidos (Extração Real de Bio, Localização &amp; Métricas)</h3>
                  <small>Dados extraídos diretamente das APIs abertas do GitHub, Gravatar JSON, Keybase, Bluesky ATProto, Reddit e Hacker News.</small>
                </div>
              </div>
              <div class="breach-incidents-grid">
                <div class="sub-box" *ngFor="let pr of idp.profiles_extracted">
                  <div class="sc-top">
                    <div style="display:flex;align-items:center;gap:0.55rem;">
                      <img *ngIf="pr.avatar_url" [src]="pr.avatar_url" alt="" style="width:34px;height:34px;border-radius:50%;object-fit:cover;border:1px solid rgba(56,189,248,0.4);" />
                      <div>
                        <strong>{{ pr.display_name || pr.handle }}</strong>
                        <span class="bic-domain" style="display:block;">{{ pr.platform }} • &#64;{{ pr.handle }}</span>
                      </div>
                    </div>
                    <a [href]="pr.profile_url" target="_blank" rel="noopener noreferrer" class="btn-mini-act">Abrir ↗</a>
                  </div>
                  <p class="syn-desc mt-1" *ngIf="pr.bio">{{ pr.bio }}</p>
                  <div class="sc-meta">
                    <span *ngIf="pr.location">📍 {{ pr.location }}</span>
                    <span *ngIf="pr.company">🏢 {{ pr.company }}</span>
                    <span *ngIf="pr.followers !== null && pr.followers !== undefined">👥 {{ pr.followers | number }} seg/karma</span>
                    <span *ngIf="pr.repos_or_posts !== null && pr.repos_or_posts !== undefined">📦 {{ pr.repos_or_posts }} pub/repos</span>
                    <span *ngIf="pr.created_at">📅 Desde {{ pr.created_at }}</span>
                  </div>
                </div>
              </div>
            </div>

            <!-- Provas Criptográficas & Contas Verificadas (Keybase / Gravatar / WebFinger) -->
            <div class="panel-card" *ngIf="idp.verified_proofs.length">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="check-circle" [size]="16" customClass="text-emerald"></app-icon> Vínculos Verificados &amp; Provas Criptográficas ({{ idp.verified_proofs.length }})</h3>
                  <small>Identidades cruzadas com prova pública verificada (Keybase Proofs, Gravatar Accounts &amp; WebFinger).</small>
                </div>
              </div>
              <div class="tag-cloud">
                <span class="piv-pill" *ngFor="let vp of idp.verified_proofs">
                  <strong>{{ vp.platform }}:</strong>
                  <a *ngIf="vp.url" [href]="vp.url" target="_blank" rel="noopener noreferrer">{{ vp.identity }} ↗</a>
                  <span *ngIf="!vp.url">{{ vp.identity }}</span>
                  <button type="button" (click)="pivotToTarget(vp.identity, true)" title="Pivotar vínculo">⚡</button>
                </span>
              </div>
            </div>
          </ng-container>

          <!-- E-mail Intelligence -->
          <div class="panel-card" *ngIf="omniResult.email_intelligence as em">
            <div class="panel-head">
              <div>
                <h3><app-icon name="mail" [size]="16" customClass="text-amber"></app-icon> Inteligência Passiva de E-mail: {{ em.email }}</h3>
                <small>Provedor MX, autenticação anti-spoofing (SPF/DMARC), e-mail descartável e contas vinculadas.</small>
              </div>
              <span class="pill-mini" *ngIf="em.email_hash_md5">MD5 Gravatar: {{ em.email_hash_md5 }}</span>
            </div>

            <div class="kv-strip-grid mb-3">
              <div class="kv-cell">
                <span>Provedor de E-mail</span>
                <strong>{{ em.mail_provider || 'Não identificado' }}</strong>
              </div>
              <div class="kv-cell">
                <span>Servidores MX Válidos</span>
                <strong [class.text-emerald]="em.has_valid_mx" [class.text-rose]="em.has_valid_mx === false">
                  {{ em.has_valid_mx ? '✓ Ativo (' + (em.mx_records?.length || 0) + ' MX)' : 'Sem MX' }}
                </strong>
              </div>
              <div class="kv-cell">
                <span>Domínio Temporário / Descartável</span>
                <strong [class.text-rose]="em.is_disposable" [class.text-emerald]="!em.is_disposable">
                  {{ em.is_disposable ? '⚠️ SIM (Burner)' : '✓ Não (Padrão)' }}
                </strong>
              </div>
              <div class="kv-cell" *ngIf="em.email_security as es">
                <span>SPF / DMARC</span>
                <strong>SPF: {{ es['has_spf'] ? '✓' : '✕' }} • DMARC: {{ (es['dmarc_policy'] || 'none') | uppercase }}</strong>
              </div>
            </div>

            <div class="accounts-compact-grid">
              <div class="acc-chip-card" *ngFor="let item of em.all_results" [class.confirmed]="item.exists">
                <div class="acc-row-top">
                  <strong>{{ item.service }}</strong>
                  <span class="status-pill" [class.st-clean]="item.exists">{{ item.exists ? 'CONFIRMADO' : 'AUSENTE' }}</span>
                </div>
                <small>{{ item.indicator }}</small>
                <a *ngIf="item.url" [href]="item.url" target="_blank" rel="noopener noreferrer" class="acc-ext-link">Abrir Perfil ↗</a>
              </div>
            </div>
          </div>

          <!-- Phone Intelligence -->
          <div class="panel-card" *ngIf="omniResult.phone_intelligence as ph">
            <div class="panel-head">
              <div>
                <h3><app-icon name="phone" [size]="16" customClass="text-emerald"></app-icon> Inteligência Telefônica &amp; Mensageria: {{ ph.formatted }}</h3>
                <small>Normalização internacional E.164, operadora, DDD/região e links diretos de verificação.</small>
              </div>
              <span class="pill-mini">{{ ph.line_type }}</span>
            </div>

            <div class="kv-strip-grid mb-3">
              <div class="kv-cell"><span>Formato E.164</span><code>{{ ph.e164 }}</code></div>
              <div class="kv-cell"><span>País / DDI</span><strong>{{ ph.country }} (+{{ ph.country_code }})</strong></div>
              <div class="kv-cell" *ngIf="ph.ddd || ph.region"><span>DDD / Região</span><strong>{{ ph.ddd ? '(' + ph.ddd + ') ' : '' }}{{ ph.region }}</strong></div>
              <div class="kv-cell" *ngIf="ph.carrier"><span>Operadora</span><strong>{{ ph.carrier }}</strong></div>
            </div>

            <div class="accounts-compact-grid">
              <div class="acc-chip-card confirmed" *ngFor="let ch of ph.channels">
                <div class="acc-row-top">
                  <strong>{{ ch.service }}</strong>
                  <a *ngIf="ch.url" [href]="ch.url" target="_blank" rel="noopener noreferrer" class="acc-ext-link">Abrir Canal ↗</a>
                </div>
                <small>{{ ch.indicator }}</small>
              </div>
            </div>
          </div>

          <!-- Bio Links -->
          <div class="panel-card" *ngIf="omniResult.bio_intelligence as bio">
            <div class="panel-head" *ngIf="bio.socials.length || hasAnyTrackers(bio)">
              <h3><app-icon name="external-link" [size]="16" customClass="text-cyan"></app-icon> Links &amp; Rastreadores Extraídos da Bio ({{ bio.final_url || bio.original_url }})</h3>
            </div>
            <div class="tag-cloud" *ngIf="bio.socials.length">
              <span class="piv-pill" *ngFor="let s of bio.socials">
                <a [href]="s.url" target="_blank" rel="noopener noreferrer">{{ s.platform | uppercase }}: {{ s.handle || s.url }} ↗</a>
                <button type="button" (click)="pivotToTarget(s.handle || s.url, true)" title="Pivotar">⚡</button>
              </span>
            </div>
            <div class="tag-cloud mt-2" *ngIf="hasAnyTrackers(bio)">
              <span class="pill-mini" *ngFor="let t of getTrackerPills(bio)">{{ t }}</span>
            </div>
          </div>

          <!-- 100+ Platforms Digital Footprint -->
          <div class="panel-card" *ngIf="omniResult.digital_footprint as fp">
            <div class="panel-head">
              <div>
                <h3><app-icon name="users" [size]="16" customClass="text-cyan"></app-icon> Pegada Digital Multi-Plataforma: &#64;{{ fp.username }}</h3>
                <small>{{ fp.total_found }} perfis confirmados em {{ fp.total_checked }} redes auditadas.</small>
              </div>

              <div class="fp-controls">
                <input
                  type="text"
                  class="bp-input mini-search"
                  [(ngModel)]="footprintSearchQuery"
                  placeholder="Filtrar plataforma..."
                  aria-label="Filtrar plataforma social"
                />
                <button
                  type="button"
                  class="preset-chip"
                  [class.active]="onlyConfirmedFootprint"
                  (click)="onlyConfirmedFootprint = !onlyConfirmedFootprint">
                  {{ onlyConfirmedFootprint ? '✓ Só Confirmadas' : 'Todas (' + fp.total_checked + ')' }}
                </button>
                <select class="add-select-mini" [(ngModel)]="selectedCategory" aria-label="Categoria de plataforma">
                  <option value="all">Todas Categorias</option>
                  <option value="tech">Dev &amp; Tech</option>
                  <option value="social">Redes Sociais</option>
                  <option value="streaming">Streaming &amp; Jogos</option>
                  <option value="business">Negócios</option>
                </select>
                <button type="button" class="btn-export" (click)="exportFootprintCsv()">CSV</button>
              </div>
            </div>

            <div class="accounts-compact-grid">
              <div
                *ngFor="let acc of getFilteredFootprintAccounts()"
                class="acc-chip-card"
                [class.confirmed]="acc.exists">
                <div class="acc-row-top">
                  <strong>{{ acc.name }}</strong>
                  <span class="status-pill" [class.st-clean]="acc.exists">{{ acc.exists ? 'ATIVO' : 'LIVRE' }}</span>
                </div>
                <small *ngIf="acc.page_title" style="color:#cbd5e1;font-size:0.67rem;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;" [title]="acc.page_title">
                  {{ acc.page_title }}
                </small>
                <div class="acc-row-foot">
                  <small>{{ acc.category }}</small>
                  <a *ngIf="acc.url && acc.exists" [href]="acc.url" target="_blank" rel="noopener noreferrer" class="acc-ext-link">Acessar ↗</a>
                </div>
              </div>
            </div>
          </div>

          <div class="empty-perspective" *ngIf="!omniResult.email_intelligence && !omniResult.phone_intelligence && !omniResult.digital_footprint && !omniResult.bio_intelligence">
            Nenhum dado de conta social, telefone ou e-mail aplicável a este tipo de alvo ({{ omniResult.entity_label }}).
          </div>
        </section>

        <!-- ===================================================================
             PERSPECTIVA 4: CORPORATIVO, CNPJ / QSA & RDAP REGISTRO.BR
             =================================================================== -->
        <section class="perspective-pane" *ngIf="omniResult && activeTab === 'corporate'">
          <!-- RDAP Titularidade -->
          <div class="panel-card" *ngIf="omniResult.rdap_intelligence as rdap">
            <ng-container *ngIf="rdap.status === 'success'">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="globe" [size]="16" customClass="text-emerald"></app-icon> Registro Oficial RDAP / WHOIS: {{ rdap.domain }}</h3>
                  <small>Dados diretos de titularidade registral (NIC.br / IANA RDAP).</small>
                </div>
              </div>
              <div class="kv-strip-grid">
                <div class="kv-cell" *ngIf="rdap.owner_name"><span>Titular / Razão Social</span><strong>{{ rdap.owner_name }}</strong></div>
                <div class="kv-cell" *ngIf="rdap.owner_document">
                  <span>Documento Titular</span>
                  <div class="kv-inline-act">
                    <code>{{ rdap.owner_document }}</code>
                    <button *ngIf="rdap.owner_cnpj_digits" type="button" class="btn-mini-pivot" (click)="pivotToTarget(rdap.owner_cnpj_digits, true)">
                      ⚡ Pivotar CNPJ
                    </button>
                  </div>
                </div>
                <div class="kv-cell" *ngIf="rdap.owner_email">
                  <span>E-mail Responsável</span>
                  <div class="kv-inline-act">
                    <code>{{ rdap.owner_email }}</code>
                    <button type="button" class="btn-mini-pivot" (click)="onGraphBreachInspect(rdap.owner_email)">🔍 Checar Leaks</button>
                  </div>
                </div>
                <div class="kv-cell" *ngIf="rdap.created_at">
                  <span>Criação / Expiração</span>
                  <strong>{{ rdap.created_at | slice:0:10 }} → {{ rdap.expires_at | slice:0:10 }}</strong>
                </div>
              </div>
            </ng-container>
          </div>

          <!-- CNPJ & QSA -->
          <div class="panel-card" *ngIf="omniResult.corporate_intelligence as corp">
            <ng-container *ngIf="corp.status === 'success'">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="briefcase" [size]="16" customClass="text-purple"></app-icon> Ficha Cadastral Receita Federal: {{ corp.razao_social }}</h3>
                  <small>CNPJ {{ corp.formatted_cnpj }} {{ corp.nome_fantasia ? '• Fantasia: ' + corp.nome_fantasia : '' }}</small>
                </div>
                <span class="status-pill st-clean">{{ corp.situacao_cadastral }}</span>
              </div>

              <div class="kv-strip-grid mb-3">
                <div class="kv-cell"><span>Capital Social</span><strong>R$ {{ corp.capital_social | number:'1.2-2' }}</strong></div>
                <div class="kv-cell"><span>Abertura / Porte</span><strong>{{ corp.data_inicio_atividade || 'N/A' }} • {{ corp.porte || 'N/A' }}</strong></div>
                <div class="kv-cell"><span>CNAE Principal</span><strong>{{ corp.cnae_principal || 'Não informado' }}</strong></div>
                <div class="kv-cell"><span>Natureza Jurídica</span><strong>{{ corp.natureza_juridica || 'N/A' }}</strong></div>
                <div class="kv-cell" *ngIf="corp.endereco?.full_address"><span>Sede Fiscal</span><strong>{{ corp.endereco?.full_address }}</strong></div>
                <div class="kv-cell" *ngIf="corp.email || corp.telefones?.length">
                  <span>Contatos Registrados</span>
                  <strong>{{ corp.email || '' }} {{ corp.telefones?.join(' • ') }}</strong>
                </div>
              </div>

              <!-- Tabela Profissional do QSA -->
              <div *ngIf="corp.qsa.length">
                <h4 class="sub-table-title">Quadro de Sócios e Administradores — QSA ({{ corp.qsa.length }})</h4>
                <div class="data-table-wrap">
                  <table class="argos-table">
                    <thead>
                      <tr>
                        <th>Nome do Sócio / Administrador</th>
                        <th>Qualificação</th>
                        <th>Documento Mascarado</th>
                        <th>Entrada / Faixa Etária</th>
                        <th>Ações OSINT</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr *ngFor="let socio of corp.qsa">
                        <td><strong>{{ socio.nome }}</strong></td>
                        <td>{{ socio.qualificacao }}</td>
                        <td><code>{{ socio.documento_mascarado || 'N/A' }}</code></td>
                        <td>{{ socio.data_entrada || '—' }} {{ socio.faixa_etaria ? '(' + socio.faixa_etaria + ')' : '' }}</td>
                        <td>
                          <button type="button" class="btn-mini-pivot" (click)="pivotToTarget(socio.nome, true)">
                            ⚡ Expandir Sócio no Grafo
                          </button>
                        </td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </div>
            </ng-container>
          </div>

          <!-- CPF Validador Técnico -->
          <div class="panel-card" *ngIf="omniResult.technical_intelligence?.kind === 'cpf' && omniResult.technical_intelligence as cpfTi">
            <div class="panel-head">
              <h3><app-icon name="user" [size]="16" customClass="text-purple"></app-icon> Validação Matemática &amp; Região Fiscal CPF</h3>
            </div>
            <div class="kv-strip-grid">
              <div class="kv-cell"><span>CPF Formatado</span><code>{{ cpfTi['formatted'] }}</code></div>
              <div class="kv-cell">
                <span>Dígitos Verificadores</span>
                <strong [class.text-emerald]="cpfTi['valid']" [class.text-rose]="!cpfTi['valid']">
                  {{ cpfTi['valid'] ? '✓ CPF Matematicamente Válido' : '✕ CPF Inválido' }}
                </strong>
              </div>
              <div class="kv-cell"><span>Região Fiscal de Emissão (9º Dígito)</span><strong>{{ cpfTi['fiscal_region'] }}</strong></div>
            </div>
          </div>

          <!-- OSINT Brasil Público: Querido Diário (Diários Oficiais Municipais), CEIS & Portais Gov -->
          <ng-container *ngIf="omniResult.brazil_public_intelligence as brp">
            <!-- Sanções Federais CEIS/CNEP -->
            <div class="panel-card border-danger" *ngIf="brp.federal_sanctions.length">
              <div class="panel-head">
                <h3><app-icon name="alert-triangle" [size]="16" customClass="text-rose"></app-icon> Sanções Governamentais CEIS / CNEP ({{ brp.federal_sanctions.length }})</h3>
              </div>
              <div class="mini-list">
                <div class="mini-row" *ngFor="let sc of brp.federal_sanctions">
                  <strong class="text-rose">🚨 {{ sc.type }} — {{ sc.organ }}</strong>
                  <span>{{ sc.start_date }} → {{ sc.end_date || 'Vigente' }}</span>
                </div>
              </div>
            </div>

            <!-- Diários Oficiais Municipais (Querido Diário - Open Knowledge Brasil) -->
            <div class="panel-card" *ngIf="brp.official_gazettes.length">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="file-text" [size]="16" customClass="text-amber"></app-icon> Diários Oficiais Municipais — Querido Diário ({{ brp.gazettes_found }})</h3>
                  <small>Publicações oficiais de prefeituras (licitações, extratos de contrato, nomeações e atos administrativos) mencionando "{{ brp.search_term }}".</small>
                </div>
              </div>
              <div class="mentions-table-list">
                <article class="mention-row" *ngFor="let gz of brp.official_gazettes">
                  <div class="mr-badges">
                    <span class="status-pill st-warn">{{ gz.territory_name }} / {{ gz.state_code }}</span>
                    <span class="pill-mini">📅 {{ gz.date }}</span>
                    <span class="pill-mini" *ngIf="gz.edition">Edição {{ gz.edition }}</span>
                  </div>
                  <p class="mr-snip" style="color:#e2e8f0;">{{ gz.excerpt }}</p>
                  <a [href]="gz.url" target="_blank" rel="noopener noreferrer" class="acc-ext-link">Abrir Diário Oficial Original ↗</a>
                </article>
              </div>
            </div>

            <!-- Câmara dos Deputados Dados Abertos -->
            <div class="panel-card" *ngIf="brp.parliamentary_records.length">
              <div class="panel-head">
                <h3><app-icon name="award" [size]="16" customClass="text-cyan"></app-icon> Registros Parlamentares — Câmara dos Deputados ({{ brp.parliamentary_records.length }})</h3>
              </div>
              <div class="accounts-compact-grid">
                <div class="acc-chip-card confirmed" *ngFor="let dep of brp.parliamentary_records">
                  <div class="acc-row-top">
                    <strong>{{ dep.nome }}</strong>
                    <span class="pill-mini">{{ dep.partido_uf }}</span>
                  </div>
                  <small *ngIf="dep.email">{{ dep.email }}</small>
                  <a [href]="dep.url" target="_blank" rel="noopener noreferrer" class="acc-ext-link">Ficha Oficial Câmara ↗</a>
                </div>
              </div>
            </div>

            <!-- Portais Governamentais & Jurídicos Diretos Pré-Preenchidos -->
            <div class="panel-card" *ngIf="brp.direct_portals.length">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="compass" [size]="16" customClass="text-emerald"></app-icon> Consulta Direta em Bases Oficiais Brasileiras (DOU, Transparência, TCU &amp; Justiça)</h3>
                  <small>Links pré-preenchidos para pesquisa imediata do alvo em órgãos públicos federais e tribunais.</small>
                </div>
              </div>
              <div class="portals-grid">
                <div class="portal-card" *ngFor="let dp of brp.direct_portals">
                  <div class="pc-top">
                    <span class="pc-cat">{{ dp.category }}</span>
                    <h4>{{ dp.name }}</h4>
                  </div>
                  <a [href]="dp.url" target="_blank" rel="noopener noreferrer" class="btn-portal-launch">
                    <span>Abrir Pesquisa Oficial</span>
                    <app-icon name="external-link" [size]="13"></app-icon>
                  </a>
                </div>
              </div>
            </div>
          </ng-container>

          <div class="empty-perspective" *ngIf="!hasCorporateOrLegalData()">
            Nenhum registro societário CNPJ/QSA, titularidade RDAP ou CPF associado diretamente a este alvo. Caso investigue um domínio <code>.com.br</code> ou CNPJ, os sócios aparecerão aqui automaticamente.
          </div>
        </section>

        <!-- ===================================================================
             PERSPECTIVA 5: INFRAESTRUTURA, REDE, CRIPTO, CVE & TÉCNICO
             =================================================================== -->
        <section class="perspective-pane" *ngIf="omniResult && activeTab === 'infra'">
          <!-- Domínio DNS + HTTP Security + SSL -->
          <div class="two-col-grid" *ngIf="omniResult.domain_intelligence as dom">
            <div class="panel-card">
              <div class="panel-head">
                <h3><app-icon name="database" [size]="16" customClass="text-cyan"></app-icon> Registros DNS &amp; Segurança de E-mail ({{ dom.domain }})</h3>
              </div>
              <div class="dns-records-box">
                <div class="dns-row" *ngFor="let ip of dom.dns.A">
                  <span class="dns-badge">A</span>
                  <code>{{ ip }}</code>
                  <button type="button" class="btn-mini-act" (click)="pivotToTarget(ip, true)" title="Pivotar IP">⚡</button>
                </div>
                <div class="dns-row" *ngFor="let ip6 of dom.dns.AAAA | slice:0:4">
                  <span class="dns-badge">AAAA</span>
                  <code>{{ ip6 }}</code>
                </div>
                <div class="dns-row" *ngFor="let mx of dom.dns.MX | slice:0:6">
                  <span class="dns-badge">MX</span>
                  <code>{{ mx }}</code>
                </div>
                <div class="dns-row" *ngFor="let ns of dom.dns.NS | slice:0:5">
                  <span class="dns-badge">NS</span>
                  <code>{{ ns }}</code>
                </div>
              </div>
              <div class="kv-strip-grid mt-2" *ngIf="dom.dns.email_security as es">
                <div class="kv-cell"><span>Provedor Mail</span><strong>{{ es.mail_provider || 'Custom' }}</strong></div>
                <div class="kv-cell"><span>Risco de Spoofing</span><strong>{{ es.spoofing_risk || 'N/A' }} (DMARC: {{ es.dmarc_policy || 'none' }})</strong></div>
              </div>
            </div>

            <div class="panel-card">
              <div class="panel-head">
                <h3><app-icon name="shield" [size]="16" customClass="text-emerald"></app-icon> TLS/SSL, SANs &amp; Cabeçalhos OWASP</h3>
                <span class="status-pill" [class.st-clean]="dom.ssl_certificate.valid">
                  {{ dom.ssl_certificate.valid ? 'SSL VÁLIDO' : 'SEM TLS DIRETO' }}
                </span>
              </div>
              <div class="kv-strip-grid mb-2" *ngIf="dom.http_security?.status === 'success'">
                <div class="kv-cell">
                  <span>Nota OWASP Secure Headers</span>
                  <strong class="text-emerald">Grade {{ dom.http_security?.security_grade }} ({{ dom.http_security?.security_score }}/100)</strong>
                </div>
                <div class="kv-cell" *ngIf="dom.http_security?.technologies?.length">
                  <span>Stack Detectada</span>
                  <strong>{{ dom.http_security?.technologies?.join(' • ') }}</strong>
                </div>
              </div>
              <div class="tag-cloud" *ngIf="dom.ssl_certificate.subject_alt_names.length">
                <span class="strip-label">SANs no Certificado:</span>
                <span class="pill-mini" *ngFor="let san of dom.ssl_certificate.subject_alt_names | slice:0:20">{{ san }}</span>
              </div>
            </div>
          </div>

          <!-- Subdomínios crt.sh -->
          <div class="panel-card" *ngIf="omniResult.subdomains?.subdomains?.length">
            <div class="panel-head">
              <h3><app-icon name="globe" [size]="16" customClass="text-emerald"></app-icon> Subdomínios via Certificate Transparency crt.sh ({{ omniResult.subdomains?.total_unique }})</h3>
              <input
                type="text"
                class="bp-input mini-search"
                [(ngModel)]="subdomainFilterQuery"
                placeholder="Filtrar subdomínio..."
                aria-label="Filtrar subdomínio"
              />
            </div>
            <div class="tag-cloud">
              <span class="piv-pill" *ngFor="let sub of getFilteredSubdomains()">
                <code>{{ sub }}</code>
                <button type="button" (click)="pivotToTarget(sub, true)" title="Expandir subdomínio no grafo">⚡</button>
              </span>
            </div>
          </div>

          <!-- Shodan InternetDB Hosts -->
          <div class="panel-card" *ngIf="omniResult.ip_threat_intelligence?.hosts?.length">
            <div class="panel-head">
              <h3><app-icon name="cpu" [size]="16" customClass="text-amber"></app-icon> Superfície Exposta Shodan InternetDB ({{ omniResult.ip_threat_intelligence?.total_open_ports }} portas • {{ omniResult.ip_threat_intelligence?.total_vulns }} CVEs)</h3>
            </div>
            <div class="two-col-grid">
              <div class="sub-box" *ngFor="let host of omniResult.ip_threat_intelligence?.hosts">
                <div class="sc-top">
                  <strong>Host IP: <code>{{ host.ip }}</code></strong>
                  <span class="pill-mini">{{ host.ports.length }} portas</span>
                </div>
                <div class="tag-cloud mt-1" *ngIf="host.ports.length">
                  <span class="pill-mini" *ngFor="let p of host.ports">TCP/{{ p }}</span>
                </div>
                <div class="mt-1" *ngIf="host.hostnames.length">
                  <small class="text-muted">Hostnames: {{ host.hostnames.join(', ') }}</small>
                </div>
                <div class="tag-cloud mt-2" *ngIf="host.vulns.length">
                  <button
                    type="button"
                    class="tag-danger clickable-tag"
                    *ngFor="let cve of host.vulns"
                    (click)="pivotToTarget(cve, true)"
                    title="Investigar CVE + EPSS">
                    ⚠️ {{ cve }} ⚡
                  </button>
                </div>
              </div>
            </div>
          </div>

          <!-- Reconhecimento Web Avançado: URLScan.io Screenshots, Reverse IP, Favicon Hash MMH3, GreyNoise & URLhaus -->
          <ng-container *ngIf="omniResult.deep_recon_intelligence as rec">
            <div class="two-col-grid" *ngIf="rec.web_surface?.favicon_mmh3 !== undefined || rec.web_surface?.robots_disallowed?.length || rec.cohosted_domains.length || rec.greynoise || rec.virustotal || rec.urlhaus_malware_urls.length">
              <!-- Superfície Web Tática (robots.txt, security.txt, OpenGraph, Favicon Hash Shodan) -->
              <div class="panel-card" *ngIf="rec.web_surface && (rec.web_surface.favicon_mmh3 !== null && rec.web_surface.favicon_mmh3 !== undefined || rec.web_surface.robots_disallowed?.length || objectEntries(rec.web_surface.meta_tags).length)">
                <div class="panel-head">
                  <h3><app-icon name="eye" [size]="16" customClass="text-cyan"></app-icon> Superfície Web Tática (robots.txt, Meta &amp; Favicon Hash)</h3>
                </div>
                <div class="kv-strip-grid">
                  <div class="kv-cell" *ngIf="rec.web_surface.favicon_mmh3 !== null && rec.web_surface.favicon_mmh3 !== undefined">
                    <span>Favicon MurmurHash3 (Origin Bypass)</span>
                    <div class="kv-inline-act">
                      <code>{{ rec.web_surface.favicon_mmh3 }}</code>
                      <a *ngIf="rec.web_surface.shodan_favicon_url" [href]="rec.web_surface.shodan_favicon_url" target="_blank" rel="noopener noreferrer" class="btn-mini-act">Shodan ↗</a>
                    </div>
                  </div>
                  <div class="kv-cell" *ngIf="rec.otx_pulses_count > 0">
                    <span>AlienVault OTX Threat Pulses</span>
                    <strong class="text-amber">{{ rec.otx_pulses_count }} pulse(s)</strong>
                  </div>
                </div>
                <div class="tag-cloud" *ngIf="rec.web_surface.robots_disallowed?.length">
                  <span class="strip-label">Rotas Ocultas (robots.txt Disallow):</span>
                  <code class="pill-mini" *ngFor="let rp of rec.web_surface.robots_disallowed | slice:0:12">{{ rp }}</code>
                </div>
                <div class="mini-list" *ngIf="objectEntries(rec.web_surface.security_txt).length">
                  <span class="strip-label">/.well-known/security.txt:</span>
                  <div class="mini-row" *ngFor="let kv of objectEntries(rec.web_surface.security_txt) | slice:0:4">
                    <span>{{ kv[0] }}</span>
                    <code>{{ kv[1] }}</code>
                  </div>
                </div>
              </div>

              <!-- Reverse IP / Co-Hosted Domains + GreyNoise / VirusTotal / URLhaus -->
              <div class="panel-card" *ngIf="rec.cohosted_domains.length || rec.greynoise || rec.virustotal || rec.urlhaus_malware_urls.length">
                <div class="panel-head">
                  <h3><app-icon name="shield" [size]="16" customClass="text-amber"></app-icon> Reverse IP, Passive DNS &amp; Reputação de Ameaças</h3>
                </div>
                <div class="kv-strip-grid" *ngIf="rec.greynoise || rec.virustotal">
                  <div class="kv-cell" *ngIf="rec.greynoise as gn">
                    <span>GreyNoise Scanner Status</span>
                    <strong [class.text-rose]="gn.classification === 'malicious'" [class.text-emerald]="gn.classification === 'benign' || gn.riot">
                      {{ gn.classification | uppercase }} {{ gn.name ? '(' + gn.name + ')' : '' }}
                    </strong>
                  </div>
                  <div class="kv-cell" *ngIf="rec.virustotal as vt">
                    <span>VirusTotal Multi-AV</span>
                    <strong [class.text-rose]="vt.malicious > 0" [class.text-emerald]="vt.malicious === 0">
                      {{ vt.malicious }} Malicious • {{ vt.suspicious }} Suspicious ({{ vt.harmless }} Clean)
                    </strong>
                  </div>
                </div>
                <div class="tag-cloud" *ngIf="rec.urlhaus_malware_urls.length">
                  <span class="strip-label text-rose">🚨 URLs de Malware Ativas (URLhaus):</span>
                  <span class="tag-danger" *ngFor="let uh of rec.urlhaus_malware_urls">{{ uh.threat }} ({{ uh.status }})</span>
                </div>
                <div *ngIf="rec.cohosted_domains.length">
                  <span class="strip-label">Domínios Co-Hospedados / Passive DNS ({{ rec.cohosted_domains.length }}):</span>
                  <div class="tag-cloud mt-1">
                    <span class="piv-pill" *ngFor="let cd of rec.cohosted_domains | slice:0:14">
                      <code>{{ cd }}</code>
                      <button type="button" (click)="pivotToTarget(cd, true)" title="Pivotar domínio co-hospedado">⚡</button>
                    </span>
                  </div>
                </div>
              </div>
            </div>

            <!-- URLScan.io Historical Scans & Visual Screenshots -->
            <div class="panel-card" *ngIf="rec.urlscan_hits.length">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="image" [size]="16" customClass="text-cyan"></app-icon> URLScan.io — Varreduras &amp; Capturas Visuais Seguras ({{ rec.urlscan_hits.length }})</h3>
                  <small>Inspeção remota da página, servidor HTTP, IP/ASN e screenshot sem expor seu navegador.</small>
                </div>
              </div>
              <div class="breach-incidents-grid">
                <div class="sub-box" *ngFor="let us of rec.urlscan_hits">
                  <div class="sc-top">
                    <strong>{{ us.domain || us.url }}</strong>
                    <span class="pill-mini">{{ us.scanned_at | slice:0:10 }}</span>
                  </div>
                  <div class="sc-meta">
                    <span *ngIf="us.ip">IP: <code>{{ us.ip }}</code></span>
                    <span *ngIf="us.asn">ASN: {{ us.asn }}</span>
                    <span *ngIf="us.server">Server: {{ us.server }}</span>
                  </div>
                  <div class="kv-inline-act mt-2">
                    <a *ngIf="us.report_url" [href]="us.report_url" target="_blank" rel="noopener noreferrer" class="btn-export">Relatório URLScan ↗</a>
                    <a *ngIf="us.screenshot_url" [href]="us.screenshot_url" target="_blank" rel="noopener noreferrer" class="btn-export">Ver Screenshot PNG ↗</a>
                  </div>
                </div>
              </div>
            </div>
          </ng-container>

          <!-- Multi-Formato: GeoIP, BGP ASN/CIDR, Cripto, Hash, CVE, GEOINT, MAC/JWT -->
          <div class="two-col-grid">
            <!-- GeoIP -->
            <div class="panel-card" *ngIf="omniResult.ip_geo_intelligence as ipg">
              <div class="panel-head"><h3><app-icon name="globe" [size]="16"></app-icon> GeoIP, ASN &amp; PTR: {{ ipg.ip }}</h3></div>
              <div class="kv-strip-grid">
                <div class="kv-cell" *ngIf="ipg.org || ipg.isp"><span>ISP / Org</span><strong>{{ ipg.org || ipg.isp }}</strong></div>
                <div class="kv-cell" *ngIf="ipg.asn">
                  <span>Autonomous System</span>
                  <button type="button" class="btn-mini-pivot" (click)="pivotToTarget(ipg.asn, true)">⚡ {{ ipg.asn }}</button>
                </div>
                <div class="kv-cell" *ngIf="ipg.reverse_dns"><span>Reverse DNS</span><code>{{ ipg.reverse_dns }}</code></div>
                <div class="kv-cell" *ngIf="ipg.country"><span>Localização</span><strong>{{ ipg.city }}{{ ipg.region ? ', ' + ipg.region : '' }} — {{ ipg.country }}</strong></div>
              </div>
            </div>

            <!-- ASN / CIDR -->
            <div class="panel-card" *ngIf="omniResult.asn_cidr_intelligence as net">
              <div class="panel-head"><h3><app-icon name="network" [size]="16"></app-icon> BGP {{ net.kind | uppercase }}: {{ net.resource }}</h3></div>
              <div class="kv-strip-grid mb-2">
                <div class="kv-cell" *ngIf="net.holder"><span>Operador</span><strong>{{ net.holder }}</strong></div>
                <div class="kv-cell" *ngIf="net.rir_block"><span>RIR</span><strong>{{ net.rir_block }}</strong></div>
                <div class="kv-cell" *ngIf="net.total_addresses"><span>IPs no Bloco</span><strong>{{ net.total_addresses | number }}</strong></div>
              </div>
              <div class="tag-cloud" *ngIf="net.announced_prefixes?.length">
                <span class="piv-pill" *ngFor="let pf of net.announced_prefixes | slice:0:12">
                  <code>{{ pf }}</code>
                  <button type="button" (click)="pivotToTarget(pf, true)">⚡</button>
                </span>
              </div>
            </div>

            <!-- Carteira Cripto -->
            <div class="panel-card" *ngIf="omniResult.crypto_intelligence as cr">
              <div class="panel-head"><h3><app-icon name="lock" [size]="16" customClass="text-cyan"></app-icon> Carteira On-Chain ({{ cr.blockchain | uppercase }})</h3></div>
              <div class="kv-strip-grid mb-2">
                <div class="kv-cell"><span>Endereço</span><code>{{ cr.address }}</code></div>
                <div class="kv-cell" *ngIf="cr.balance !== null && cr.balance !== undefined"><span>Saldo</span><strong class="text-emerald">{{ cr.balance }} {{ cr.unit }}</strong></div>
                <div class="kv-cell" *ngIf="cr.tx_count !== null && cr.tx_count !== undefined"><span>Transações</span><strong>{{ cr.tx_count }}</strong></div>
              </div>
              <div class="tag-cloud" *ngIf="cr.external_links">
                <a *ngFor="let lk of objectEntries(cr.external_links)" [href]="lk[1]" target="_blank" rel="noopener noreferrer" class="btn-export">{{ lk[0] | uppercase }} ↗</a>
              </div>
            </div>

            <!-- Hash Threat Intel -->
            <div class="panel-card" *ngIf="omniResult.hash_intelligence as hi" [class.border-danger]="hi.verdict === 'MALICIOUS'">
              <div class="panel-head">
                <h3><app-icon name="shield" [size]="16"></app-icon> Hash {{ hi.algorithm }} — {{ hi.verdict }}</h3>
              </div>
              <div class="kv-strip-grid mb-2">
                <div class="kv-cell"><span>Hash</span><code>{{ hi.hash }}</code></div>
                <div class="kv-cell" *ngIf="hi.malware_bazaar"><span>MalwareBazaar</span><strong class="text-rose">{{ hi.malware_bazaar.signature }}</strong></div>
                <div class="kv-cell" *ngIf="hi.known_good"><span>CIRCL NSRL</span><strong class="text-emerald">✓ {{ hi.known_good.file_name }}</strong></div>
              </div>
              <div class="tag-cloud" *ngIf="hi.external_links">
                <a *ngFor="let lk of objectEntries(hi.external_links)" [href]="lk[1]" target="_blank" rel="noopener noreferrer" class="btn-export">{{ lk[0] | uppercase }} ↗</a>
              </div>
            </div>

            <!-- CVE + EPSS -->
            <div class="panel-card border-danger" *ngIf="omniResult.cve_intelligence as cv">
              <div class="panel-head">
                <h3><app-icon name="alert-triangle" [size]="16" customClass="text-rose"></app-icon> {{ cv.cve }} • CVSS {{ cv.cvss_score ?? 'N/A' }} ({{ cv.severity }})</h3>
              </div>
              <p class="syn-desc mb-2">{{ cv.summary }}</p>
              <div class="kv-strip-grid mb-2">
                <div class="kv-cell" *ngIf="cv.epss_probability_pct !== null && cv.epss_probability_pct !== undefined">
                  <span>Probabilidade EPSS</span><strong class="text-amber">{{ cv.epss_probability_pct }}% (P{{ cv.epss_percentile }})</strong>
                </div>
                <div class="kv-cell" *ngIf="cv.cwe"><span>CWE</span><strong>{{ cv.cwe }}</strong></div>
              </div>
              <div class="tag-cloud" *ngIf="cv.external_links">
                <a *ngFor="let lk of objectEntries(cv.external_links)" [href]="lk[1]" target="_blank" rel="noopener noreferrer" class="btn-export">{{ lk[0] | uppercase }} ↗</a>
              </div>
            </div>

            <!-- GEOINT -->
            <div class="panel-card" *ngIf="omniResult.geo_intelligence as geo">
              <div class="panel-head"><h3><app-icon name="map-pin" [size]="16" customClass="text-emerald"></app-icon> GEOINT ({{ geo.kind | uppercase }})</h3></div>
              <div class="kv-strip-grid mb-2">
                <div class="kv-cell" *ngIf="geo.display_name"><span>Localidade</span><strong>{{ geo.display_name }}</strong></div>
                <div class="kv-cell" *ngIf="geo.latitude !== null && geo.latitude !== undefined"><span>Coordenadas</span><code>{{ geo.latitude }}, {{ geo.longitude }}</code></div>
              </div>
              <div class="tag-cloud" *ngIf="geo.geoint_links">
                <a *ngFor="let lk of objectEntries(geo.geoint_links)" [href]="lk[1]" target="_blank" rel="noopener noreferrer" class="btn-export">🗺️ {{ lk[0] | uppercase }} ↗</a>
              </div>
            </div>

            <!-- MAC / JWT -->
            <div class="panel-card" *ngIf="omniResult.technical_intelligence as tech">
              <ng-container *ngIf="tech.kind === 'mac' || tech.kind === 'jwt'">
                <div class="panel-head"><h3><app-icon name="terminal" [size]="16"></app-icon> Decodificador {{ tech.kind | uppercase }}</h3></div>
                <div class="kv-strip-grid" *ngIf="tech.kind === 'mac'">
                  <div class="kv-cell"><span>MAC</span><code>{{ tech['mac'] }}</code></div>
                  <div class="kv-cell"><span>Fabricante OUI</span><strong>{{ tech['vendor'] }}</strong></div>
                  <div class="kv-cell"><span>Administração</span><strong>{{ tech['administration'] }}</strong></div>
                </div>
                <div *ngIf="tech.kind === 'jwt'">
                  <div class="kv-strip-grid mb-2">
                    <div class="kv-cell"><span>Algoritmo</span><code>{{ tech['algorithm'] }}</code></div>
                    <div class="kv-cell" *ngIf="tech['expires_at']"><span>Expiração</span><strong>{{ tech['expires_at'] }}</strong></div>
                  </div>
                  <pre class="code-dump">{{ tech['payload'] | json }}</pre>
                </div>
              </ng-container>
            </div>
          </div>
        </section>

        <!-- ===================================================================
             PERSPECTIVA 6: FORENSE DE ARQUIVOS, IOCs, DORKS WEB & WAYBACK
             =================================================================== -->
        <section class="perspective-pane" *ngIf="omniResult && activeTab === 'forensics'">
          <!-- Forense de Arquivo -->
          <div class="panel-card" *ngIf="omniResult.file_forensics as ff">
            <div class="panel-head">
              <div>
                <h3><app-icon name="file-text" [size]="16" customClass="text-cyan"></app-icon> Perícia de Artefato: {{ ff.filename }} ({{ ff.size_human }})</h3>
                <small>{{ ff.magic.label }} ({{ ff.magic.mime }}) • Entropia {{ ff.entropy }}/8.0</small>
              </div>
              <span class="status-pill" [class.st-hit]="ff.risk_level === 'CRITICAL' || ff.risk_level === 'HIGH'" [class.st-clean]="ff.risk_level === 'LOW'">
                RISCO {{ ff.risk_level }}
              </span>
            </div>

            <div class="warn-list mb-2" *ngIf="ff.warnings.length">
              <div class="warn-row" *ngFor="let w of ff.warnings">⚠️ {{ w }}</div>
            </div>

            <div class="kv-strip-grid mb-3">
              <div class="kv-cell"><span>MD5</span><code>{{ ff.hashes.md5 }}</code></div>
              <div class="kv-cell"><span>SHA-1</span><code>{{ ff.hashes.sha1 }}</code></div>
              <div class="kv-cell"><span>SHA-256</span><code>{{ ff.hashes.sha256 }}</code></div>
              <div class="kv-cell"><span>Extensão vs Magic</span><strong>{{ ff.magic.mismatch ? '🚨 Disfarçada!' : '✓ Íntegra' }}</strong></div>
            </div>

            <!-- IOCs Extraídos -->
            <div *ngIf="ff.iocs.total_entities">
              <h4 class="sub-table-title">IOCs &amp; Entidades Extraídas ({{ ff.iocs.total_entities }})</h4>
              <div class="ioc-grid">
                <div class="sub-box" *ngFor="let grp of iocGroups(ff.iocs.by_type)">
                  <span class="strip-label">{{ grp.category | uppercase }} ({{ grp.items.length }})</span>
                  <div class="tag-cloud mt-1">
                    <span class="piv-pill" *ngFor="let val of grp.items | slice:0:15">
                      <code>{{ val }}</code>
                      <button type="button" (click)="pivotToTarget(val, true)" title="Pivotar IOC">⚡</button>
                    </span>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <!-- Extração em Lote -->
          <div class="panel-card" *ngIf="omniResult.bulk_intelligence as blk">
            <div class="panel-head">
              <h3><app-icon name="terminal" [size]="16" customClass="text-cyan"></app-icon> IOCs Extraídos em Lote: {{ blk.source_label }} ({{ blk.iocs.total_entities }})</h3>
            </div>
            <div class="warn-list mb-2" *ngIf="blk.warnings.length">
              <div class="warn-row" *ngFor="let w of blk.warnings">⚠️ {{ w }}</div>
            </div>
            <div class="ioc-grid" *ngIf="blk.iocs.total_entities">
              <div class="sub-box" *ngFor="let grp of iocGroups(blk.iocs.by_type)">
                <span class="strip-label">{{ grp.category | uppercase }} ({{ grp.items.length }})</span>
                <div class="tag-cloud mt-1">
                  <span class="piv-pill" *ngFor="let val of grp.items | slice:0:20">
                    <code>{{ val }}</code>
                    <button type="button" (click)="pivotToTarget(val, true)">⚡</button>
                  </span>
                </div>
              </div>
            </div>
          </div>

          <!-- Agregador Multi-Fonte da Web: Wikidata, Google News / GDELT, Reddit / HackerNews & OpenAlex Acadêmico -->
          <ng-container *ngIf="omniResult.web_aggregation as wagg">
            <!-- Knowledge Graph Wikidata & Wikipédia -->
            <div class="panel-card" *ngIf="wagg.knowledge_graph as kg">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="globe" [size]="16" customClass="text-cyan"></app-icon> Knowledge Graph Oficial (Wikidata {{ kg.wikidata_id }}): {{ kg.label }}</h3>
                  <small>{{ kg.description }}</small>
                </div>
                <a [href]="kg.url" target="_blank" rel="noopener noreferrer" class="btn-export">Abrir Ficha ↗</a>
              </div>
              <p class="syn-desc" *ngIf="kg.extract" style="color:#e2e8f0;">{{ kg.extract }}</p>
              <div class="tag-cloud" *ngIf="kg.aliases.length">
                <span class="strip-label">Aliases / Nomes Alternativos:</span>
                <span class="pill-mini" *ngFor="let al of kg.aliases">{{ al }}</span>
              </div>
            </div>

            <!-- Imprensa & Mídia Global (Google News RSS + GDELT DOC 2.0) -->
            <div class="panel-card" *ngIf="wagg.news_articles.length">
              <div class="panel-head">
                <div>
                  <h3><app-icon name="radio" [size]="16" customClass="text-emerald"></app-icon> Monitoramento de Imprensa &amp; Notícias ({{ wagg.news_articles.length }})</h3>
                  <small>Matérias datadas agregadas em tempo real via Google News RSS e GDELT Global Media.</small>
                </div>
              </div>
              <div class="mentions-table-list">
                <article class="mention-row" *ngFor="let na of wagg.news_articles">
                  <div class="mr-badges">
                    <span class="status-pill st-clean">{{ na.publisher }}</span>
                    <span class="pill-mini" *ngIf="na.published_at">{{ na.published_at }}</span>
                    <span class="text-muted" style="font-size:0.66rem;">{{ na.engine }}</span>
                  </div>
                  <a [href]="na.url" target="_blank" rel="noopener noreferrer" class="mr-title">{{ na.title }} ↗</a>
                </article>
              </div>
            </div>

            <!-- Fóruns, Comunidades & Código (Reddit, HackerNews Algolia & GitHub) -->
            <div class="two-col-grid" *ngIf="wagg.community_discussions.length || wagg.academic_works.length">
              <div class="panel-card" *ngIf="wagg.community_discussions.length">
                <div class="panel-head">
                  <h3><app-icon name="message-square" [size]="16" customClass="text-amber"></app-icon> Comunidades &amp; Repositórios (Reddit, HN &amp; GitHub — {{ wagg.community_discussions.length }})</h3>
                </div>
                <div class="mentions-table-list">
                  <article class="mention-row" *ngFor="let cd of wagg.community_discussions | slice:0:10">
                    <div class="mr-badges">
                      <span class="pill-mini">{{ cd.platform }}</span>
                      <span class="text-muted" style="font-size:0.67rem;">★ {{ cd.points_or_stars }} • 💬 {{ cd.comments }}</span>
                    </div>
                    <a [href]="cd.url" target="_blank" rel="noopener noreferrer" class="mr-title">{{ cd.title }} ↗</a>
                  </article>
                </div>
              </div>

              <!-- Produção Acadêmica & Científica (OpenAlex) -->
              <div class="panel-card" *ngIf="wagg.academic_works.length">
                <div class="panel-head">
                  <h3><app-icon name="award" [size]="16" customClass="text-purple"></app-icon> Produção Científica &amp; Vínculos Institucionais ({{ wagg.academic_works.length }})</h3>
                </div>
                <div class="mentions-table-list">
                  <article class="mention-row" *ngFor="let aw of wagg.academic_works">
                    <div class="mr-badges">
                      <span class="pill-mini" *ngIf="aw.year">📅 {{ aw.year }}</span>
                      <span class="pill-mini">Citações: {{ aw.citations }}</span>
                    </div>
                    <a [href]="aw.doi_or_url" target="_blank" rel="noopener noreferrer" class="mr-title">{{ aw.title }} ↗</a>
                    <p class="mr-snip" *ngIf="aw.authors.length">Autores: {{ aw.authors.join(', ') }}</p>
                    <p class="mr-snip text-cyan" *ngIf="aw.institutions.length">Instituições: {{ aw.institutions.join(' • ') }}</p>
                  </article>
                </div>
              </div>
            </div>
          </ng-container>

          <!-- Menções Web & Dorks Filtráveis -->
          <div class="panel-card">
            <div class="panel-head">
              <div>
                <h3><app-icon name="search" [size]="16" customClass="text-amber"></app-icon> Menções Web, Reputação, Judicial &amp; Documentos ({{ omniResult.total_web_mentions }})</h3>
                <small>Resultados indexados por dorking booleano aberto.</small>
              </div>
              <div class="fp-controls" *ngIf="omniResult.web_mentions.length">
                <input
                  type="text"
                  class="bp-input mini-search"
                  [(ngModel)]="mentionSearchQuery"
                  placeholder="Filtrar menções..."
                  aria-label="Filtrar menções web"
                />
                <select class="add-select-mini" [(ngModel)]="selectedDorkPresetFilter" aria-label="Filtrar categoria de dork">
                  <option value="all">Todos Presets</option>
                  <option value="reputation">Reputação / Fraude</option>
                  <option value="judicial">Judicial / DOU</option>
                  <option value="press">Imprensa / Notícias</option>
                  <option value="media_kit">Documentos / PDF</option>
                  <option value="transmedia">Transmídia</option>
                </select>
                <button type="button" class="btn-export" (click)="exportMentionsCsv()">CSV</button>
              </div>
            </div>

            <div class="mentions-table-list" *ngIf="getFilteredMentions().length > 0; else noMentions">
              <article class="mention-row" *ngFor="let m of getFilteredMentions()">
                <div class="mr-badges">
                  <span class="pill-mini">{{ m.preset | uppercase }}</span>
                  <span class="text-muted" style="font-size:0.68rem;">{{ m.source_engine }}</span>
                </div>
                <a [href]="m.url" target="_blank" rel="noopener noreferrer" class="mr-title">{{ m.title || m.url }} ↗</a>
                <p class="mr-snip">{{ m.snippet }}</p>
              </article>
            </div>
            <ng-template #noMentions>
              <p class="syn-desc">Nenhuma menção web aberta retornada para os filtros atuais.</p>
            </ng-template>
          </div>

          <!-- Wayback Machine -->
          <div class="panel-card" *ngIf="omniResult.archive_intelligence?.snapshots?.length">
            <div class="panel-head">
              <h3><app-icon name="clock" [size]="16" customClass="text-cyan"></app-icon> Capturas Históricas Wayback Machine ({{ omniResult.archive_intelligence?.total_snapshots }})</h3>
              <span class="pill-mini" *ngIf="omniResult.archive_intelligence?.first_seen">Desde {{ omniResult.archive_intelligence?.first_seen }}</span>
            </div>
            <div class="data-table-wrap">
              <table class="argos-table">
                <thead>
                  <tr>
                    <th>Data da Captura</th>
                    <th>Status HTTP</th>
                    <th>Snapshot Arquivado</th>
                  </tr>
                </thead>
                <tbody>
                  <tr *ngFor="let snap of omniResult.archive_intelligence?.snapshots">
                    <td><code>{{ snap.formatted_date }}</code></td>
                    <td>HTTP {{ snap.status_code }}</td>
                    <td><a [href]="snap.archive_url" target="_blank" rel="noopener noreferrer">Abrir no Internet Archive ↗</a></td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </section>

        <!-- ===================================================================
             PERSPECTIVA 7: BRIEFING EXECUTIVO IA & OPSEC
             =================================================================== -->
        <section class="perspective-pane" *ngIf="omniResult && activeTab === 'ai'">
          <!-- Barra de Configuração de Modelo & Regeneração -->
          <div class="inline-breach-bar">
            <div class="ibb-label">
              <app-icon name="sparkles" [size]="15" customClass="text-cyan"></app-icon>
              <span>Motor de Síntese IA:</span>
            </div>
            <select class="add-select-mini" [(ngModel)]="selectedAiModel" aria-label="Selecionar modelo de IA">
              <option value="gemini-3.5-flash">Gemini 3.5 Flash (Recomendado • Estável &amp; Zero Erro)</option>
              <option value="gemini-3.5-flash-lite">Gemini 3.5 Flash-Lite (Ultra Rápido &amp; Econômico)</option>
              <option value="gemini-3.1-pro-preview">Gemini 3.1 Pro (Análise Profunda)</option>
              <option value="gemini-3.1-flash-lite">Gemini 3.1 Flash-Lite</option>
              <option value="gemma-4-31b-it">Gemma 4 31B IT</option>
              <option value="">Padrão do Servidor (.env / OpenRouter)</option>
            </select>
            <input
              type="password"
              class="bp-input"
              style="max-width: 260px;"
              [(ngModel)]="customAiToken"
              placeholder="Chave IA opcional (AIza... / sk-or-... / gsk_...)"
              aria-label="Chave de API opcional da IA"
            />
            <button
              type="button"
              class="btn-primary-run"
              style="padding: 0.42rem 0.9rem; font-size: 0.76rem;"
              [disabled]="isLoadingAiAssessment"
              (click)="runAiAssessment()">
              <app-icon *ngIf="!isLoadingAiAssessment" name="sparkles" [size]="14"></app-icon>
              <app-icon *ngIf="isLoadingAiAssessment" name="refresh-cw" [size]="14" class="spin"></app-icon>
              <span>{{ isLoadingAiAssessment ? 'Analisando Dossiê...' : (aiAssessment ? 'Regenerar Relatório IA' : 'Gerar Relatório Executivo IA') }}</span>
            </button>
            <button
              *ngIf="aiAssessment"
              type="button"
              class="btn-export"
              (click)="exportForensicHtml()">
              <app-icon name="download" [size]="13"></app-icon>
              <span>Baixar Dossiê + IA (HTML/PDF)</span>
            </button>
          </div>

          <div class="panel-card" *ngIf="!aiAssessment">
            <div class="ai-empty-cta">
              <app-icon name="sparkles" [size]="28" customClass="text-cyan"></app-icon>
              <h3>Síntese Executiva de Inteligência &amp; Matriz OPSEC por IA</h3>
              <p>Consolide automaticamente Data Breaches, E-mails de Commits, Sócios QSA, Diários Oficiais, Notícias, Infraestrutura e Pegada Digital em um relatório classificado por TLP com achados comprovados, plano de mitigação e próximos pivôs.</p>
              <button
                type="button"
                class="btn-primary-run"
                [disabled]="isLoadingAiAssessment"
                (click)="runAiAssessment()">
                <app-icon *ngIf="!isLoadingAiAssessment" name="sparkles" [size]="15"></app-icon>
                <app-icon *ngIf="isLoadingAiAssessment" name="refresh-cw" [size]="15" class="spin"></app-icon>
                <span>{{ isLoadingAiAssessment ? 'Sintetizando Evidências...' : 'Gerar Briefing Executivo IA Agora' }}</span>
              </button>
            </div>
          </div>

          <div class="panel-card" *ngIf="aiAssessment as ai">
            <div class="panel-head">
              <div>
                <h3><app-icon name="sparkles" [size]="16" customClass="text-cyan"></app-icon> Avaliação Executiva de Ameaças, Identidade &amp; OPSEC</h3>
                <small>
                  Processado via <strong>{{ ai.meta['provider'] | uppercase }}</strong> • Modelo <code>{{ ai.meta['model'] }}</code>
                  <span *ngIf="ai.meta['fallback_triggered']" class="text-amber"> • Fallback automático ativado</span>
                </small>
              </div>
              <div class="bic-badges">
                <span class="pill-mini">Confiança Identidade: {{ ai.assessment.identity_confidence_score }}%</span>
                <span class="status-pill" [class.st-hit]="ai.assessment.opsec_risk_level === 'high' || ai.assessment.opsec_risk_level === 'critical'" [class.st-clean]="ai.assessment.opsec_risk_level === 'low'">
                  OPSEC {{ ai.assessment.opsec_risk_level | uppercase }}
                </span>
                <span class="pill-mini">{{ ai.assessment.tlp_classification }}</span>
              </div>
            </div>

            <div class="ai-blocks-stack mb-3">
              <div class="ai-axis-card" *ngFor="let block of formatAiNarrative(ai.assessment.executive_summary)">
                <div class="aac-head" *ngIf="block.badge || block.title">
                  <span class="pill-mini" *ngIf="block.badge">{{ block.badge }}</span>
                  <strong *ngIf="block.title">{{ block.title }}</strong>
                </div>
                <p class="aac-body" [innerHTML]="block.html"></p>
              </div>
            </div>

            <!-- Achados-Chave Evidenciados & Mitigação Defensiva -->
            <div class="two-col-grid mb-2" *ngIf="ai.assessment.key_findings?.length || ai.assessment.mitigation_actions?.length">
              <div class="sub-box" *ngIf="ai.assessment.key_findings?.length">
                <h4 class="sub-table-title text-emerald">Principais Achados Evidenciados</h4>
                <ul class="clean-bullet-list">
                  <li *ngFor="let kf of ai.assessment.key_findings" [innerHTML]="formatInlineAiText(kf)"></li>
                </ul>
              </div>

              <div class="sub-box" *ngIf="ai.assessment.mitigation_actions?.length">
                <h4 class="sub-table-title text-amber">Plano de Mitigação &amp; Remediação</h4>
                <ul class="clean-bullet-list">
                  <li *ngFor="let ma of ai.assessment.mitigation_actions" [innerHTML]="formatInlineAiText(ma)"></li>
                </ul>
              </div>
            </div>

            <div class="two-col-grid">
              <div class="sub-box" *ngIf="ai.assessment.exposed_vectors.length">
                <h4 class="sub-table-title text-rose">Vetores de Exposição Identificados</h4>
                <ul class="clean-bullet-list">
                  <li *ngFor="let vec of ai.assessment.exposed_vectors" [innerHTML]="formatInlineAiText(vec)"></li>
                </ul>
              </div>

              <div class="sub-box" *ngIf="ai.assessment.pivot_recommendations.length">
                <h4 class="sub-table-title text-cyan">Próximos Pivôs Recomendados</h4>
                <ul class="clean-bullet-list">
                  <li *ngFor="let piv of ai.assessment.pivot_recommendations" [innerHTML]="formatInlineAiText(piv)"></li>
                </ul>
              </div>
            </div>
          </div>
        </section>
      </ng-container>
    </div>
  `,
  styles: [`
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip: rect(0, 0, 0, 0);
      white-space: nowrap;
      border: 0;
    }

    .workbench-root {
      display: flex;
      flex-direction: column;
      gap: 1rem;
      max-width: 1480px;
      margin: 0 auto;
      padding-bottom: 2.5rem;
    }

    .text-cyan { color: #38bdf8 !important; }
    .text-emerald { color: #10b981 !important; }
    .text-amber { color: #fbbf24 !important; }
    .text-rose { color: #fb7185 !important; }
    .text-purple { color: #c084fc !important; }
    .text-muted { color: #64748b !important; }
    .mt-1 { margin-top: 0.35rem; }
    .mt-2 { margin-top: 0.65rem; }
    .mb-2 { margin-bottom: 0.65rem; }
    .mb-3 { margin-bottom: 0.95rem; }

    .spin {
      animation: argosSpin 0.9s linear infinite;
    }
    @keyframes argosSpin {
      to { transform: rotate(360deg); }
    }

    /* =========================================================================
       1. COMMAND DECK
       ========================================================================= */
    .command-deck {
      background: linear-gradient(180deg, #0d1527 0%, #090e1a 100%);
      border: 1px solid rgba(148, 163, 184, 0.16);
      border-radius: 14px;
      padding: 0.95rem 1.15rem;
      display: flex;
      flex-direction: column;
      gap: 0.8rem;
      box-shadow: 0 14px 34px -12px rgba(0, 0, 0, 0.65);
    }

    .deck-topbar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.6rem;
    }

    .deck-brand {
      display: flex;
      align-items: center;
      gap: 0.55rem;
      flex-wrap: wrap;
    }

    .deck-status-dot {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      background: #10b981;
      box-shadow: 0 0 8px #10b981;
    }

    .deck-eyebrow {
      font-size: 0.71rem;
      font-weight: 800;
      letter-spacing: 0.08em;
      color: #cbd5e1;
    }

    .deck-cap-pill,
    .pill-mini {
      font-size: 0.68rem;
      font-weight: 600;
      color: #94a3b8;
      background: rgba(148, 163, 184, 0.1);
      border: 1px solid rgba(148, 163, 184, 0.16);
      padding: 0.14rem 0.48rem;
      border-radius: 999px;
      white-space: nowrap;
    }

    .deck-controls {
      display: flex;
      align-items: center;
      gap: 0.55rem;
      flex-wrap: wrap;
    }

    .pivot-trail {
      display: flex;
      align-items: center;
      gap: 0.28rem;
      flex-wrap: wrap;
    }

    .trail-lbl {
      font-size: 0.69rem;
      color: #64748b;
      font-weight: 600;
    }

    .trail-node {
      background: rgba(15, 23, 42, 0.9);
      border: 1px solid rgba(148, 163, 184, 0.18);
      color: #cbd5e1;
      font-size: 0.7rem;
      padding: 0.14rem 0.48rem;
      border-radius: 5px;
      cursor: pointer;
    }

    .trail-node.current,
    .trail-node:hover {
      border-color: #38bdf8;
      color: #ffffff;
      background: rgba(56, 189, 248, 0.14);
    }

    .trail-sep {
      color: #475569;
      font-size: 0.7rem;
    }

    .btn-cases-toggle {
      display: inline-flex;
      align-items: center;
      gap: 0.35rem;
      background: rgba(15, 23, 42, 0.9);
      border: 1px solid rgba(148, 163, 184, 0.2);
      color: #e2e8f0;
      font-size: 0.72rem;
      font-weight: 600;
      padding: 0.28rem 0.65rem;
      border-radius: 7px;
      cursor: pointer;
    }

    .btn-cases-toggle:hover,
    .btn-cases-toggle.active {
      border-color: #38bdf8;
      color: #38bdf8;
    }

    /* CASES DRAWER */
    .cases-drawer {
      background: #060912;
      border: 1px solid rgba(56, 189, 248, 0.28);
      border-radius: 10px;
      padding: 0.8rem;
    }

    .drawer-head {
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-bottom: 0.65rem;
      font-size: 0.8rem;
    }

    .drawer-title {
      display: flex;
      align-items: center;
      gap: 0.4rem;
    }

    .drawer-empty {
      font-size: 0.76rem;
      color: #64748b;
      padding: 0.4rem 0;
    }

    .cases-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(235px, 1fr));
      gap: 0.55rem;
      max-height: 220px;
      overflow-y: auto;
    }

    .case-item {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.14);
      border-radius: 8px;
      padding: 0.6rem 0.7rem;
      display: flex;
      flex-direction: column;
      gap: 0.35rem;
    }

    .case-item-top {
      display: flex;
      justify-content: space-between;
      gap: 0.4rem;
      font-size: 0.78rem;
    }

    .case-item-top strong {
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .case-item-meta {
      display: flex;
      justify-content: space-between;
      font-size: 0.68rem;
      color: #64748b;
    }

    .case-item-actions {
      display: flex;
      gap: 0.35rem;
      margin-top: 0.15rem;
    }

    .btn-load-case {
      flex: 1;
      background: rgba(37, 99, 235, 0.2);
      border: 1px solid rgba(59, 130, 246, 0.4);
      color: #93c5fd;
      border-radius: 6px;
      padding: 0.26rem 0.5rem;
      font-size: 0.71rem;
      font-weight: 600;
      cursor: pointer;
    }

    .btn-load-case:hover {
      background: #2563eb;
      color: #ffffff;
    }

    .btn-del-case {
      background: rgba(244, 63, 94, 0.12);
      border: 1px solid rgba(244, 63, 94, 0.3);
      color: #fda4af;
      border-radius: 6px;
      padding: 0.26rem 0.45rem;
      cursor: pointer;
    }

    /* MODE TABS */
    .mode-selector-bar {
      display: flex;
      align-items: center;
      gap: 0.35rem;
      flex-wrap: wrap;
      border-bottom: 1px solid rgba(148, 163, 184, 0.12);
      padding-bottom: 0.55rem;
    }

    .mode-tab {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      background: rgba(15, 23, 42, 0.7);
      border: 1px solid rgba(148, 163, 184, 0.14);
      color: #94a3b8;
      font-size: 0.76rem;
      font-weight: 600;
      padding: 0.38rem 0.78rem;
      border-radius: 8px;
      cursor: pointer;
      transition: all 0.15s;
    }

    .mode-tab:hover {
      color: #f8fafc;
      border-color: rgba(148, 163, 184, 0.3);
    }

    .mode-tab.active {
      background: rgba(37, 99, 235, 0.18);
      border-color: #38bdf8;
      color: #ffffff;
    }

    .mode-tab.mode-breach.active {
      background: rgba(225, 29, 72, 0.18);
      border-color: #fb7185;
      color: #ffffff;
    }

    .badge-hot {
      font-size: 0.62rem;
      font-weight: 800;
      padding: 0.08rem 0.38rem;
      border-radius: 4px;
      background: rgba(244, 63, 94, 0.2);
      color: #fda4af;
    }

    /* OMNIBOX */
    .omni-form {
      display: flex;
      flex-direction: column;
      gap: 0.55rem;
    }

    .omni-bar {
      display: flex;
      align-items: center;
      gap: 0.55rem;
      background: #050811;
      border: 1.5px solid rgba(148, 163, 184, 0.22);
      border-radius: 11px;
      padding: 0.35rem 0.42rem 0.35rem 0.65rem;
      transition: border-color 0.16s, box-shadow 0.16s;
    }

    .omni-bar:focus-within {
      border-color: var(--omni-accent, #38bdf8);
      box-shadow: 0 0 0 3px rgba(56, 189, 248, 0.15);
    }

    .detected-entity-chip {
      display: inline-flex;
      align-items: center;
      gap: 0.36rem;
      background: #0f172a;
      border: 1px solid;
      border-radius: 7px;
      padding: 0.32rem 0.62rem;
      font-size: 0.72rem;
      font-weight: 700;
      color: #f8fafc;
      white-space: nowrap;
    }

    .omni-text-input {
      flex: 1;
      min-width: 160px;
      background: transparent;
      border: none;
      outline: none;
      color: #ffffff;
      font-size: 0.94rem;
      padding: 0.38rem 0.25rem;
    }

    .omni-text-input::placeholder {
      color: #64748b;
    }

    .btn-clear-input,
    .btn-icon-close {
      background: transparent;
      border: none;
      color: #94a3b8;
      cursor: pointer;
      padding: 0.3rem;
      border-radius: 6px;
      display: inline-flex;
      align-items: center;
    }

    .btn-primary-run {
      display: inline-flex;
      align-items: center;
      gap: 0.42rem;
      background: linear-gradient(135deg, #2563eb 0%, #4f46e5 55%, #06b6d4 100%);
      color: #ffffff;
      border: none;
      border-radius: 8px;
      padding: 0.52rem 1rem;
      font-size: 0.8rem;
      font-weight: 700;
      cursor: pointer;
      white-space: nowrap;
      transition: filter 0.15s;
    }

    .btn-primary-run:hover:not(:disabled) {
      filter: brightness(1.1);
    }

    .btn-primary-run:disabled {
      opacity: 0.55;
      cursor: not-allowed;
    }

    .omni-subbar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.5rem;
    }

    .transforms-strip,
    .quick-presets {
      display: flex;
      align-items: center;
      gap: 0.32rem;
      flex-wrap: wrap;
    }

    .strip-label {
      font-size: 0.68rem;
      font-weight: 700;
      color: #64748b;
      text-transform: uppercase;
      letter-spacing: 0.04em;
    }

    .tr-pill {
      font-size: 0.67rem;
      color: #94a3b8;
      background: rgba(15, 23, 42, 0.8);
      border: 1px solid rgba(148, 163, 184, 0.12);
      padding: 0.12rem 0.45rem;
      border-radius: 5px;
    }

    .preset-chip {
      background: rgba(30, 41, 59, 0.7);
      border: 1px solid rgba(148, 163, 184, 0.18);
      color: #cbd5e1;
      font-size: 0.69rem;
      font-weight: 600;
      padding: 0.18rem 0.52rem;
      border-radius: 6px;
      cursor: pointer;
      transition: all 0.14s;
    }

    .preset-chip:hover,
    .preset-chip.active {
      border-color: #38bdf8;
      color: #ffffff;
      background: rgba(56, 189, 248, 0.15);
    }

    /* BREACH & PASSWORD WORKBENCH SPLIT */
    .breach-workbench-split {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 0.8rem;
    }

    @media (max-width: 980px) {
      .breach-workbench-split {
        grid-template-columns: 1fr;
      }
    }

    .breach-panel-box {
      background: rgba(6, 9, 18, 0.75);
      border: 1px solid rgba(244, 63, 94, 0.26);
      border-radius: 10px;
      padding: 0.75rem 0.85rem;
      display: flex;
      flex-direction: column;
      gap: 0.55rem;
    }

    .breach-panel-box.pwd-box {
      border-color: rgba(245, 158, 11, 0.28);
    }

    .bp-head {
      display: flex;
      align-items: flex-start;
      gap: 0.5rem;
    }

    .bp-head strong {
      display: block;
      font-size: 0.8rem;
      color: #f8fafc;
    }

    .bp-head small {
      display: block;
      font-size: 0.69rem;
      color: #94a3b8;
      margin-top: 0.1rem;
    }

    .bp-input-row {
      display: flex;
      align-items: center;
      gap: 0.45rem;
      flex-wrap: wrap;
    }

    .bp-input {
      flex: 1;
      min-width: 180px;
      background: #0b1120;
      border: 1px solid rgba(148, 163, 184, 0.22);
      color: #f8fafc;
      border-radius: 8px;
      padding: 0.44rem 0.68rem;
      font-size: 0.8rem;
      outline: none;
    }

    .bp-input:focus {
      border-color: #38bdf8;
    }

    .bp-input.mini-search {
      min-width: 155px;
      max-width: 210px;
      padding: 0.28rem 0.55rem;
      font-size: 0.73rem;
    }

    .btn-eye-toggle {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.2);
      color: #cbd5e1;
      border-radius: 7px;
      padding: 0.42rem 0.55rem;
      cursor: pointer;
    }

    .btn-breach-run {
      display: inline-flex;
      align-items: center;
      gap: 0.38rem;
      background: linear-gradient(135deg, #e11d48 0%, #be123c 100%);
      color: #ffffff;
      border: none;
      border-radius: 8px;
      padding: 0.46rem 0.85rem;
      font-size: 0.76rem;
      font-weight: 700;
      cursor: pointer;
      white-space: nowrap;
    }

    .btn-pwd-run {
      display: inline-flex;
      align-items: center;
      gap: 0.38rem;
      background: linear-gradient(135deg, #d97706 0%, #b45309 100%);
      color: #ffffff;
      border: none;
      border-radius: 8px;
      padding: 0.46rem 0.85rem;
      font-size: 0.76rem;
      font-weight: 700;
      cursor: pointer;
      white-space: nowrap;
    }

    .pwd-result-banner {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.5rem;
      padding: 0.5rem 0.7rem;
      border-radius: 8px;
      font-size: 0.74rem;
      background: rgba(30, 41, 59, 0.75);
      border: 1px solid rgba(148, 163, 184, 0.2);
    }

    .pwd-result-banner.pwned {
      background: rgba(225, 29, 72, 0.16);
      border-color: rgba(244, 63, 94, 0.5);
      color: #fecdd3;
    }

    .pwd-result-banner.safe {
      background: rgba(16, 185, 129, 0.14);
      border-color: rgba(16, 185, 129, 0.45);
      color: #a7f3d0;
    }

    .pwd-res-main {
      display: flex;
      flex-direction: column;
      gap: 0.12rem;
    }

    .pwd-hash-tag {
      font-size: 0.68rem;
      color: #cbd5e1;
      background: rgba(0, 0, 0, 0.3);
      padding: 0.15rem 0.45rem;
      border-radius: 5px;
    }

    /* FILE & BULK BARS */
    .file-workbench-bar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.8rem;
      background: rgba(6, 9, 18, 0.7);
      border: 1.5px dashed rgba(56, 189, 248, 0.35);
      border-radius: 10px;
      padding: 0.85rem 1rem;
    }

    .file-workbench-bar.dragging {
      border-color: #38bdf8;
      background: rgba(56, 189, 248, 0.08);
    }

    .fw-left {
      display: flex;
      align-items: center;
      gap: 0.7rem;
    }

    .fw-left strong {
      display: block;
      font-size: 0.84rem;
    }

    .fw-left small {
      display: block;
      font-size: 0.71rem;
      color: #94a3b8;
    }

    .fw-actions {
      display: flex;
      align-items: center;
      gap: 0.55rem;
      flex-wrap: wrap;
    }

    .chk-inline {
      display: inline-flex;
      align-items: center;
      gap: 0.35rem;
      font-size: 0.73rem;
      color: #94a3b8;
      cursor: pointer;
    }

    .btn-outline {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.25);
      color: #e2e8f0;
      border-radius: 8px;
      padding: 0.44rem 0.78rem;
      font-size: 0.76rem;
      font-weight: 600;
      cursor: pointer;
    }

    .bulk-workbench-box {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
    }

    .bulk-head-row,
    .bulk-foot-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.5rem;
    }

    .bulk-foot-row small {
      color: #94a3b8;
      font-size: 0.72rem;
    }

    .bulk-area {
      width: 100%;
      background: #050811;
      border: 1px solid rgba(148, 163, 184, 0.22);
      border-radius: 8px;
      color: #e2e8f0;
      font-family: var(--font-mono);
      font-size: 0.76rem;
      padding: 0.6rem 0.75rem;
      resize: vertical;
    }

    /* =========================================================================
       2. LAUNCHPAD (EMPTY STATE)
       ========================================================================= */
    .launchpad-grid {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 0.9rem;
    }

    @media (max-width: 980px) {
      .launchpad-grid {
        grid-template-columns: 1fr;
      }
    }

    .lp-card {
      background: #0b1120;
      border: 1px solid rgba(148, 163, 184, 0.14);
      border-radius: 12px;
      padding: 1.05rem 1.15rem;
      display: flex;
      flex-direction: column;
      gap: 0.65rem;
    }

    .lp-head {
      display: flex;
      align-items: center;
      gap: 0.5rem;
    }

    .lp-head h3 {
      font-size: 0.9rem;
      margin: 0;
    }

    .lp-card p {
      font-size: 0.78rem;
      color: #94a3b8;
      line-height: 1.5;
      margin: 0;
      flex: 1;
    }

    .lp-actions {
      display: flex;
      flex-direction: column;
      gap: 0.38rem;
    }

    .lp-btn {
      display: flex;
      align-items: center;
      justify-content: space-between;
      background: rgba(15, 23, 42, 0.9);
      border: 1px solid rgba(148, 163, 184, 0.16);
      color: #e2e8f0;
      font-size: 0.74rem;
      font-weight: 600;
      padding: 0.45rem 0.68rem;
      border-radius: 8px;
      cursor: pointer;
      transition: all 0.15s;
    }

    .lp-btn:hover {
      border-color: #38bdf8;
      color: #38bdf8;
      background: rgba(56, 189, 248, 0.08);
    }

    /* LOADING & ERROR */
    .loading-ribbon {
      display: flex;
      align-items: center;
      gap: 0.85rem;
      background: #0f172a;
      border: 1px solid rgba(56, 189, 248, 0.35);
      border-radius: 12px;
      padding: 0.9rem 1.1rem;
    }

    .spinner-ring {
      width: 24px;
      height: 24px;
      border: 2.5px solid rgba(56, 189, 248, 0.2);
      border-top-color: #38bdf8;
      border-radius: 50%;
      animation: argosSpin 0.8s linear infinite;
      flex-shrink: 0;
    }

    .loading-copy strong {
      display: block;
      font-size: 0.85rem;
    }

    .loading-copy span {
      font-size: 0.75rem;
      color: #94a3b8;
    }

    .error-strip {
      display: flex;
      align-items: center;
      gap: 0.6rem;
      background: rgba(225, 29, 72, 0.14);
      border: 1px solid rgba(244, 63, 94, 0.45);
      color: #fecdd3;
      border-radius: 10px;
      padding: 0.65rem 0.9rem;
      font-size: 0.8rem;
    }

    .error-strip span {
      flex: 1;
    }

    /* =========================================================================
       3. TELEMETRY RIBBON & PERSPECTIVE TABS
       ========================================================================= */
    .telemetry-strip {
      background: #0b1120;
      border: 1px solid rgba(148, 163, 184, 0.14);
      border-radius: 12px;
      padding: 0.85rem 1rem;
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }

    .telemetry-kpis {
      display: grid;
      grid-template-columns: repeat(5, minmax(0, 1fr));
      gap: 0.65rem;
    }

    @media (max-width: 1120px) {
      .telemetry-kpis {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
    }

    .tkpi-card {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.12);
      border-radius: 10px;
      padding: 0.62rem 0.75rem;
      display: flex;
      flex-direction: column;
      gap: 0.24rem;
      min-width: 0;
    }

    .tkpi-card.clickable {
      cursor: pointer;
      transition: border-color 0.15s, transform 0.15s;
    }

    .tkpi-card.clickable:hover {
      border-color: rgba(56, 189, 248, 0.45);
      transform: translateY(-1px);
    }

    .tkpi-card.tkpi-alert {
      background: rgba(225, 29, 72, 0.09);
      border-color: rgba(244, 63, 94, 0.4);
    }

    .tkpi-label {
      font-size: 0.66rem;
      font-weight: 700;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      color: #64748b;
    }

    .tkpi-val {
      font-size: 0.92rem;
      font-weight: 800;
      color: #f8fafc;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .tkpi-sub {
      font-size: 0.68rem;
      color: #94a3b8;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .tkpi-foot {
      display: flex;
      align-items: center;
      gap: 0.35rem;
      flex-wrap: wrap;
    }

    .hash-mini {
      font-size: 0.64rem;
      color: #34d399;
    }

    .risk-bar-track {
      height: 5px;
      background: rgba(148, 163, 184, 0.15);
      border-radius: 999px;
      overflow: hidden;
      margin-top: 0.15rem;
    }

    .risk-bar-fill {
      height: 100%;
      border-radius: 999px;
      background: #10b981;
    }

    .risk-bar-fill.risk-crit,
    .risk-bar-fill.risk-high { background: #f43f5e; }
    .risk-bar-fill.risk-med { background: #f59e0b; }
    .risk-crit, .risk-high { color: #fb7185 !important; }
    .risk-med { color: #fbbf24 !important; }
    .risk-low { color: #34d399 !important; }

    .telemetry-actions-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.55rem;
      padding-top: 0.6rem;
      border-top: 1px solid rgba(148, 163, 184, 0.1);
    }

    .ta-left,
    .ta-right {
      display: flex;
      align-items: center;
      gap: 0.45rem;
      flex-wrap: wrap;
    }

    .btn-exec-primary {
      display: inline-flex;
      align-items: center;
      gap: 0.35rem;
      background: rgba(37, 99, 235, 0.22);
      border: 1px solid rgba(59, 130, 246, 0.48);
      color: #93c5fd;
      border-radius: 7px;
      padding: 0.36rem 0.7rem;
      font-size: 0.73rem;
      font-weight: 700;
      cursor: pointer;
    }

    .btn-exec-primary:hover:not(:disabled) {
      background: #2563eb;
      color: #ffffff;
    }

    .btn-exec-ai {
      display: inline-flex;
      align-items: center;
      gap: 0.35rem;
      background: rgba(139, 92, 246, 0.18);
      border: 1px solid rgba(168, 85, 247, 0.45);
      color: #d8b4fe;
      border-radius: 7px;
      padding: 0.36rem 0.7rem;
      font-size: 0.73rem;
      font-weight: 700;
      cursor: pointer;
    }

    .btn-exec-ai:hover:not(:disabled) {
      background: #7c3aed;
      color: #ffffff;
    }

    .inline-note-box {
      display: inline-flex;
      align-items: center;
      background: #060912;
      border: 1px solid rgba(148, 163, 184, 0.18);
      border-radius: 7px;
      overflow: hidden;
    }

    .note-input {
      background: transparent;
      border: none;
      outline: none;
      color: #e2e8f0;
      font-size: 0.72rem;
      padding: 0.34rem 0.6rem;
      min-width: 220px;
    }

    .btn-note-save {
      background: rgba(16, 185, 129, 0.16);
      border: none;
      border-left: 1px solid rgba(148, 163, 184, 0.18);
      color: #34d399;
      font-size: 0.7rem;
      font-weight: 700;
      padding: 0.36rem 0.6rem;
      cursor: pointer;
    }

    .btn-export {
      display: inline-flex;
      align-items: center;
      gap: 0.3rem;
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.18);
      color: #cbd5e1;
      font-size: 0.71rem;
      font-weight: 600;
      padding: 0.32rem 0.6rem;
      border-radius: 7px;
      cursor: pointer;
      text-decoration: none;
    }

    .btn-export:hover {
      border-color: #38bdf8;
      color: #38bdf8;
    }

    /* PERSPECTIVE TABS */
    .perspective-nav {
      display: flex;
      align-items: center;
      gap: 0.35rem;
      overflow-x: auto;
      background: #0b1120;
      border: 1px solid rgba(148, 163, 184, 0.14);
      border-radius: 11px;
      padding: 0.35rem;
    }

    .p-tab {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      background: transparent;
      border: 1px solid transparent;
      color: #94a3b8;
      font-size: 0.76rem;
      font-weight: 600;
      padding: 0.45rem 0.8rem;
      border-radius: 8px;
      cursor: pointer;
      white-space: nowrap;
      transition: all 0.15s;
    }

    .p-tab:hover {
      color: #f8fafc;
      background: rgba(255, 255, 255, 0.04);
    }

    .p-tab.active {
      background: #1e293b;
      border-color: rgba(56, 189, 248, 0.42);
      color: #ffffff;
    }

    .p-tab.p-tab-alert {
      color: #fda4af;
    }

    .p-tab.p-tab-alert.active {
      background: rgba(225, 29, 72, 0.2);
      border-color: rgba(244, 63, 94, 0.55);
      color: #ffffff;
    }

    .tab-counter {
      font-family: var(--font-mono);
      font-size: 0.66rem;
      background: rgba(148, 163, 184, 0.16);
      color: #cbd5e1;
      padding: 0.06rem 0.38rem;
      border-radius: 999px;
    }

    .tab-counter.danger {
      background: #e11d48;
      color: #ffffff;
      font-weight: 800;
    }

    /* =========================================================================
       4. PERSPECTIVE PANES & EXECUTIVE SYNTHESIS
       ========================================================================= */
    .perspective-pane {
      display: flex;
      flex-direction: column;
      gap: 0.9rem;
    }

    .pivot-banner {
      display: flex;
      align-items: center;
      gap: 0.5rem;
      background: rgba(37, 99, 235, 0.16);
      border: 1px solid rgba(56, 189, 248, 0.4);
      color: #bae6fd;
      padding: 0.55rem 0.85rem;
      border-radius: 9px;
      font-size: 0.78rem;
    }

    .exec-synthesis-grid {
      display: grid;
      grid-template-columns: repeat(3, minmax(0, 1fr));
      gap: 0.85rem;
    }

    @media (max-width: 1060px) {
      .exec-synthesis-grid {
        grid-template-columns: 1fr;
      }
    }

    .syn-card {
      background: #0b1120;
      border: 1px solid rgba(148, 163, 184, 0.14);
      border-radius: 12px;
      padding: 0.95rem 1.05rem;
      display: flex;
      flex-direction: column;
      gap: 0.65rem;
    }

    .syn-card.syn-danger {
      border-color: rgba(244, 63, 94, 0.38);
      background: linear-gradient(180deg, rgba(225, 29, 72, 0.07) 0%, #0b1120 100%);
    }

    .syn-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 0.5rem;
    }

    .syn-title {
      display: flex;
      align-items: center;
      gap: 0.45rem;
    }

    .syn-title h4 {
      font-size: 0.86rem;
      margin: 0;
    }

    .syn-desc {
      font-size: 0.76rem;
      color: #94a3b8;
      line-height: 1.48;
      margin: 0;
    }

    .verdict-pill {
      font-size: 0.64rem;
      font-weight: 800;
      padding: 0.16rem 0.5rem;
      border-radius: 999px;
      letter-spacing: 0.04em;
    }

    .verdict-pill.vp-danger {
      background: rgba(225, 29, 72, 0.22);
      border: 1px solid rgba(244, 63, 94, 0.5);
      color: #fecdd3;
    }

    .verdict-pill.vp-clean {
      background: rgba(16, 185, 129, 0.16);
      border: 1px solid rgba(16, 185, 129, 0.45);
      color: #a7f3d0;
    }

    .mini-list {
      display: flex;
      flex-direction: column;
      gap: 0.35rem;
    }

    .mini-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 0.5rem;
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.1);
      border-radius: 7px;
      padding: 0.36rem 0.55rem;
      font-size: 0.73rem;
      color: #cbd5e1;
    }

    .mr-left {
      display: flex;
      align-items: center;
      gap: 0.4rem;
      min-width: 0;
    }

    .mr-cat {
      font-size: 0.62rem;
      font-weight: 700;
      color: #38bdf8;
      background: rgba(56, 189, 248, 0.12);
      padding: 0.08rem 0.35rem;
      border-radius: 4px;
      flex-shrink: 0;
    }

    .mr-label {
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .mr-actions {
      display: inline-flex;
      gap: 0.25rem;
      flex-shrink: 0;
    }

    .btn-mini-act {
      background: rgba(148, 163, 184, 0.12);
      border: 1px solid rgba(148, 163, 184, 0.2);
      color: #e2e8f0;
      border-radius: 5px;
      padding: 0.12rem 0.36rem;
      font-size: 0.68rem;
      cursor: pointer;
      text-decoration: none;
    }

    .btn-mini-act:hover {
      border-color: #38bdf8;
      color: #38bdf8;
    }

    .btn-syn-jump {
      margin-top: auto;
      display: flex;
      align-items: center;
      justify-content: space-between;
      background: rgba(30, 41, 59, 0.7);
      border: 1px solid rgba(148, 163, 184, 0.18);
      color: #e2e8f0;
      font-size: 0.73rem;
      font-weight: 700;
      padding: 0.45rem 0.68rem;
      border-radius: 8px;
      cursor: pointer;
      transition: all 0.15s;
    }

    .btn-syn-jump:hover {
      border-color: #38bdf8;
      color: #38bdf8;
    }

    /* =========================================================================
       5. DATA BREACHES HUB & STRUCTURED TABLES
       ========================================================================= */
    .inline-breach-bar {
      display: flex;
      align-items: center;
      gap: 0.6rem;
      flex-wrap: wrap;
      background: #0b1120;
      border: 1px solid rgba(148, 163, 184, 0.14);
      border-radius: 10px;
      padding: 0.65rem 0.9rem;
    }

    .ibb-label {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      font-size: 0.76rem;
      font-weight: 700;
      color: #cbd5e1;
    }

    .breach-verdict-hero {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1.2rem;
      flex-wrap: wrap;
      padding: 1.15rem 1.3rem;
      border-radius: 12px;
      background: #0b1120;
      border: 1px solid rgba(148, 163, 184, 0.18);
    }

    .breach-verdict-hero.has-breach {
      background: linear-gradient(135deg, rgba(225, 29, 72, 0.14) 0%, rgba(15, 23, 42, 0.96) 65%);
      border-color: rgba(244, 63, 94, 0.48);
    }

    .breach-verdict-hero.clean-breach {
      background: linear-gradient(135deg, rgba(16, 185, 129, 0.1) 0%, rgba(15, 23, 42, 0.96) 65%);
      border-color: rgba(16, 185, 129, 0.35);
    }

    .bvh-left {
      flex: 1;
      min-width: 280px;
      display: flex;
      flex-direction: column;
      gap: 0.45rem;
    }

    .bvh-eyebrow {
      display: flex;
      align-items: center;
      gap: 0.45rem;
      flex-wrap: wrap;
    }

    .bvh-title {
      font-size: 1.08rem;
      margin: 0;
      line-height: 1.35;
    }

    .bvh-sub {
      font-size: 0.78rem;
      color: #cbd5e1;
      margin: 0;
      line-height: 1.5;
    }

    .bvh-stats {
      display: flex;
      gap: 0.6rem;
    }

    .bvh-stat-box {
      background: rgba(6, 9, 18, 0.72);
      border: 1px solid rgba(148, 163, 184, 0.16);
      border-radius: 10px;
      padding: 0.65rem 0.9rem;
      min-width: 92px;
      text-align: center;
      display: flex;
      flex-direction: column;
    }

    .bvh-stat-box strong {
      font-size: 1.35rem;
      font-family: var(--font-mono);
      color: #f8fafc;
    }

    .bvh-stat-box span {
      font-size: 0.68rem;
      color: #94a3b8;
      text-transform: uppercase;
    }

    /* PANEL CARDS & TABLES */
    .panel-card {
      background: #0b1120;
      border: 1px solid rgba(148, 163, 184, 0.14);
      border-radius: 12px;
      padding: 1rem 1.15rem;
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }

    .panel-card.border-danger {
      border-color: rgba(244, 63, 94, 0.4);
    }

    .panel-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.6rem;
    }

    .panel-head h3 {
      display: flex;
      align-items: center;
      gap: 0.45rem;
      font-size: 0.92rem;
      margin: 0;
    }

    .panel-head small {
      display: block;
      font-size: 0.73rem;
      color: #94a3b8;
      margin-top: 0.15rem;
    }

    .data-table-wrap {
      overflow-x: auto;
      border: 1px solid rgba(148, 163, 184, 0.12);
      border-radius: 9px;
    }

    .argos-table {
      width: 100%;
      border-collapse: collapse;
      font-size: 0.76rem;
      text-align: left;
    }

    .argos-table th {
      background: #0f172a;
      color: #94a3b8;
      font-size: 0.68rem;
      font-weight: 700;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      padding: 0.55rem 0.75rem;
      border-bottom: 1px solid rgba(148, 163, 184, 0.14);
    }

    .argos-table td {
      padding: 0.55rem 0.75rem;
      border-bottom: 1px solid rgba(148, 163, 184, 0.08);
      color: #e2e8f0;
    }

    .argos-table tr:last-child td {
      border-bottom: none;
    }

    .status-pill {
      display: inline-block;
      font-size: 0.63rem;
      font-weight: 800;
      padding: 0.14rem 0.46rem;
      border-radius: 999px;
      background: rgba(148, 163, 184, 0.14);
      color: #94a3b8;
    }

    .status-pill.st-hit {
      background: rgba(225, 29, 72, 0.2);
      border: 1px solid rgba(244, 63, 94, 0.45);
      color: #fecdd3;
    }

    .status-pill.st-clean {
      background: rgba(16, 185, 129, 0.16);
      border: 1px solid rgba(16, 185, 129, 0.4);
      color: #a7f3d0;
    }

    .status-pill.st-warn {
      background: rgba(245, 158, 11, 0.16);
      border: 1px solid rgba(245, 158, 11, 0.4);
      color: #fde68a;
    }

    /* BREACH INCIDENT CARDS */
    .breach-incidents-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
      gap: 0.75rem;
    }

    .breach-incident-card {
      background: #0f172a;
      border: 1px solid rgba(244, 63, 94, 0.25);
      border-radius: 10px;
      padding: 0.85rem 0.95rem;
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
    }

    .bic-top {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 0.5rem;
    }

    .bic-name {
      font-size: 0.88rem;
      margin: 0;
      color: #ffffff;
    }

    .bic-domain {
      font-size: 0.7rem;
      color: #94a3b8;
    }

    .bic-badges {
      display: flex;
      gap: 0.3rem;
      flex-wrap: wrap;
    }

    .bic-desc {
      font-size: 0.74rem;
      color: #cbd5e1;
      line-height: 1.45;
      margin: 0;
    }

    .bic-meta-row {
      display: flex;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.5rem;
      font-size: 0.71rem;
      color: #94a3b8;
    }

    .tag-cloud {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 0.32rem;
    }

    .tag-danger {
      font-size: 0.67rem;
      font-weight: 700;
      background: rgba(244, 63, 94, 0.15);
      border: 1px solid rgba(244, 63, 94, 0.36);
      color: #fecdd3;
      padding: 0.14rem 0.45rem;
      border-radius: 5px;
    }

    .clickable-tag {
      cursor: pointer;
    }

    /* PORTALS GRID ("ONDE E COMO CONSULTAR") */
    .portals-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
      gap: 0.7rem;
    }

    .portal-card {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.16);
      border-radius: 10px;
      padding: 0.85rem 0.95rem;
      display: flex;
      flex-direction: column;
      gap: 0.45rem;
    }

    .pc-cat {
      font-size: 0.63rem;
      font-weight: 800;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      color: #38bdf8;
    }

    .pc-top h4 {
      font-size: 0.88rem;
      margin: 0.15rem 0 0 0;
    }

    .pc-how {
      font-size: 0.73rem;
      color: #94a3b8;
      line-height: 1.45;
      margin: 0;
      flex: 1;
    }

    .btn-portal-launch {
      display: inline-flex;
      align-items: center;
      justify-content: space-between;
      background: rgba(37, 99, 235, 0.16);
      border: 1px solid rgba(56, 189, 248, 0.35);
      color: #bae6fd;
      border-radius: 7px;
      padding: 0.42rem 0.68rem;
      font-size: 0.73rem;
      font-weight: 700;
      text-decoration: none;
      transition: all 0.14s;
    }

    .btn-portal-launch:hover {
      background: #2563eb;
      color: #ffffff;
    }

    /* SHARED GRIDS, KV CELLS & ACCOUNTS */
    .two-col-grid {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 0.85rem;
    }

    @media (max-width: 960px) {
      .two-col-grid {
        grid-template-columns: 1fr;
      }
    }

    .kv-strip-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
      gap: 0.55rem;
    }

    .kv-cell {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.1);
      border-radius: 8px;
      padding: 0.5rem 0.65rem;
      display: flex;
      flex-direction: column;
      gap: 0.18rem;
    }

    .kv-cell span {
      font-size: 0.66rem;
      color: #64748b;
      text-transform: uppercase;
      font-weight: 700;
    }

    .kv-cell strong,
    .kv-cell code {
      font-size: 0.78rem;
      color: #f1f5f9;
      word-break: break-all;
    }

    .kv-inline-act {
      display: flex;
      align-items: center;
      gap: 0.4rem;
      flex-wrap: wrap;
    }

    .btn-mini-pivot {
      background: rgba(56, 189, 248, 0.14);
      border: 1px solid rgba(56, 189, 248, 0.38);
      color: #7dd3fc;
      border-radius: 6px;
      padding: 0.2rem 0.5rem;
      font-size: 0.69rem;
      font-weight: 700;
      cursor: pointer;
    }

    .btn-mini-pivot:hover {
      background: #0284c7;
      color: #ffffff;
    }

    .fp-controls {
      display: flex;
      align-items: center;
      gap: 0.4rem;
      flex-wrap: wrap;
    }

    .add-select-mini {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.22);
      color: #e2e8f0;
      border-radius: 7px;
      padding: 0.28rem 0.5rem;
      font-size: 0.72rem;
    }

    .accounts-compact-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(215px, 1fr));
      gap: 0.55rem;
    }

    .acc-chip-card {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.1);
      border-radius: 8px;
      padding: 0.55rem 0.68rem;
      display: flex;
      flex-direction: column;
      gap: 0.28rem;
      opacity: 0.65;
    }

    .acc-chip-card.confirmed {
      opacity: 1;
      border-color: rgba(16, 185, 129, 0.35);
    }

    .acc-row-top,
    .acc-row-foot {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 0.4rem;
      font-size: 0.76rem;
    }

    .acc-chip-card small {
      font-size: 0.68rem;
      color: #94a3b8;
    }

    .acc-ext-link {
      font-size: 0.69rem;
      font-weight: 700;
      color: #38bdf8;
    }

    .piv-pill {
      display: inline-flex;
      align-items: center;
      gap: 0.32rem;
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.18);
      border-radius: 6px;
      padding: 0.18rem 0.45rem;
      font-size: 0.72rem;
    }

    .piv-pill button {
      background: transparent;
      border: none;
      color: #fbbf24;
      cursor: pointer;
      font-size: 0.72rem;
      padding: 0 2px;
    }

    .dns-records-box {
      display: flex;
      flex-direction: column;
      gap: 0.3rem;
    }

    .dns-row {
      display: flex;
      align-items: center;
      gap: 0.5rem;
      background: #0f172a;
      padding: 0.32rem 0.55rem;
      border-radius: 6px;
      font-size: 0.74rem;
    }

    .dns-badge {
      font-family: var(--font-mono);
      font-size: 0.65rem;
      font-weight: 800;
      color: #38bdf8;
      background: rgba(56, 189, 248, 0.14);
      padding: 0.08rem 0.38rem;
      border-radius: 4px;
      min-width: 42px;
      text-align: center;
    }

    .sub-box,
    .stealer-card {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.12);
      border-radius: 9px;
      padding: 0.7rem 0.85rem;
    }

    .sc-top {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 0.5rem;
      font-size: 0.8rem;
    }

    .sc-meta {
      display: flex;
      flex-wrap: wrap;
      gap: 0.65rem;
      font-size: 0.71rem;
      color: #94a3b8;
      margin-top: 0.3rem;
    }

    .sub-table-title {
      font-size: 0.82rem;
      margin: 0 0 0.5rem 0;
    }

    .ioc-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
      gap: 0.65rem;
    }

    .warn-list {
      display: flex;
      flex-direction: column;
      gap: 0.3rem;
    }

    .warn-row {
      background: rgba(245, 158, 11, 0.12);
      border: 1px solid rgba(245, 158, 11, 0.35);
      color: #fde68a;
      padding: 0.4rem 0.65rem;
      border-radius: 7px;
      font-size: 0.75rem;
    }

    .mentions-table-list {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
    }

    .mention-row {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.1);
      border-radius: 8px;
      padding: 0.65rem 0.8rem;
      display: flex;
      flex-direction: column;
      gap: 0.25rem;
    }

    .mr-badges {
      display: flex;
      align-items: center;
      gap: 0.45rem;
    }

    .mr-title {
      font-size: 0.84rem;
      font-weight: 700;
      color: #60a5fa;
    }

    .mr-snip {
      font-size: 0.75rem;
      color: #94a3b8;
      margin: 0;
      line-height: 1.45;
    }

    .code-dump {
      background: #050811;
      border: 1px solid rgba(148, 163, 184, 0.16);
      border-radius: 7px;
      padding: 0.6rem;
      font-size: 0.71rem;
      color: #cbd5e1;
      overflow-x: auto;
    }

    .empty-perspective {
      background: #0b1120;
      border: 1px dashed rgba(148, 163, 184, 0.2);
      border-radius: 12px;
      padding: 1.6rem;
      text-align: center;
      font-size: 0.82rem;
      color: #94a3b8;
    }

    .ai-empty-cta {
      display: flex;
      flex-direction: column;
      align-items: center;
      text-align: center;
      gap: 0.65rem;
      padding: 1.5rem 1rem;
      max-width: 620px;
      margin: 0 auto;
    }

    .ai-empty-cta p {
      font-size: 0.8rem;
      color: #94a3b8;
      line-height: 1.5;
      margin: 0;
    }

    .ai-blocks-stack {
      display: flex;
      flex-direction: column;
      gap: 0.55rem;
    }

    .ai-axis-card {
      background: #0f172a;
      border: 1px solid rgba(148, 163, 184, 0.12);
      border-radius: 9px;
      padding: 0.75rem 0.9rem;
    }

    .aac-head {
      display: flex;
      align-items: center;
      gap: 0.45rem;
      margin-bottom: 0.35rem;
      font-size: 0.82rem;
    }

    .aac-body {
      font-size: 0.78rem;
      color: #cbd5e1;
      line-height: 1.55;
      margin: 0;
    }

    .clean-bullet-list {
      margin: 0;
      padding-left: 1.1rem;
      display: flex;
      flex-direction: column;
      gap: 0.35rem;
      font-size: 0.76rem;
      color: #cbd5e1;
    }
  `],
})
export class OsintExplorerComponent implements OnInit {
  private readonly api = inject(ApiService);

  inputMode: InputWorkbenchMode = 'omni';
  activeTab: WorkspacePerspective = 'overview';

  capabilities: ArgosCapabilitiesResponse | null = null;

  // Omnibox
  omniQuery = '';
  isLoadingOmni = false;
  isPivotingNode = false;
  pivotingNodeLabel = '';
  errorMessage: string | null = null;

  omniResult: OmniSearchResponse | null = null;
  currentGraphData: EntityGraphData | null = null;
  investigationTrail: string[] = [];

  // Data Breaches & k-Anonymity Password Checker
  breachTargetInput = '';
  isLoadingBreachCheck = false;
  standaloneBreachResult: ThreatIntelResponse | null = null;

  pwnedPasswordInput = '';
  showPasswordPlain = false;
  isLoadingPasswordCheck = false;
  passwordCheckResult: PwnedPasswordResponse | null = null;

  // File & Bulk Forensics
  selectedFile: File | null = null;
  isDraggingFile = false;
  checkUploadedHashThreatIntel = true;
  bulkSourceLabel = 'Incidente / Lote de IOCs';
  bulkRawText = '';

  // Cases, Custody & BYOK Keys Vault
  savedCases: OsintCaseSummary[] = [];
  showCasesDrawer = false;
  showByokDrawer = false;
  byokStatus: ByokKeysStatusResponse | null = null;
  byokDraftInputs: Record<string, string> = {};
  byokSavedFeedback = false;
  analystNotes = '';
  caseSavedFeedback = false;

  // Sub-filters inside perspectives
  selectedCategory = 'all';
  onlyConfirmedFootprint = true;
  footprintSearchQuery = '';
  subdomainFilterQuery = '';
  mentionSearchQuery = '';
  selectedDorkPresetFilter = 'all';

  // AI Assessment
  isLoadingAiAssessment = false;
  aiAssessment: ArgosAiAssessmentResponse | null = null;
  selectedAiModel = 'gemini-3.5-flash';
  customAiToken = '';

  ngOnInit(): void {
    this.fetchSavedCases();
    this.api.getArgosCapabilities().subscribe({
      next: (caps) => {
        this.capabilities = caps;
        if (caps.byok_keys) {
          this.byokStatus = caps.byok_keys;
        }
      },
      error: () => {},
    });
    this.api.getOsintKeys().subscribe({
      next: (ks) => (this.byokStatus = ks),
      error: () => {},
    });
  }

  toggleByokDrawer(): void {
    this.showByokDrawer = !this.showByokDrawer;
    if (this.showByokDrawer) {
      this.showCasesDrawer = false;
      this.api.getOsintKeys().subscribe({
        next: (ks) => (this.byokStatus = ks),
        error: () => {},
      });
    }
  }

  saveByokKeys(): void {
    const payload: Record<string, string | null> = {};
    for (const [k, v] of Object.entries(this.byokDraftInputs)) {
      if (v && v.trim()) {
        payload[k] = v.trim();
      }
    }
    if (Object.keys(payload).length === 0) return;
    this.api.updateOsintKeys(payload).subscribe({
      next: (updated) => {
        this.byokStatus = updated;
        this.byokDraftInputs = {};
        this.byokSavedFeedback = true;
        setTimeout(() => (this.byokSavedFeedback = false), 2200);
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha ao atualizar chaves OSINT.';
      },
    });
  }

  /**
   * Retorna a inteligência de vazamentos ativa (seja de busca standalone rápida ou do dossiê 360°).
   */
  get activeThreatIntel(): ThreatIntelResponse | null {
    return this.standaloneBreachResult || this.omniResult?.threat_intelligence || null;
  }

  get totalBreachSignals(): number {
    const ti = this.activeThreatIntel;
    if (!ti) return 0;
    return (ti.breaches_found || 0) + (ti.stealers_found || 0) + (ti.combo_exposures_count ? 1 : 0);
  }

  getEffectiveRiskScore(): number {
    let score = this.activeThreatIntel?.risk_score || 0;
    if (this.omniResult?.ip_threat_intelligence?.total_vulns) {
      score = Math.max(score, Math.min(95, 45 + this.omniResult.ip_threat_intelligence.total_vulns * 10));
    }
    if (this.omniResult?.hash_intelligence?.verdict === 'MALICIOUS') {
      score = Math.max(score, 95);
    }
    if (this.omniResult?.cve_intelligence?.cvss_score) {
      score = Math.max(score, Math.round(this.omniResult.cve_intelligence.cvss_score * 10));
    }
    if (this.omniResult?.file_forensics?.risk_level === 'CRITICAL') {
      score = Math.max(score, 90);
    } else if (this.omniResult?.file_forensics?.risk_level === 'HIGH') {
      score = Math.max(score, 68);
    }
    return Math.min(100, score);
  }

  getEffectiveRiskLevel(): string {
    const s = this.getEffectiveRiskScore();
    if (s >= 75) return 'CRITICAL';
    if (s >= 45) return 'HIGH';
    if (s >= 20) return 'MEDIUM';
    return 'LOW';
  }

  getRiskColorClass(): string {
    const lvl = this.getEffectiveRiskLevel();
    if (lvl === 'CRITICAL') return 'risk-crit';
    if (lvl === 'HIGH') return 'risk-high';
    if (lvl === 'MEDIUM') return 'risk-med';
    return 'risk-low';
  }

  hasCorporateOrLegalData(): boolean {
    if (!this.omniResult) return false;
    return Boolean(
      this.omniResult.corporate_intelligence?.status === 'success' ||
      this.omniResult.rdap_intelligence?.status === 'success' ||
      this.omniResult.technical_intelligence?.kind === 'cpf' ||
      this.omniResult.brazil_public_intelligence?.gazettes_found ||
      this.omniResult.brazil_public_intelligence?.direct_portals?.length
    );
  }

  getTopDiscoveredLinks(): Array<{ badge: string; label: string; pivot: string; url?: string | null }> {
    if (!this.omniResult) return [];
    const out: Array<{ badge: string; label: string; pivot: string; url?: string | null }> = [];

    for (const s of this.omniResult.corporate_intelligence?.qsa || []) {
      out.push({ badge: 'QSA', label: `${s.nome} (${s.qualificacao})`, pivot: s.nome });
      if (out.length >= 5) return out;
    }

    for (const em of this.omniResult.email_intelligence?.found || []) {
      out.push({ badge: 'EMAIL', label: `${em.service}: ${em.indicator}`, pivot: this.omniResult.target, url: em.url });
      if (out.length >= 5) return out;
    }

    for (const b of this.omniResult.bio_intelligence?.socials || []) {
      out.push({ badge: b.platform.toUpperCase(), label: b.handle || b.url, pivot: b.handle ? `@${b.handle}` : b.url, url: b.url });
      if (out.length >= 5) return out;
    }

    for (const fp of this.omniResult.digital_footprint?.found || []) {
      out.push({ badge: fp.category.toUpperCase(), label: fp.name, pivot: `@${this.omniResult.digital_footprint?.username}`, url: fp.url });
      if (out.length >= 5) return out;
    }

    return out;
  }

  objectEntries(obj: Record<string, any> | null | undefined): Array<[string, any]> {
    if (!obj || typeof obj !== 'object') return [];
    return Object.entries(obj);
  }

  iocGroups(byType: Record<string, string[]> | null | undefined): Array<{ category: string; items: string[] }> {
    if (!byType || typeof byType !== 'object') return [];
    return Object.entries(byType).map(([category, items]) => ({
      category,
      items: Array.isArray(items) ? items : [],
    }));
  }

  // =========================================================================
  // Data Breaches Standalone & Password k-Anonymity
  // =========================================================================

  openQuickBreachDemo(target: string): void {
    this.inputMode = 'breach';
    this.breachTargetInput = target;
    this.runStandaloneBreachLookup();
  }

  runStandaloneBreachLookup(): void {
    const q = this.breachTargetInput.trim();
    if (!q || this.isLoadingBreachCheck) return;

    this.errorMessage = null;
    this.isLoadingBreachCheck = true;

    this.api.checkDataBreaches(q, 'auto').subscribe({
      next: (res) => {
        this.standaloneBreachResult = res;
        if (this.omniResult && this.omniResult.target.toLowerCase() === res.target.toLowerCase()) {
          this.omniResult.threat_intelligence = res;
        }
        this.activeTab = 'breaches';
        this.isLoadingBreachCheck = false;
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha ao consultar fontes de Data Breach.';
        this.isLoadingBreachCheck = false;
      },
    });
  }

  onGraphBreachInspect(query: string): void {
    this.breachTargetInput = query;
    this.runStandaloneBreachLookup();
  }

  runPwnedPasswordAudit(): void {
    const raw = this.pwnedPasswordInput.trim();
    if (!raw || this.isLoadingPasswordCheck) return;

    this.isLoadingPasswordCheck = true;
    this.api.checkPwnedPassword(raw).subscribe({
      next: (res) => {
        this.passwordCheckResult = res;
        this.isLoadingPasswordCheck = false;
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha ao consultar HIBP k-Anonymity.';
        this.isLoadingPasswordCheck = false;
      },
    });
  }

  // =========================================================================
  // Omnibox 360° & Graph Pivoting
  // =========================================================================

  get liveClassification(): LiveClassificationPreview {
    const q = (this.omniQuery || '').trim();
    if (!q) {
      return {
        type: 'unknown',
        badgeText: 'Auto-Detecção',
        icon: 'sparkles',
        accentColor: '#38bdf8',
        transforms: [
          'Data Breaches (XON/LeakCheck/HudsonRock/COMB)',
          'CNPJ/QSA & RDAP .br',
          'DNS/SSL/Shodan',
          '100+ Redes Sociais',
          'Grafo 3.0',
        ],
      };
    }

    const digits = q.replace(/\D/g, '');

    if (/^eyJ[A-Za-z0-9_-]{8,}\.eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]*$/.test(q)) {
      return {
        type: 'jwt',
        badgeText: 'JWT Token',
        icon: 'lock',
        accentColor: '#f59e0b',
        transforms: ['Decode Offline', 'Auditoria Algoritmo/Exp', 'Extração de Claims'],
      };
    }

    if (/^[\w.+-]+@[\w.-]+\.[a-zA-Z]{2,}$/.test(q)) {
      return {
        type: 'email',
        badgeText: 'E-mail',
        icon: 'mail',
        accentColor: '#f59e0b',
        transforms: [
          'XposedOrNot + LeakCheck + HudsonRock + COMB',
          'MX / SPF / DMARC',
          'Gravatar / GitHub / Keybase / PGP',
          'Pivô @Username & Domínio',
        ],
      };
    }

    if (/^CVE-\d{4}-\d{4,7}$/i.test(q)) {
      return {
        type: 'cve',
        badgeText: 'CVE',
        icon: 'alert-triangle',
        accentColor: '#f43f5e',
        transforms: ['CIRCL / NVD CVSS', 'FIRST EPSS Score', 'PoC & Exploit References'],
      };
    }

    if (
      /^0x[a-fA-F0-9]{40}$/.test(q) ||
      /^(?:bc1[ac-hj-np-z02-9]{25,62}|[13][a-km-zA-HJ-NP-Z1-9]{26,34})$/.test(q) ||
      /^T[1-9A-HJ-NP-Za-km-z]{33}$/.test(q) ||
      /^sol:/i.test(q)
    ) {
      return {
        type: 'crypto',
        badgeText: 'Carteira Cripto',
        icon: 'lock',
        accentColor: '#06b6d4',
        transforms: ['Saldo & TXs On-Chain', 'EOA vs Smart Contract', 'Exploradores Públicos'],
      };
    }

    if (/^(?:[a-fA-F0-9]{32}|[a-fA-F0-9]{40}|[a-fA-F0-9]{64})$/.test(q)) {
      return {
        type: 'hash',
        badgeText: 'Hash Forense',
        icon: 'shield',
        accentColor: '#f97316',
        transforms: ['CIRCL NSRL', 'MalwareBazaar', 'ThreatFox IOCs'],
      };
    }

    if (/^AS\d{1,10}$/i.test(q)) {
      return {
        type: 'asn',
        badgeText: 'BGP ASN',
        icon: 'network',
        accentColor: '#38bdf8',
        transforms: ['RIPEstat Holder', 'Prefixos BGP Anunciados', 'PeeringDB'],
      };
    }

    if (/^(?:\d{1,3}\.){3}\d{1,3}\/\d{1,2}$/.test(q) || (/^[0-9a-fA-F:]+\/\d{1,3}$/.test(q) && q.includes(':'))) {
      return {
        type: 'cidr',
        badgeText: 'Bloco CIDR',
        icon: 'network',
        accentColor: '#38bdf8',
        transforms: ['Cálculo de Sub-rede', 'ASN Origem RIPEstat'],
      };
    }

    if (/^(?:[0-9a-fA-F]{2}[:-]){5}[0-9a-fA-F]{2}$/.test(q)) {
      return {
        type: 'mac',
        badgeText: 'MAC Address',
        icon: 'cpu',
        accentColor: '#a855f7',
        transforms: ['IEEE OUI Vendor', 'Detecção MAC Randomizado'],
      };
    }

    if (/^\s*-?\d{1,2}\.\d+\s*,\s*-?\d{1,3}\.\d+\s*$/.test(q)) {
      return {
        type: 'coordinates',
        badgeText: 'GPS Coords',
        icon: 'map-pin',
        accentColor: '#10b981',
        transforms: ['Nominatim Reverse Geocode', 'Satélite / StreetView / SunCalc'],
      };
    }

    if (/^\d{5}-\d{3}$/.test(q)) {
      return {
        type: 'cep',
        badgeText: 'CEP Brasil',
        icon: 'map-pin',
        accentColor: '#10b981',
        transforms: ['BrasilAPI CEP v2 + Coords', 'Links GEOINT'],
      };
    }

    if (/^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$/.test(q) || (/^[0-9a-fA-F:]{3,39}$/.test(q) && q.includes(':'))) {
      return {
        type: 'ip',
        badgeText: 'Endereço IP',
        icon: 'cpu',
        accentColor: '#f43f5e',
        transforms: ['GeoIP + ASN + PTR', 'Shodan Portas & CVEs', 'Threat Dorks'],
      };
    }

    const isFormattedCnpj = /^\d{2}\.\d{3}\.\d{3}\/\d{4}-\d{2}$/.test(q);
    const isRawCnpj = digits.length === 14 && !q.startsWith('+') && (q.includes('/') || digits.slice(8, 11) === '000');
    if (isFormattedCnpj || isRawCnpj) {
      return {
        type: 'cnpj',
        badgeText: 'CNPJ / QSA',
        icon: 'briefcase',
        accentColor: '#a855f7',
        transforms: ['BrasilAPI / ReceitaWS', 'Quadro Societário QSA', 'Jusbrasil & DOU Dorks'],
      };
    }

    if (/^\d{3}\.\d{3}\.\d{3}-\d{2}$/.test(q)) {
      return {
        type: 'cpf',
        badgeText: 'CPF',
        icon: 'user',
        accentColor: '#a855f7',
        transforms: ['Validação Matemática & Região Fiscal', 'DOU & Processos Públicos'],
      };
    }

    if (/^https?:\/\//i.test(q) || /^(www\.|linktr\.ee\/|beacons\.ai\/|instagram\.com\/|x\.com\/|github\.com\/)/i.test(q)) {
      return {
        type: 'url',
        badgeText: 'URL / Bio',
        icon: 'external-link',
        accentColor: '#ec4899',
        transforms: ['Bio Links & Trackers GA4/GTM', 'Wayback Machine CDX', 'Domínio & SSL'],
      };
    }

    if (/^[+\d()\s.-]{8,24}$/.test(q) && digits.length >= 8 && digits.length <= 15) {
      return {
        type: 'phone',
        badgeText: 'Telefone',
        icon: 'phone',
        accentColor: '#10b981',
        transforms: ['E.164 & Operadora', 'DDD Região', 'WhatsApp & Telegram'],
      };
    }

    if (!q.startsWith('@') && !q.includes(' ') && /^(?:[a-zA-Z0-9-]+\.)+[a-zA-Z]{2,}$/.test(q)) {
      const isBr = q.toLowerCase().endsWith('.br');
      return {
        type: 'domain',
        badgeText: isBr ? 'Domínio .BR' : 'Domínio',
        icon: 'globe',
        accentColor: '#10b981',
        transforms: isBr
          ? ['RDAP Registro.br + Auto-Pivot QSA', 'DNS/SSL/OWASP', 'crt.sh Subdomínios', 'HudsonRock Domain Leaks']
          : ['DNS/SSL/OWASP', 'Shodan Portas/CVEs', 'crt.sh Subdomínios', 'HudsonRock Domain Leaks'],
      };
    }

    if (q.startsWith('@') || (!q.includes(' ') && /^[a-zA-Z0-9_.-]{2,40}$/.test(q))) {
      return {
        type: 'username',
        badgeText: 'Username',
        icon: 'user',
        accentColor: '#6366f1',
        transforms: ['100+ Redes Sociais', 'LeakCheck + HudsonRock + COMB', 'Linktree Bio', 'Dorks'],
      };
    }

    return {
      type: 'entity',
      badgeText: 'Nome / Marca',
      icon: 'briefcase',
      accentColor: '#8b5cf6',
      transforms: ['Reputação & Fraude', 'Jusbrasil / DOU', 'Imprensa & PDFs'],
    };
  }

  onOmniKeydown(event: KeyboardEvent): void {
    if (event.key === 'Enter' && (event.isComposing || event.keyCode === 229)) {
      event.preventDefault();
    }
  }

  tryPreset(value: string): void {
    this.inputMode = 'omni';
    this.omniQuery = value;
    this.runOmniSearch(false);
  }

  clearSearch(): void {
    this.omniQuery = '';
    this.errorMessage = null;
  }

  runOmniSearch(expandGraph = false): void {
    const q = this.omniQuery.trim();
    if (!q) return;

    this.errorMessage = null;
    this.aiAssessment = null;
    this.standaloneBreachResult = null;

    if (!this.investigationTrail.includes(q)) {
      this.investigationTrail = [...this.investigationTrail.slice(-5), q];
    }

    if (expandGraph && this.currentGraphData) {
      this.isPivotingNode = true;
      this.pivotingNodeLabel = q;
    } else {
      this.isLoadingOmni = true;
      this.activeTab = 'overview';
    }

    this.api.omniSearch(q, expandGraph ? this.omniResult?.case_id : undefined).subscribe({
      next: (res) => {
        this.breachTargetInput = res.target;
        if (expandGraph && this.currentGraphData && res.entity_graph) {
          this.currentGraphData = this.mergeGraphs(this.currentGraphData, res.entity_graph);
          this.omniResult = {
            ...res,
            case_id: this.omniResult?.case_id || res.case_id,
            entity_graph: this.currentGraphData,
          };
          this.persistCurrentCase();
        } else {
          this.omniResult = res;
          this.currentGraphData = res.entity_graph || null;
          this.analystNotes = res.analyst_notes || '';
          this.fetchSavedCases();
        }
        this.isLoadingOmni = false;
        this.isPivotingNode = false;
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha ao executar Transforms para o alvo informado.';
        this.isLoadingOmni = false;
        this.isPivotingNode = false;
      },
    });
  }

  pivotToTarget(targetQuery: string, expand: boolean): void {
    if (!targetQuery) return;
    this.omniQuery = targetQuery;
    if (expand) {
      this.activeTab = 'overview';
    }
    this.runOmniSearch(expand);
  }

  onGraphNodePivot(event: { query: string; expand: boolean; node: GraphNode }): void {
    this.pivotToTarget(event.query, event.expand);
  }

  private mergeGraphs(base: EntityGraphData, incoming: EntityGraphData): EntityGraphData {
    const nodeMap = new Map<string, GraphNode>();
    for (const n of base.nodes) {
      nodeMap.set(n.id, { ...n });
    }
    for (const n of incoming.nodes) {
      if (!nodeMap.has(n.id)) {
        const mergedType = n.type === 'target' && n.id !== `target_${base.target.toLowerCase()}` ? 'social_account' : n.type;
        nodeMap.set(n.id, { ...n, type: mergedType });
      } else {
        const existing = nodeMap.get(n.id)!;
        if (existing.type !== 'target') {
          existing.bridge = true;
        }
      }
    }

    const edgeKeys = new Set<string>();
    const mergedEdges: GraphEdge[] = [];
    for (const e of [...base.edges, ...incoming.edges]) {
      const key = `${e.source}->${e.target}:${e.relationship}`;
      if (!edgeKeys.has(key)) {
        edgeKeys.add(key);
        mergedEdges.push({ ...e });
      }
    }

    const baseRootId = base.nodes.find(n => n.type === 'target')?.id;
    const incomingRootId = incoming.nodes.find(n => n.type === 'target')?.id;
    if (baseRootId && incomingRootId && baseRootId !== incomingRootId) {
      const pivotEdgeKey = `${baseRootId}->${incomingRootId}:pivoted_to`;
      if (!edgeKeys.has(pivotEdgeKey)) {
        mergedEdges.push({
          source: baseRootId,
          target: incomingRootId,
          relationship: 'pivoted_to',
          weight: 1.5,
        });
      }
    }

    const nodes = Array.from(nodeMap.values());
    const degreeMap = new Map<string, number>();
    for (const e of mergedEdges) {
      degreeMap.set(e.source, (degreeMap.get(e.source) || 0) + 1);
      degreeMap.set(e.target, (degreeMap.get(e.target) || 0) + 1);
    }
    for (const n of nodes) {
      n.degree = degreeMap.get(n.id) || 1;
      if (n.degree >= 2 && n.type !== 'target') {
        n.bridge = true;
      }
    }

    return {
      target: base.target,
      total_nodes: nodes.length,
      total_edges: mergedEdges.length,
      nodes,
      edges: mergedEdges,
    };
  }

  // =========================================================================
  // File & Bulk Forensics
  // =========================================================================

  onFileDragOver(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingFile = true;
  }

  onFileDrop(event: DragEvent): void {
    event.preventDefault();
    this.isDraggingFile = false;
    const files = event.dataTransfer?.files;
    if (files && files.length > 0) {
      this.selectedFile = files[0];
    }
  }

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (input.files && input.files.length > 0) {
      this.selectedFile = input.files[0];
    }
  }

  runFileForensics(): void {
    if (!this.selectedFile || this.isLoadingOmni) return;
    this.errorMessage = null;
    this.aiAssessment = null;
    this.standaloneBreachResult = null;
    this.isLoadingOmni = true;

    this.api.analyzeForensicFile(this.selectedFile, this.checkUploadedHashThreatIntel, true).subscribe({
      next: (res) => {
        this.omniResult = res;
        this.currentGraphData = res.entity_graph || null;
        this.analystNotes = '';
        this.activeTab = 'forensics';
        if (!this.investigationTrail.includes(res.target)) {
          this.investigationTrail = [...this.investigationTrail.slice(-5), res.target];
        }
        this.fetchSavedCases();
        this.isLoadingOmni = false;
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha na análise forense do arquivo.';
        this.isLoadingOmni = false;
      },
    });
  }

  fillBulkSample(): void {
    this.bulkSourceLabel = 'Incidente Phishing + Cabeçalho EML';
    this.bulkRawText = [
      'From: "Suporte Financeiro" <alerta@banco-fake.example>',
      'Return-Path: <bounce@mailer-xyz.example>',
      'Reply-To: coleta@evil-drop.example',
      'Authentication-Results: mx.alvo.com.br; spf=fail; dmarc=fail',
      'Received: from mail.evil-drop.example ([185.220.101.1]) by mx.alvo.com.br',
      'Subject: Urgente: Regularize CNPJ 00.000.000/0001-91',
      '',
      'Transferir 0.5 ETH para 0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045',
      'Exploit CVE-2024-3094 detectado em 8.8.8.8 (AS15169) localizado em -23.5505, -46.6333',
      'SHA-256: 275a021bbfb6489e54d471899f7db9d1663fc695ec2fe2a2c4538aabf651fd0f',
    ].join('\n');
  }

  runBulkForensics(): void {
    if (!this.bulkRawText.trim() || this.isLoadingOmni) return;
    this.errorMessage = null;
    this.aiAssessment = null;
    this.standaloneBreachResult = null;
    this.isLoadingOmni = true;

    this.api.analyzeBulkForensics(this.bulkRawText, this.bulkSourceLabel, true).subscribe({
      next: (res) => {
        this.omniResult = res;
        this.currentGraphData = res.entity_graph || null;
        this.analystNotes = '';
        this.activeTab = 'overview';
        this.fetchSavedCases();
        this.isLoadingOmni = false;
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha na extração de IOCs em lote.';
        this.isLoadingOmni = false;
      },
    });
  }

  // =========================================================================
  // Cases, Auto-Pivot, Filters & Exports
  // =========================================================================

  toggleCasesDrawer(): void {
    this.showCasesDrawer = !this.showCasesDrawer;
    if (this.showCasesDrawer) {
      this.fetchSavedCases();
    }
  }

  fetchSavedCases(): void {
    this.api.listOsintCases(30).subscribe({
      next: (cases) => (this.savedCases = cases || []),
      error: () => {},
    });
  }

  loadSavedCase(caseId: string): void {
    this.isLoadingOmni = true;
    this.showCasesDrawer = false;
    this.standaloneBreachResult = null;
    this.api.getOsintCaseById(caseId).subscribe({
      next: (res) => {
        this.omniResult = res;
        this.omniQuery = res.query || res.target;
        this.breachTargetInput = res.target;
        this.currentGraphData = res.entity_graph || null;
        this.investigationTrail = res.pivots_trail || [res.target];
        this.analystNotes = res.analyst_notes || '';
        this.aiAssessment = res.ai_assessment || null;
        this.activeTab = 'overview';
        this.isLoadingOmni = false;
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Não foi possível carregar o Caso OSINT.';
        this.isLoadingOmni = false;
      },
    });
  }

  deleteSavedCase(caseId: string, event: Event): void {
    event.stopPropagation();
    this.api.deleteOsintCase(caseId).subscribe({
      next: () => {
        this.savedCases = this.savedCases.filter(c => c.id !== caseId);
      },
    });
  }

  persistCurrentCase(): void {
    if (!this.omniResult) return;
    if (this.currentGraphData) {
      this.omniResult.entity_graph = this.currentGraphData;
    }
    if (this.aiAssessment) {
      this.omniResult.ai_assessment = this.aiAssessment;
    }
    this.api.saveOsintCase({
      case_id: this.omniResult.case_id,
      pivots_trail: this.investigationTrail,
      analyst_notes: this.analystNotes,
      case_data: this.omniResult,
    }).subscribe({
      next: (summary) => {
        if (this.omniResult) {
          this.omniResult.case_id = summary.id;
          this.omniResult.sha256_hash = summary.sha256_hash;
        }
        this.caseSavedFeedback = true;
        this.fetchSavedCases();
        setTimeout(() => (this.caseSavedFeedback = false), 2200);
      },
    });
  }

  onGraphModified(updatedGraph: EntityGraphData): void {
    this.currentGraphData = updatedGraph;
    this.persistCurrentCase();
  }

  runAutoPivotSecondDegree(): void {
    if (!this.currentGraphData || this.isPivotingNode) return;
    this.activeTab = 'overview';

    const alreadyVisited = new Set(this.investigationTrail.map(s => s.toLowerCase()));
    const candidates = this.currentGraphData.nodes.filter(n => {
      if (n.type === 'target' || n.type === 'mention' || n.type === 'breach') return false;
      const pq = String(n.metadata?.['pivot_query'] || '').trim();
      return pq.length >= 3 && !alreadyVisited.has(pq.toLowerCase());
    });

    const priorityOrder: Record<string, number> = {
      person: 1,
      company: 2,
      domain: 3,
      email: 4,
      social_account: 5,
      social_link: 6,
      tracker: 7,
    };
    candidates.sort((a, b) => (priorityOrder[a.type] || 9) - (priorityOrder[b.type] || 9));

    const topPivots = candidates.slice(0, 2);
    if (topPivots.length === 0) return;

    this.isPivotingNode = true;
    this.pivotingNodeLabel = topPivots.map(n => String(n.metadata?.['pivot_query'])).join(' + ');

    let completed = 0;
    for (const node of topPivots) {
      const pq = String(node.metadata?.['pivot_query']).trim();
      if (!this.investigationTrail.includes(pq)) {
        this.investigationTrail = [...this.investigationTrail.slice(-6), pq];
      }
      this.api.omniSearch(pq, this.omniResult?.case_id, false).subscribe({
        next: (res) => {
          if (this.currentGraphData && res.entity_graph) {
            this.currentGraphData = this.mergeGraphs(this.currentGraphData, res.entity_graph);
          }
          completed++;
          if (completed >= topPivots.length) {
            this.isPivotingNode = false;
            this.persistCurrentCase();
          }
        },
        error: () => {
          completed++;
          if (completed >= topPivots.length) {
            this.isPivotingNode = false;
          }
        },
      });
    }
  }

  getTotalConfirmedAccounts(): number {
    if (!this.omniResult) return 0;
    const fpCount = this.omniResult.digital_footprint?.total_found || 0;
    const emCount = this.omniResult.email_intelligence?.total_found || 0;
    const phCount = this.omniResult.phone_intelligence?.channels?.length || 0;
    const bioCount = this.omniResult.bio_intelligence?.socials?.length || 0;
    const qsaCount = this.omniResult.corporate_intelligence?.qsa?.length || 0;
    return fpCount + emCount + phCount + bioCount + qsaCount;
  }

  getTotalInfraItems(): number {
    if (!this.omniResult) return 0;
    const subs = this.omniResult.subdomains?.total_unique || 0;
    const dnsA = this.omniResult.domain_intelligence?.dns?.A?.length || 0;
    const sans = this.omniResult.domain_intelligence?.ssl_certificate?.subject_alt_names?.length || 0;
    const trackers = this.getTrackerPills(this.omniResult.bio_intelligence).length;
    const shodanPorts = this.omniResult.ip_threat_intelligence?.total_open_ports || 0;
    return subs + dnsA + sans + trackers + shodanPorts;
  }

  hasAnyTrackers(bio: any): boolean {
    return this.getTrackerPills(bio).length > 0;
  }

  getTrackerPills(bio: any): string[] {
    if (!bio?.trackers) return [];
    const pills: string[] = [];
    for (const [k, list] of Object.entries(bio.trackers)) {
      if (Array.isArray(list)) {
        for (const id of list) {
          pills.push(`${k.toUpperCase()}: ${id}`);
        }
      }
    }
    return pills;
  }

  getFilteredFootprintAccounts(): DiscoveredPlatformAccount[] {
    const all = this.omniResult?.digital_footprint?.all_results || [];
    const term = this.footprintSearchQuery.trim().toLowerCase();
    return all.filter(acc => {
      if (this.onlyConfirmedFootprint && !acc.exists) return false;
      if (this.selectedCategory !== 'all' && acc.category !== this.selectedCategory) return false;
      if (term && !acc.name.toLowerCase().includes(term) && !acc.category.toLowerCase().includes(term)) return false;
      return true;
    });
  }

  getFilteredSubdomains(): string[] {
    const subs = this.omniResult?.subdomains?.subdomains || [];
    const term = this.subdomainFilterQuery.trim().toLowerCase();
    if (!term) return subs;
    return subs.filter(s => s.toLowerCase().includes(term));
  }

  getFilteredMentions(): OsintWebResult[] {
    const all = this.omniResult?.web_mentions || [];
    const term = this.mentionSearchQuery.trim().toLowerCase();
    return all.filter(m => {
      if (this.selectedDorkPresetFilter !== 'all' && m.preset !== this.selectedDorkPresetFilter) return false;
      if (term && !`${m.title} ${m.snippet} ${m.url}`.toLowerCase().includes(term)) return false;
      return true;
    });
  }

  runAiAssessment(): void {
    if (!this.omniResult) return;
    this.isLoadingAiAssessment = true;
    this.activeTab = 'ai';

    const payload: { dossier: any; model?: string; token?: string } = {
      dossier: this.omniResult,
    };
    if (this.selectedAiModel) {
      payload.model = this.selectedAiModel;
    }
    if (this.customAiToken.trim()) {
      payload.token = this.customAiToken.trim();
    }

    this.api.getArgosAiAssessment(payload).subscribe({
      next: (res) => {
        this.aiAssessment = res;
        if (this.omniResult) {
          this.omniResult.ai_assessment = res;
          this.persistCurrentCase();
        }
        this.isLoadingAiAssessment = false;
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha ao gerar avaliação de IA.';
        this.isLoadingAiAssessment = false;
      },
    });
  }

  formatInlineAiText(raw: string | undefined | null): string {
    if (!raw) return '';
    const escaped = raw
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;');
    return escaped
      .replace(/\*\*(.*?)\*\*/g, '<strong style="color:#f8fafc">$1</strong>')
      .replace(/`([^`]+)`/g, '<code style="background:rgba(56,189,248,0.12);color:#38bdf8;padding:1px 5px;border-radius:4px;font-size:0.76rem">$1</code>');
  }

  formatAiNarrative(rawText: string | undefined | null): Array<{ badge?: string; title?: string; html: string }> {
    if (!rawText || !rawText.trim()) return [];
    const normalized = rawText.replace(/\\n/g, '\n').trim();

    let segments = normalized
      .split(/\n+|\s+(?=\(\d+\)\s*)/)
      .map(s => s.trim())
      .filter(Boolean);

    if (segments.length === 1 && segments[0].length > 220) {
      const sentences = segments[0].match(/[^.!?]+[.!?]+(?:\s+|$)/g);
      if (sentences && sentences.length >= 3) {
        segments = [];
        const chunkSize = Math.ceil(sentences.length / 3);
        for (let i = 0; i < sentences.length; i += chunkSize) {
          segments.push(sentences.slice(i, i + chunkSize).join(' ').trim());
        }
      }
    }

    const defaultTitles: Record<string, string> = {
      '1': 'Identidade & Pegada Digital',
      '2': 'Infraestrutura, Vínculos & Corporativo',
      '3': 'Superfície de Exposição & Risco OPSEC',
      '4': 'Síntese Complementar de Inteligência',
    };

    return segments.map((seg, idx) => {
      const fallbackIdx = String(idx + 1);
      const numberedMatch = seg.match(/^(?:\((\d+)\)|(\d+)[\.\)])\s*(?:([^:–—-]{3,60})\s*[:–—-]\s*)?(.*)$/);
      if (numberedMatch) {
        const num = numberedMatch[1] || numberedMatch[2];
        const explicitTitle = numberedMatch[3]?.trim().replace(/^\*\*|\*\*$/g, '');
        const body = (numberedMatch[4] || '').trim();
        return {
          badge: `0${num}`,
          title: explicitTitle || defaultTitles[num] || `Eixo Analítico ${num}`,
          html: this.formatInlineAiText(body || seg),
        };
      }

      const titleMatch = seg.match(/^(?:\*\*([^*]{3,55})\*\*|([A-ZÀ-Ú][A-Za-zÀ-ÿ0-9\s&/]{3,45}))\s*[:–—-]\s*(.*)$/);
      if (titleMatch) {
        const title = (titleMatch[1] || titleMatch[2]).trim();
        const body = (titleMatch[3] || '').trim();
        return {
          badge: `0${fallbackIdx}`,
          title,
          html: this.formatInlineAiText(body),
        };
      }

      return {
        badge: segments.length > 1 ? `0${fallbackIdx}` : undefined,
        title: segments.length > 1 ? (defaultTitles[fallbackIdx] || `Eixo Analítico ${fallbackIdx}`) : undefined,
        html: this.formatInlineAiText(seg),
      };
    });
  }

  exportFootprintCsv(): void {
    const rows = this.omniResult?.digital_footprint?.all_results || [];
    if (!rows.length) return;
    this.api.exportToCsv(rows, `argos_footprint_${this.omniResult?.target || 'alvo'}`);
  }

  exportMentionsCsv(): void {
    const rows = this.omniResult?.web_mentions || [];
    if (!rows.length) return;
    this.api.exportToCsv(rows, `argos_mentions_${this.omniResult?.target || 'alvo'}`);
  }

  exportOmniJson(): void {
    if (!this.omniResult) return;
    this.api.exportToJson(this.omniResult, `argos_dossie_${this.omniResult.target}`);
  }

  exportForensicHtml(): void {
    if (!this.omniResult) return;
    this.api.exportForensicReport({
      dossier: this.omniResult,
      format: 'html',
      ai_assessment: this.aiAssessment,
      analyst_notes: this.analystNotes,
    }).subscribe({
      next: (htmlText) => {
        this.api.downloadStringAsFile(
          htmlText,
          `argos_dossie_${this.omniResult?.target || 'osint'}.html`,
          'text/html;charset=utf-8'
        );
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha ao exportar relatório HTML.';
      },
    });
  }

  exportForensicMarkdown(): void {
    if (!this.omniResult) return;
    this.api.exportForensicReport({
      dossier: this.omniResult,
      format: 'markdown',
      ai_assessment: this.aiAssessment,
      analyst_notes: this.analystNotes,
    }).subscribe({
      next: (mdText) => {
        this.api.downloadStringAsFile(
          mdText,
          `argos_dossie_${this.omniResult?.target || 'osint'}.md`,
          'text/markdown;charset=utf-8'
        );
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha ao exportar relatório Markdown.';
      },
    });
  }
}
