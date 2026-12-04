import { Component, OnInit, OnDestroy, HostListener, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Title } from '@angular/platform-browser';
import { Subscription } from 'rxjs';
import { ApiService } from './services/api.service';
import { AnalyzeRequest, AnalyzeResponse, ConfigResponse, LogEntry, SavedReportSummary } from './models/instagram.model';

import { IconComponent, IconName } from './components/ui/icon/icon.component';
import { ConfigSidebarComponent } from './components/config-sidebar/config-sidebar.component';
import { ProfileHeaderComponent } from './components/profile-header/profile-header.component';
import { KpiSummaryComponent } from './components/kpi-summary/kpi-summary.component';
import { TabEngagementComponent } from './components/tab-engagement/tab-engagement.component';
import { TabContentComponent } from './components/tab-content/tab-content.component';
import { TabHashtagsComponent } from './components/tab-hashtags/tab-hashtags.component';
import { TabTimingComponent } from './components/tab-timing/tab-timing.component';
import { TabCommentsComponent } from './components/tab-comments/tab-comments.component';
import { TabAudienceComponent } from './components/tab-audience/tab-audience.component';
import { TabExportComponent } from './components/tab-export/tab-export.component';
import { TabAiComponent } from './components/tab-ai/tab-ai.component';
import { MultiSearchComponent } from './components/multi-search/multi-search.component';
import { OsintExplorerComponent } from './components/osint-explorer/osint-explorer.component';

type ActiveTab = 'ai' | 'engagement' | 'content' | 'hashtags' | 'timing' | 'comments' | 'audience' | 'export';
type MainAppMode = 'multi' | 'instagram' | 'osint';

interface CommandAction {
  id: string;
  title: string;
  subtitle: string;
  icon: IconName;
  group: string;
  shortcut?: string;
  run: () => void;
}

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    IconComponent,
    ConfigSidebarComponent,
    ProfileHeaderComponent,
    KpiSummaryComponent,
    TabAiComponent,
    TabEngagementComponent,
    TabContentComponent,
    TabHashtagsComponent,
    TabTimingComponent,
    TabCommentsComponent,
    TabAudienceComponent,
    TabExportComponent,
    MultiSearchComponent,
    OsintExplorerComponent
  ],
  template: `
    <div class="app-container">
      <!-- PERSISTENT ENTERPRISE NAVIGATION RAIL -->
      <aside class="nav-rail" [class.collapsed]="railCollapsed" aria-label="Navegação Principal Argos OSINT">
        <div class="rail-brand">
          <div
            class="brand-mark"
            role="button"
            tabindex="0"
            aria-label="Ir para workspace principal Argos OSINT"
            (click)="switchMode('osint')"
            (keydown.enter)="switchMode('osint')"
            title="Argos OSINT Suite">
            <svg viewBox="0 0 32 32" width="22" height="22" fill="none" aria-hidden="true">
              <path d="M16 3L27 7.5V15.5C27 22.4 22.2 27.6 16 29.5C9.8 27.6 5 22.4 5 15.5V7.5L16 3Z" stroke="currentColor" stroke-width="2" fill="rgba(56,189,248,0.14)"/>
              <circle cx="16" cy="15.5" r="4" stroke="#38bdf8" stroke-width="2"/>
              <circle cx="16" cy="15.5" r="1.5" fill="#ffffff"/>
            </svg>
          </div>
          <div class="brand-copy" *ngIf="!railCollapsed">
            <div class="brand-name-row">
              <span class="brand-wordmark">ARGOS</span>
              <span class="brand-ver">v2.1</span>
            </div>
            <span class="brand-sub">Threat Intel &amp; OSINT</span>
          </div>
          <button
            type="button"
            class="rail-collapse-btn"
            (click)="railCollapsed = !railCollapsed"
            [attr.aria-label]="railCollapsed ? 'Expandir menu lateral' : 'Recolher menu lateral'"
            [title]="railCollapsed ? 'Expandir menu' : 'Recolher menu'">
            <app-icon [name]="railCollapsed ? 'chevron-right' : 'chevron-left'" [size]="15"></app-icon>
          </button>
        </div>

        <nav class="rail-nav">
          <div class="rail-section-label" *ngIf="!railCollapsed">Workspaces</div>

          <button
            type="button"
            class="rail-item"
            [class.active]="mainAppMode === 'osint'"
            [attr.aria-current]="mainAppMode === 'osint' ? 'page' : null"
            (click)="switchMode('osint')"
            title="Omni-Hunter, Forense de Arquivos & Grafo Maltego">
            <span class="rail-item-icon"><app-icon name="shield" [size]="17"></app-icon></span>
            <span class="rail-item-body" *ngIf="!railCollapsed">
              <span class="rail-item-title">Omni-Hunter &amp; Forense</span>
              <span class="rail-item-sub">17 formatos • Arquivos • Grafo</span>
            </span>
            <span class="rail-pill-live" *ngIf="!railCollapsed">PRO</span>
          </button>

          <button
            type="button"
            class="rail-item"
            [class.active]="mainAppMode === 'multi'"
            [attr.aria-current]="mainAppMode === 'multi' ? 'page' : null"
            (click)="switchMode('multi')"
            title="Social Listening Transmídia 360°">
            <span class="rail-item-icon"><app-icon name="radio" [size]="17"></app-icon></span>
            <span class="rail-item-body" *ngIf="!railCollapsed">
              <span class="rail-item-title">Social Listening 360°</span>
              <span class="rail-item-sub">YouTube • X • TikTok • Reddit</span>
            </span>
          </button>

          <button
            type="button"
            class="rail-item"
            [class.active]="mainAppMode === 'instagram'"
            [attr.aria-current]="mainAppMode === 'instagram' ? 'page' : null"
            (click)="switchMode('instagram')"
            title="Instagram Deep Recon & Analytics">
            <span class="rail-item-icon"><app-icon name="instagram" [size]="17"></app-icon></span>
            <span class="rail-item-body" *ngIf="!railCollapsed">
              <span class="rail-item-title">Instagram Deep Recon</span>
              <span class="rail-item-sub">Perfil • Audiência • Dossiê IA</span>
            </span>
          </button>

          <div class="rail-divider"></div>
          <div class="rail-section-label" *ngIf="!railCollapsed">Operações</div>

          <button
            type="button"
            class="rail-item"
            (click)="openCommandPalette()"
            title="Abrir Command Palette (Ctrl+K)">
            <span class="rail-item-icon"><app-icon name="command" [size]="17"></app-icon></span>
            <span class="rail-item-body" *ngIf="!railCollapsed">
              <span class="rail-item-title">Command Palette</span>
            </span>
            <kbd class="rail-kbd" *ngIf="!railCollapsed">Ctrl K</kbd>
          </button>

          <button
            type="button"
            class="rail-item"
            (click)="openReportsModal()"
            title="Histórico de Análises no Banco">
            <span class="rail-item-icon"><app-icon name="database" [size]="17"></app-icon></span>
            <span class="rail-item-body" *ngIf="!railCollapsed">
              <span class="rail-item-title">Histórico Salvo</span>
            </span>
            <span class="rail-count" *ngIf="!railCollapsed && savedReports.length > 0">{{ savedReports.length }}</span>
          </button>

          <button
            type="button"
            class="rail-item"
            (click)="showLogsModal = true"
            title="Console de Telemetria e Logs">
            <span class="rail-item-icon"><app-icon name="terminal" [size]="17"></app-icon></span>
            <span class="rail-item-body" *ngIf="!railCollapsed">
              <span class="rail-item-title">Console &amp; Logs</span>
            </span>
            <span class="rail-count" *ngIf="!railCollapsed && jobLogs.length > 0">{{ jobLogs.length }}</span>
          </button>
        </nav>

        <!-- SYSTEM TELEMETRY FOOTER -->
        <div class="rail-footer" *ngIf="!railCollapsed">
          <div class="telemetry-card">
            <div class="telemetry-row">
              <span class="telemetry-label">Persistência</span>
              <span class="telemetry-val" [class.online]="envConfig?.database?.connected">
                <span class="pulse-dot"></span>
                {{ envConfig?.database?.connected ? 'PostgreSQL' : 'SQLite Local' }}
              </span>
            </div>
            <div class="telemetry-row">
              <span class="telemetry-label">Motor IA</span>
              <span class="telemetry-val mono">
                {{ (envConfig?.ai_config?.provider || 'Standby') | uppercase }}
              </span>
            </div>
          </div>
        </div>
      </aside>

      <!-- MAIN WORKSPACE COLUMN -->
      <main class="main-content">
        <!-- STICKY GLASS TOP TELEMETRY BAR -->
        <header class="topbar">
          <div class="topbar-left">
            <div class="breadcrumb">
              <span class="crumb-root">Argos Suite</span>
              <span class="crumb-sep">/</span>
              <span class="crumb-current">{{ currentWorkspaceTitle }}</span>
            </div>
            <span class="workspace-meta-pill">{{ currentWorkspaceSubtitle }}</span>
          </div>

          <div class="topbar-right">
            <!-- Quick Command Trigger -->
            <button type="button" class="cmd-trigger-btn" (click)="openCommandPalette()" aria-label="Abrir busca rápida de comandos">
              <app-icon name="search" [size]="13"></app-icon>
              <span>Ações rápidas...</span>
              <kbd>Ctrl K</kbd>
            </button>

            <!-- Active Target Pill -->
            <div class="target-live-pill" *ngIf="mainAppMode === 'instagram' && analysis">
              <span class="pulse-dot"></span>
              <span>&#64;{{ analysis.info.username }}</span>
            </div>

            <!-- DB Status Pill -->
            <div
              class="status-chip"
              [class.connected]="envConfig?.database?.connected"
              [title]="envConfig?.database?.connected ? 'PostgreSQL Conectado' : 'Modo Local SQLite'">
              <span class="status-dot-sm"></span>
              <span>{{ envConfig?.database?.connected ? 'DB Online' : 'DB Local' }}</span>
            </div>

            <button
              type="button"
              class="topbar-icon-btn"
              (click)="openReportsModal()"
              title="Histórico de Relatórios"
              aria-label="Abrir histórico de relatórios">
              <app-icon name="database" [size]="15"></app-icon>
              <span class="dot-badge" *ngIf="savedReports.length > 0">{{ savedReports.length }}</span>
            </button>

            <button
              type="button"
              class="topbar-icon-btn"
              *ngIf="jobLogs.length > 0"
              (click)="showLogsModal = true"
              title="Console de Execução"
              aria-label="Abrir console de logs">
              <app-icon name="terminal" [size]="15"></app-icon>
              <span class="dot-badge">{{ jobLogs.length }}</span>
            </button>
          </div>
        </header>

        <!-- MOBILE MODE SWITCHER (VISIBLE < 960px) -->
        <div class="mobile-nav-strip">
          <button type="button" class="mob-tab" [class.active]="mainAppMode === 'osint'" (click)="switchMode('osint')">
            <app-icon name="shield" [size]="14"></app-icon>
            <span>Omni-Hunter</span>
          </button>
          <button type="button" class="mob-tab" [class.active]="mainAppMode === 'multi'" (click)="switchMode('multi')">
            <app-icon name="radio" [size]="14"></app-icon>
            <span>Listening</span>
          </button>
          <button type="button" class="mob-tab" [class.active]="mainAppMode === 'instagram'" (click)="switchMode('instagram')">
            <app-icon name="instagram" [size]="14"></app-icon>
            <span>Instagram</span>
          </button>
        </div>

        <!-- WORKSPACE VIEWPORT -->
        <div class="workspace-viewport">
          <!-- 1. OMNI-HUNTER & FORENSICS -->
          <div class="view-shell" *ngIf="mainAppMode === 'osint'">
            <app-osint-explorer></app-osint-explorer>
          </div>

          <!-- 2. MULTI-PLATFORM SOCIAL LISTENING -->
          <div class="view-shell" *ngIf="mainAppMode === 'multi'">
            <app-multi-search></app-multi-search>
          </div>

          <!-- 3. INSTAGRAM DEEP RECON (DOCKED SPLIT LAYOUT) -->
          <div class="ig-split-layout" *ngIf="mainAppMode === 'instagram'">
            <app-config-sidebar
              [isLoading]="isLoading"
              [envConfig]="envConfig"
              (analyzeRequested)="onAnalyze($event)">
            </app-config-sidebar>

            <div class="ig-main-column">
              <!-- Error Notification Banner -->
              <div class="alert alert-danger" *ngIf="errorMessage" role="alert">
                <div class="alert-icon">
                  <app-icon name="alert-triangle" [size]="18"></app-icon>
                </div>
                <div class="alert-content">
                  <strong>Falha na coleta de dados</strong>
                  <p>{{ errorMessage }}</p>
                  <div class="alert-actions">
                    <button class="btn btn-sm btn-outline" *ngIf="jobLogs.length > 0" (click)="showLogsModal = true">
                      <app-icon name="terminal" [size]="14"></app-icon>
                      <span>Inspecionar Logs ({{ jobLogs.length }})</span>
                    </button>
                    <button class="btn btn-sm btn-primary" *ngIf="lastRequest && !lastRequest.use_async" (click)="retryWithAsync()">
                      <app-icon name="zap" [size]="14"></app-icon>
                      <span>Executar em Segundo Plano</span>
                    </button>
                  </div>
                </div>
                <button class="alert-close" (click)="errorMessage = null" aria-label="Fechar alerta">
                  <app-icon name="x" [size]="14"></app-icon>
                </button>
              </div>

              <!-- Loading State -->
              <div class="loading-hero" *ngIf="isLoading">
                <div class="loading-spinner-ring">
                  <div class="ring-pulse"></div>
                  <div class="spinner-center">
                    <app-icon name="activity" [size]="22" customClass="icon-cyan"></app-icon>
                  </div>
                </div>
                <h3 class="loading-title">Coletando e Processando Perfil</h3>
                <p class="loading-text">
                  {{ loadingStatusText || 'Extraindo publicações, calculando métricas de engajamento e preparando o dossiê analítico.' }}
                </p>

                <div class="terminal-card" *ngIf="jobLogs.length > 0">
                  <div class="terminal-header">
                    <div class="terminal-dots">
                      <span class="dot dot-red"></span>
                      <span class="dot dot-yellow"></span>
                      <span class="dot dot-green"></span>
                    </div>
                    <div class="terminal-title">
                      <app-icon name="terminal" [size]="13"></app-icon>
                      <span>Telemetria em Tempo Real</span>
                      <span class="terminal-job" *ngIf="activeJobId">[{{ activeJobId }}]</span>
                    </div>
                    <div class="terminal-actions">
                      <button class="terminal-action-btn" (click)="copyLogs()">
                        <app-icon [name]="copiedLogs ? 'check' : 'copy'" [size]="12"></app-icon>
                        <span>{{ copiedLogs ? 'Copiado' : 'Copiar' }}</span>
                      </button>
                      <button class="terminal-action-btn" (click)="logsExpanded = !logsExpanded">
                        <app-icon [name]="logsExpanded ? 'chevron-down' : 'chevron-right'" [size]="12"></app-icon>
                        <span>{{ logsExpanded ? 'Recolher' : 'Expandir' }}</span>
                      </button>
                    </div>
                  </div>
                  <div class="terminal-body" [class.collapsed]="!logsExpanded">
                    <div *ngFor="let log of jobLogs" class="terminal-row" [ngClass]="'log-' + log.level">
                      <span class="log-timestamp">[{{ log.timestamp }}]</span>
                      <span class="log-badge" [ngClass]="'badge-' + log.level">{{ log.level | uppercase }}</span>
                      <span class="log-message">{{ log.message }}</span>
                    </div>
                  </div>
                </div>

                <div *ngIf="activeJobId" style="margin-top: 1.25rem;">
                  <button class="btn btn-outline btn-sm btn-cancel-job" (click)="cancelCurrentJob()">
                    <app-icon name="x" [size]="14"></app-icon>
                    <span>Cancelar Execução</span>
                  </button>
                </div>
              </div>

              <!-- Initial Welcome State -->
              <div class="welcome-hero card" *ngIf="!analysis && !isLoading && !errorMessage">
                <div class="welcome-badge">
                  <app-icon name="instagram" [size]="13"></app-icon>
                  <span>Instagram Deep Reconnaissance &amp; SOCMINT</span>
                </div>

                <h2 class="welcome-heading">Auditoria Analítica &amp; Perfilamento de Fontes Abertas</h2>
                <p class="welcome-desc">
                  Configure a fonte de coleta no painel à esquerda (Apify Multi-Actor, Meta Graph API ou Instaloader),
                  informe o <strong>&#64;usuário</strong> alvo ou carregue uma investigação anterior do histórico.
                </p>

                <div class="features-preview-grid">
                  <div class="feature-item feature-item-ai">
                    <div class="f-icon-box f-ai"><app-icon name="shield" [size]="19"></app-icon></div>
                    <h4>Dossiê OSINT com IA</h4>
                    <p>Perfilamento analítico, matriz SWOT, vetores de exposição OPSEC e consultor conversacional.</p>
                  </div>
                  <div class="feature-item">
                    <div class="f-icon-box f-eng"><app-icon name="trend-up" [size]="19"></app-icon></div>
                    <h4>Engajamento &amp; Timeline</h4>
                    <p>Curva histórica de curtidas, comentários e interações por publicação ao longo do tempo.</p>
                  </div>
                  <div class="feature-item">
                    <div class="f-icon-box f-content"><app-icon name="bar-chart" [size]="19"></app-icon></div>
                    <h4>Formatos &amp; Mídia</h4>
                    <p>Comparativo entre fotos, Reels, carrosséis, stories ativos e destaques salvos.</p>
                  </div>
                  <div class="feature-item">
                    <div class="f-icon-box f-hash"><app-icon name="hash" [size]="19"></app-icon></div>
                    <h4>Hashtags &amp; Menções</h4>
                    <p>Mapeamento de vínculos, colaboradores, menções recorrentes e localizações.</p>
                  </div>
                  <div class="feature-item">
                    <div class="f-icon-box f-timing"><app-icon name="clock" [size]="19"></app-icon></div>
                    <h4>Pattern of Life</h4>
                    <p>Picos de atividade por hora do dia e dia da semana para inferir fuso e rotina.</p>
                  </div>
                  <div class="feature-item">
                    <div class="f-icon-box f-comments"><app-icon name="message-square" [size]="19"></app-icon></div>
                    <h4>Análise de Sentimento</h4>
                    <p>Sentimento léxico dos comentários, nuvem de termos e perfis mais engajados.</p>
                  </div>
                </div>
              </div>

              <!-- Analysis Dashboard -->
              <div class="dashboard-area" *ngIf="analysis && !isLoading">
                <app-profile-header
                  [info]="analysis.info"
                  [summary]="analysis.summary"
                  [source]="analysis.source">
                </app-profile-header>

                <app-kpi-summary [summary]="analysis.summary"></app-kpi-summary>

                <div class="tabs-header" role="tablist">
                  <button class="tab-button tab-ai-highlight" [class.active]="activeTab === 'ai'" (click)="setActiveTab('ai')">
                    <app-icon name="shield" [size]="15"></app-icon>
                    <span>Dossiê OSINT</span>
                    <span class="badge badge-sm badge-ai-pill">IA</span>
                  </button>
                  <button class="tab-button" [class.active]="activeTab === 'engagement'" (click)="setActiveTab('engagement')">
                    <app-icon name="trend-up" [size]="15"></app-icon>
                    <span>Engajamento</span>
                  </button>
                  <button class="tab-button" [class.active]="activeTab === 'content'" (click)="setActiveTab('content')">
                    <app-icon name="bar-chart" [size]="15"></app-icon>
                    <span>Conteúdo</span>
                  </button>
                  <button class="tab-button" [class.active]="activeTab === 'hashtags'" (click)="setActiveTab('hashtags')">
                    <app-icon name="hash" [size]="15"></app-icon>
                    <span>Hashtags &amp; Vínculos</span>
                  </button>
                  <button class="tab-button" [class.active]="activeTab === 'timing'" (click)="setActiveTab('timing')">
                    <app-icon name="clock" [size]="15"></app-icon>
                    <span>Pattern of Life</span>
                  </button>
                  <button class="tab-button" [class.active]="activeTab === 'comments'" (click)="setActiveTab('comments')">
                    <app-icon name="message-square" [size]="15"></app-icon>
                    <span>Comentários</span>
                    <span class="badge badge-sm badge-count" *ngIf="analysis.comments.total > 0">{{ analysis.comments.total }}</span>
                  </button>
                  <button class="tab-button" [class.active]="activeTab === 'audience'" (click)="setActiveTab('audience')">
                    <app-icon name="users" [size]="15"></app-icon>
                    <span>Audiência</span>
                  </button>
                  <button class="tab-button" [class.active]="activeTab === 'export'" (click)="setActiveTab('export')">
                    <app-icon name="download" [size]="15"></app-icon>
                    <span>Exportação</span>
                  </button>
                </div>

                <div class="tab-viewport">
                  <app-tab-ai *ngIf="activeTab === 'ai'" [analysis]="analysis" [envConfig]="envConfig || undefined"></app-tab-ai>
                  <app-tab-engagement *ngIf="activeTab === 'engagement'" [charts]="analysis.charts" [topPosts]="analysis.top_posts"></app-tab-engagement>
                  <app-tab-content *ngIf="activeTab === 'content'" [charts]="analysis.charts" [posts]="analysis.posts" [extra]="analysis.extra" [username]="analysis.info.username"></app-tab-content>
                  <app-tab-hashtags *ngIf="activeTab === 'hashtags'" [hashtags]="analysis.hashtags" [mentions]="analysis.mentions" [tagged]="analysis.tagged" [locations]="analysis.locations"></app-tab-hashtags>
                  <app-tab-timing *ngIf="activeTab === 'timing'" [byHour]="analysis.charts.by_hour" [byWeekday]="analysis.charts.by_weekday" [summary]="analysis.summary"></app-tab-timing>
                  <app-tab-comments *ngIf="activeTab === 'comments'" [comments]="analysis.comments"></app-tab-comments>
                  <app-tab-audience *ngIf="activeTab === 'audience'" [audience]="analysis.audience" [extra]="analysis.extra" [source]="analysis.source"></app-tab-audience>
                  <app-tab-export *ngIf="activeTab === 'export'" [analysis]="analysis"></app-tab-export>
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- COMMAND PALETTE MODAL (Ctrl+K) -->
        <div class="modal-backdrop" *ngIf="showCommandPalette" (click)="showCommandPalette = false">
          <div class="cmd-modal" (click)="$event.stopPropagation()" role="dialog" aria-label="Command Palette">
            <div class="cmd-input-row">
              <app-icon name="search" [size]="16" customClass="icon-cyan"></app-icon>
              <input
                type="text"
                class="cmd-input"
                [(ngModel)]="commandSearchTerm"
                placeholder="Digite um comando, módulo ou ação..."
                autofocus
              />
              <kbd class="cmd-esc">ESC</kbd>
            </div>
            <div class="cmd-list">
              <button
                type="button"
                class="cmd-item"
                *ngFor="let cmd of filteredCommands"
                (click)="executeCommand(cmd)">
                <span class="cmd-item-icon"><app-icon [name]="cmd.icon" [size]="15"></app-icon></span>
                <span class="cmd-item-text">
                  <strong>{{ cmd.title }}</strong>
                  <small>{{ cmd.subtitle }}</small>
                </span>
                <span class="cmd-group-tag">{{ cmd.group }}</span>
              </button>
              <div class="cmd-empty" *ngIf="filteredCommands.length === 0">
                Nenhum comando encontrado para "{{ commandSearchTerm }}".
              </div>
            </div>
          </div>
        </div>

        <!-- VERBOSE LOGS MODAL -->
        <div class="modal-backdrop" *ngIf="showLogsModal" (click)="showLogsModal = false">
          <div class="modal-card" (click)="$event.stopPropagation()">
            <div class="modal-header">
              <div class="modal-header-left">
                <app-icon name="terminal" [size]="17" customClass="icon-cyan"></app-icon>
                <h3>Console de Telemetria &amp; Execução</h3>
                <span class="badge badge-sm badge-neutral">{{ jobLogs.length }} eventos</span>
              </div>
              <div class="modal-header-right">
                <button class="btn btn-sm btn-outline" (click)="copyLogs()">
                  <app-icon [name]="copiedLogs ? 'check' : 'copy'" [size]="13"></app-icon>
                  <span>{{ copiedLogs ? 'Copiado' : 'Copiar' }}</span>
                </button>
                <button class="modal-close-btn" (click)="showLogsModal = false" aria-label="Fechar console">
                  <app-icon name="x" [size]="16"></app-icon>
                </button>
              </div>
            </div>
            <div class="modal-body">
              <div class="empty-reports" *ngIf="jobLogs.length === 0">
                <p>Nenhum evento registrado nesta sessão ainda.</p>
              </div>
              <div class="terminal-body modal-terminal" *ngIf="jobLogs.length > 0">
                <div *ngFor="let log of jobLogs" class="terminal-row" [ngClass]="'log-' + log.level">
                  <span class="log-timestamp">[{{ log.timestamp }}]</span>
                  <span class="log-badge" [ngClass]="'badge-' + log.level">{{ log.level | uppercase }}</span>
                  <span class="log-message">{{ log.message }}</span>
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- SAVED REPORTS MODAL -->
        <div class="modal-backdrop" *ngIf="showReportsModal" (click)="showReportsModal = false">
          <div class="modal-card reports-modal-card" (click)="$event.stopPropagation()">
            <div class="modal-header">
              <div class="modal-header-left">
                <app-icon name="database" [size]="17" customClass="icon-cyan"></app-icon>
                <h3>Histórico de Análises Persistidas</h3>
                <span class="badge badge-sm badge-primary">{{ filteredReports.length }} registros</span>
              </div>
              <div class="modal-header-right">
                <button class="btn btn-sm btn-outline" (click)="fetchSavedReports()">
                  <app-icon name="refresh-cw" [size]="13"></app-icon>
                  <span>Atualizar</span>
                </button>
                <button class="modal-close-btn" (click)="showReportsModal = false" aria-label="Fechar histórico">
                  <app-icon name="x" [size]="16"></app-icon>
                </button>
              </div>
            </div>
            <div class="modal-body reports-modal-body">
              <div class="reports-search-box">
                <div class="input-with-search">
                  <app-icon name="search" [size]="14" customClass="search-icon-pos"></app-icon>
                  <input
                    type="text"
                    class="form-input search-input"
                    placeholder="Filtrar por @usuário ou nome..."
                    [(ngModel)]="reportsSearchTerm" />
                </div>
              </div>

              <div class="loading-inline" *ngIf="isLoadingReports">
                <div class="spinner-sm"></div>
                <span>Consultando banco de dados...</span>
              </div>

              <div class="empty-reports" *ngIf="!isLoadingReports && filteredReports.length === 0">
                <div class="empty-icon-wrap">
                  <app-icon name="file-text" [size]="26"></app-icon>
                </div>
                <p>Nenhuma análise salva encontrada.</p>
                <small>Todas as análises executadas são persistidas automaticamente no banco.</small>
              </div>

              <div class="reports-list" *ngIf="!isLoadingReports && filteredReports.length > 0">
                <div class="report-item-card" *ngFor="let rep of filteredReports">
                  <div class="report-item-info">
                    <div class="report-item-title">
                      <strong>&#64;{{ rep.username }}</strong>
                      <span class="report-tag">{{ rep.source | uppercase }}</span>
                      <span class="report-ai-badge" *ngIf="rep.has_ai_reports">
                        <app-icon name="sparkles" [size]="11"></app-icon>
                        <span>Dossiê IA</span>
                      </span>
                    </div>
                    <div class="report-item-meta">
                      <span><app-icon name="users" [size]="12"></app-icon> {{ rep.followers | number }}</span>
                      <span><app-icon name="bar-chart" [size]="12"></app-icon> {{ rep.posts_count }} posts</span>
                      <span><app-icon name="trend-up" [size]="12"></app-icon> {{ rep.engagement_rate }}%</span>
                      <span><app-icon name="calendar" [size]="12"></app-icon> {{ rep.created_at | date:'dd/MM/yyyy HH:mm' }}</span>
                    </div>
                  </div>
                  <div class="report-item-actions">
                    <button class="btn btn-sm btn-primary" (click)="loadSavedReport(rep.id)">
                      <app-icon name="play" [size]="12"></app-icon>
                      <span>Abrir</span>
                    </button>
                    <button class="btn btn-sm btn-outline btn-delete-rep" (click)="deleteSavedReport(rep.id, $event)" aria-label="Excluir análise">
                      <app-icon name="trash" [size]="13"></app-icon>
                    </button>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </main>
    </div>
  `,
  styles: [`
    /* PERSISTENT NAVIGATION RAIL */
    .nav-rail {
      width: 256px;
      background: rgba(9, 14, 26, 0.96);
      border-right: 1px solid var(--border-default);
      display: flex;
      flex-direction: column;
      flex-shrink: 0;
      position: sticky;
      top: 0;
      height: 100vh;
      z-index: 40;
      transition: width var(--transition-normal);
    }

    .nav-rail.collapsed {
      width: 72px;
    }

    .rail-brand {
      height: 60px;
      padding: 0 0.9rem;
      display: flex;
      align-items: center;
      gap: 0.7rem;
      border-bottom: 1px solid var(--border-subtle);
    }

    .brand-mark {
      width: 36px;
      height: 36px;
      border-radius: 10px;
      background: linear-gradient(135deg, rgba(37, 99, 235, 0.25), rgba(6, 182, 212, 0.22));
      border: 1px solid rgba(56, 189, 248, 0.35);
      color: #60a5fa;
      display: flex;
      align-items: center;
      justify-content: center;
      flex-shrink: 0;
      cursor: pointer;
      box-shadow: 0 0 18px rgba(56, 189, 248, 0.16);
    }

    .brand-copy {
      flex: 1;
      min-width: 0;
      display: flex;
      flex-direction: column;
    }

    .brand-name-row {
      display: flex;
      align-items: center;
      gap: 0.4rem;
    }

    .brand-wordmark {
      font-size: 0.95rem;
      font-weight: 800;
      letter-spacing: 0.1em;
      color: #ffffff;
    }

    .brand-ver {
      font-family: var(--font-mono);
      font-size: 0.62rem;
      font-weight: 700;
      color: #38bdf8;
      background: rgba(56, 189, 248, 0.12);
      border: 1px solid rgba(56, 189, 248, 0.28);
      padding: 0.05rem 0.35rem;
      border-radius: 4px;
    }

    .brand-sub {
      font-size: 0.68rem;
      color: var(--text-muted);
      letter-spacing: 0.02em;
    }

    .rail-collapse-btn {
      width: 28px;
      height: 28px;
      border-radius: 7px;
      background: transparent;
      border: 1px solid transparent;
      color: var(--text-muted);
      display: flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      transition: all var(--transition-fast);
      flex-shrink: 0;
    }
    .rail-collapse-btn:hover {
      background: rgba(148, 163, 184, 0.1);
      border-color: var(--border-default);
      color: #ffffff;
    }

    .nav-rail.collapsed .rail-brand {
      justify-content: center;
      padding: 0 0.4rem;
      gap: 0.2rem;
    }
    .nav-rail.collapsed .brand-mark { display: none; }

    .rail-nav {
      flex: 1;
      padding: 0.9rem 0.65rem;
      display: flex;
      flex-direction: column;
      gap: 0.28rem;
      overflow-y: auto;
    }

    .rail-section-label {
      font-size: 0.66rem;
      font-weight: 700;
      text-transform: uppercase;
      letter-spacing: 0.08em;
      color: var(--text-muted);
      padding: 0.35rem 0.6rem 0.25rem 0.6rem;
    }

    .rail-divider {
      height: 1px;
      background: var(--border-subtle);
      margin: 0.6rem 0.4rem;
    }

    .rail-item {
      width: 100%;
      display: flex;
      align-items: center;
      gap: 0.7rem;
      padding: 0.58rem 0.65rem;
      border-radius: 10px;
      background: transparent;
      border: 1px solid transparent;
      color: var(--text-secondary);
      text-align: left;
      cursor: pointer;
      transition: all var(--transition-fast);
      position: relative;
    }

    .nav-rail.collapsed .rail-item {
      justify-content: center;
      padding: 0.65rem;
    }

    .rail-item:hover {
      background: rgba(148, 163, 184, 0.07);
      color: #ffffff;
    }

    .rail-item.active {
      background: linear-gradient(135deg, rgba(37, 99, 235, 0.2) 0%, rgba(6, 182, 212, 0.12) 100%);
      border-color: rgba(56, 189, 248, 0.35);
      color: #ffffff;
      box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.06);
    }

    .rail-item.active .rail-item-icon {
      color: #38bdf8;
    }

    .rail-item-icon {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      flex-shrink: 0;
    }

    .rail-item-body {
      flex: 1;
      min-width: 0;
      display: flex;
      flex-direction: column;
    }

    .rail-item-title {
      font-size: 0.82rem;
      font-weight: 600;
      line-height: 1.25;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .rail-item-sub {
      font-size: 0.67rem;
      color: var(--text-muted);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .rail-pill-live {
      font-family: var(--font-mono);
      font-size: 0.58rem;
      font-weight: 800;
      color: #34d399;
      background: rgba(16, 185, 129, 0.14);
      border: 1px solid rgba(16, 185, 129, 0.3);
      padding: 0.08rem 0.36rem;
      border-radius: 4px;
    }

    .rail-kbd {
      font-size: 0.64rem;
      color: var(--text-muted);
      background: rgba(15, 23, 42, 0.9);
      border: 1px solid var(--border-default);
      padding: 0.1rem 0.38rem;
      border-radius: 5px;
    }

    .rail-count {
      font-family: var(--font-mono);
      font-size: 0.68rem;
      font-weight: 700;
      color: #93c5fd;
      background: rgba(59, 130, 246, 0.16);
      padding: 0.08rem 0.42rem;
      border-radius: 999px;
    }

    .rail-footer {
      padding: 0.75rem;
      border-top: 1px solid var(--border-subtle);
    }

    .telemetry-card {
      background: rgba(15, 23, 42, 0.72);
      border: 1px solid var(--border-subtle);
      border-radius: 10px;
      padding: 0.65rem 0.75rem;
      display: flex;
      flex-direction: column;
      gap: 0.4rem;
    }

    .telemetry-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      font-size: 0.72rem;
    }

    .telemetry-label {
      color: var(--text-muted);
    }

    .telemetry-val {
      display: inline-flex;
      align-items: center;
      gap: 0.35rem;
      font-weight: 600;
      color: var(--text-secondary);
    }
    .telemetry-val.online { color: #34d399; }
    .telemetry-val.mono { font-family: var(--font-mono); font-size: 0.68rem; color: #7dd3fc; }

    .pulse-dot {
      width: 7px;
      height: 7px;
      border-radius: 50%;
      background: #10b981;
      box-shadow: 0 0 8px rgba(16, 185, 129, 0.75);
      display: inline-block;
    }

    /* STICKY GLASS TOPBAR */
    .topbar {
      position: sticky;
      top: 0;
      z-index: 30;
      height: 60px;
      padding: 0 1.75rem;
      background: rgba(6, 9, 18, 0.78);
      backdrop-filter: blur(16px);
      border-bottom: 1px solid var(--border-subtle);
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
    }

    .topbar-left {
      display: flex;
      align-items: center;
      gap: 0.85rem;
      min-width: 0;
    }

    .breadcrumb {
      display: flex;
      align-items: center;
      gap: 0.45rem;
      font-size: 0.86rem;
      white-space: nowrap;
    }

    .crumb-root {
      color: var(--text-muted);
      font-weight: 600;
    }

    .crumb-sep {
      color: var(--text-dim);
    }

    .crumb-current {
      color: #ffffff;
      font-weight: 700;
    }

    .workspace-meta-pill {
      font-size: 0.72rem;
      color: var(--text-secondary);
      background: rgba(15, 23, 42, 0.8);
      border: 1px solid var(--border-subtle);
      padding: 0.2rem 0.6rem;
      border-radius: 999px;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .topbar-right {
      display: flex;
      align-items: center;
      gap: 0.55rem;
    }

    .cmd-trigger-btn {
      display: inline-flex;
      align-items: center;
      gap: 0.5rem;
      background: rgba(15, 23, 42, 0.85);
      border: 1px solid var(--border-default);
      color: var(--text-secondary);
      border-radius: 9px;
      padding: 0.38rem 0.65rem;
      font-size: 0.76rem;
      cursor: pointer;
      transition: all var(--transition-fast);
    }
    .cmd-trigger-btn:hover {
      border-color: rgba(56, 189, 248, 0.45);
      color: #ffffff;
    }
    .cmd-trigger-btn kbd {
      font-size: 0.65rem;
      background: rgba(30, 41, 59, 0.9);
      border: 1px solid var(--border-default);
      padding: 0.08rem 0.35rem;
      border-radius: 4px;
      color: var(--text-secondary);
    }

    .target-live-pill {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      background: rgba(16, 185, 129, 0.12);
      border: 1px solid rgba(16, 185, 129, 0.3);
      color: #6ee7b7;
      padding: 0.3rem 0.7rem;
      border-radius: 999px;
      font-size: 0.76rem;
      font-weight: 700;
    }

    .status-chip {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      background: rgba(15, 23, 42, 0.8);
      border: 1px solid var(--border-default);
      color: var(--text-secondary);
      padding: 0.32rem 0.68rem;
      border-radius: 999px;
      font-size: 0.72rem;
      font-weight: 600;
    }
    .status-chip.connected {
      border-color: rgba(16, 185, 129, 0.3);
      color: #34d399;
      background: rgba(16, 185, 129, 0.08);
    }
    .status-dot-sm {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      background: #64748b;
    }
    .status-chip.connected .status-dot-sm {
      background: #10b981;
      box-shadow: 0 0 6px #10b981;
    }

    .topbar-icon-btn {
      position: relative;
      width: 34px;
      height: 34px;
      border-radius: 9px;
      background: rgba(15, 23, 42, 0.85);
      border: 1px solid var(--border-default);
      color: var(--text-secondary);
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      transition: all var(--transition-fast);
    }
    .topbar-icon-btn:hover {
      color: #ffffff;
      border-color: var(--border-hover);
      background: rgba(30, 41, 59, 0.9);
    }
    .dot-badge {
      position: absolute;
      top: -4px;
      right: -4px;
      min-width: 16px;
      height: 16px;
      padding: 0 4px;
      border-radius: 999px;
      background: #3b82f6;
      color: #ffffff;
      font-size: 0.6rem;
      font-weight: 800;
      display: inline-flex;
      align-items: center;
      justify-content: center;
    }

    .mobile-nav-strip {
      display: none;
      gap: 0.4rem;
      padding: 0.65rem 1rem;
      background: rgba(9, 14, 26, 0.95);
      border-bottom: 1px solid var(--border-subtle);
    }
    .mob-tab {
      flex: 1;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 0.35rem;
      padding: 0.45rem 0.6rem;
      border-radius: 8px;
      background: transparent;
      border: 1px solid var(--border-subtle);
      color: var(--text-secondary);
      font-size: 0.76rem;
      font-weight: 600;
      cursor: pointer;
    }
    .mob-tab.active {
      background: rgba(59, 130, 246, 0.2);
      border-color: #38bdf8;
      color: #ffffff;
    }

    .workspace-viewport {
      flex: 1;
      padding: 1.4rem 1.85rem 3rem 1.85rem;
    }

    .view-shell {
      max-width: 1440px;
      margin: 0 auto;
    }

    /* INSTAGRAM DOCKED SPLIT LAYOUT */
    .ig-split-layout {
      display: flex;
      align-items: flex-start;
      gap: 1.5rem;
      max-width: 1520px;
      margin: 0 auto;
    }

    .ig-main-column {
      flex: 1;
      min-width: 0;
    }

    /* COMMAND PALETTE */
    .cmd-modal {
      width: 100%;
      max-width: 560px;
      background: #0b1120;
      border: 1px solid rgba(56, 189, 248, 0.35);
      border-radius: 16px;
      box-shadow: 0 24px 64px rgba(0, 0, 0, 0.78);
      overflow: hidden;
    }

    .cmd-input-row {
      display: flex;
      align-items: center;
      gap: 0.7rem;
      padding: 0.9rem 1.1rem;
      border-bottom: 1px solid var(--border-subtle);
    }

    .cmd-input {
      flex: 1;
      background: transparent;
      border: none;
      outline: none;
      color: #ffffff;
      font-size: 0.95rem;
      font-family: var(--font-sans);
    }

    .cmd-esc {
      font-size: 0.65rem;
      color: var(--text-muted);
      border: 1px solid var(--border-default);
      padding: 0.12rem 0.4rem;
      border-radius: 5px;
    }

    .cmd-list {
      max-height: 360px;
      overflow-y: auto;
      padding: 0.5rem;
      display: flex;
      flex-direction: column;
      gap: 0.2rem;
    }

    .cmd-item {
      width: 100%;
      display: flex;
      align-items: center;
      gap: 0.75rem;
      padding: 0.65rem 0.75rem;
      background: transparent;
      border: 1px solid transparent;
      border-radius: 10px;
      color: var(--text-primary);
      text-align: left;
      cursor: pointer;
      transition: all var(--transition-fast);
    }
    .cmd-item:hover {
      background: rgba(56, 189, 248, 0.1);
      border-color: rgba(56, 189, 248, 0.28);
    }

    .cmd-item-icon {
      width: 32px;
      height: 32px;
      border-radius: 8px;
      background: rgba(30, 41, 59, 0.85);
      border: 1px solid var(--border-subtle);
      color: #38bdf8;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      flex-shrink: 0;
    }

    .cmd-item-text {
      flex: 1;
      display: flex;
      flex-direction: column;
    }
    .cmd-item-text strong { font-size: 0.85rem; color: #ffffff; }
    .cmd-item-text small { font-size: 0.73rem; color: var(--text-muted); }

    .cmd-group-tag {
      font-family: var(--font-mono);
      font-size: 0.64rem;
      color: var(--text-secondary);
      background: rgba(30, 41, 59, 0.8);
      padding: 0.15rem 0.45rem;
      border-radius: 5px;
    }

    .cmd-empty {
      padding: 2rem;
      text-align: center;
      color: var(--text-muted);
      font-size: 0.84rem;
    }

    /* ALERTS, LOADING, WELCOME & MODALS */
    .alert {
      display: flex;
      align-items: flex-start;
      gap: 0.85rem;
      padding: 1rem 1.2rem;
      border-radius: var(--radius-md);
      margin-bottom: 1.25rem;
      position: relative;
    }
    .alert-danger {
      background: rgba(244, 63, 94, 0.11);
      border: 1px solid rgba(244, 63, 94, 0.35);
      color: #fda4af;
    }
    .alert-icon { color: #fb7185; flex-shrink: 0; padding-top: 2px; }
    .alert-content p { font-size: 0.85rem; margin-top: 0.2rem; color: #fecdd3; }
    .alert-actions { display: flex; gap: 0.5rem; margin-top: 0.7rem; flex-wrap: wrap; }
    .alert-close {
      position: absolute; top: 0.7rem; right: 0.7rem;
      background: transparent; border: none; color: #fda4af; cursor: pointer; padding: 0.25rem;
    }

    .loading-hero {
      text-align: center;
      padding: 3rem 2rem;
      background: var(--bg-card);
      border: 1px solid var(--border-default);
      border-radius: var(--radius-lg);
      box-shadow: var(--shadow-sm);
    }
    .loading-spinner-ring {
      position: relative; width: 60px; height: 60px; margin: 0 auto 1.25rem auto;
      display: flex; align-items: center; justify-content: center;
    }
    .ring-pulse {
      position: absolute; inset: 0; border-radius: 50%;
      border: 2.5px solid rgba(56, 189, 248, 0.16);
      border-top-color: #38bdf8;
      border-right-color: #6366f1;
      animation: spin 0.9s linear infinite;
    }
    .loading-title { font-size: 1.25rem; color: #ffffff; margin-bottom: 0.35rem; }
    .loading-text { color: var(--text-secondary); font-size: 0.88rem; max-width: 540px; margin: 0 auto 1.5rem auto; }
    .terminal-actions { display: flex; gap: 0.45rem; }
    .terminal-action-btn {
      display: inline-flex; align-items: center; gap: 0.3rem;
      background: rgba(255, 255, 255, 0.05); border: 1px solid var(--border-subtle);
      color: var(--text-secondary); font-size: 0.72rem; padding: 0.2rem 0.55rem; border-radius: 6px; cursor: pointer;
    }
    .terminal-body.collapsed { max-height: 92px; }

    .btn-cancel-job { color: #fda4af; border-color: rgba(244, 63, 94, 0.35); }
    .btn-cancel-job:hover { background: rgba(244, 63, 94, 0.14); border-color: #f43f5e; }

    .welcome-hero {
      text-align: center;
      padding: 3rem 2.25rem;
      background:
        radial-gradient(ellipse 65% 45% at 50% 0%, rgba(225, 48, 108, 0.1) 0%, transparent 65%),
        var(--bg-card);
    }
    .welcome-badge {
      display: inline-flex; align-items: center; gap: 0.42rem;
      padding: 0.28rem 0.85rem;
      background: rgba(225, 48, 108, 0.12);
      border: 1px solid rgba(225, 48, 108, 0.3);
      border-radius: var(--radius-full);
      color: #f472b6;
      font-size: 0.74rem; font-weight: 700; margin-bottom: 1.1rem;
    }
    .welcome-heading { font-size: 1.65rem; font-weight: 800; color: #ffffff; margin-bottom: 0.65rem; }
    .welcome-desc { color: var(--text-secondary); max-width: 620px; margin: 0 auto 2.25rem auto; font-size: 0.9rem; line-height: 1.55; }

    .features-preview-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
      gap: 1rem;
      text-align: left;
    }
    .feature-item {
      background: rgba(11, 17, 32, 0.82);
      border: 1px solid var(--border-default);
      border-radius: var(--radius-md);
      padding: 1.15rem;
      transition: all var(--transition-fast);
    }
    .feature-item:hover { border-color: var(--border-hover); transform: translateY(-2px); }
    .feature-item-ai {
      border-color: rgba(99, 102, 241, 0.4);
      background: linear-gradient(135deg, rgba(15, 23, 42, 0.9) 0%, rgba(79, 70, 229, 0.14) 100%);
    }
    .f-icon-box {
      width: 36px; height: 36px; border-radius: 9px;
      display: flex; align-items: center; justify-content: center; margin-bottom: 0.75rem;
    }
    .f-ai { background: rgba(139, 92, 246, 0.18); color: #c084fc; }
    .f-eng { background: rgba(56, 189, 248, 0.16); color: #38bdf8; }
    .f-content { background: rgba(245, 158, 11, 0.16); color: #fbbf24; }
    .f-hash { background: rgba(16, 185, 129, 0.16); color: #34d399; }
    .f-timing { background: rgba(225, 48, 108, 0.16); color: #f472b6; }
    .f-comments { background: rgba(99, 102, 241, 0.16); color: #818cf8; }
    .feature-item h4 { font-size: 0.9rem; font-weight: 700; color: #ffffff; margin-bottom: 0.3rem; }
    .feature-item p { font-size: 0.78rem; color: var(--text-secondary); line-height: 1.45; }

    .badge-count { background: rgba(255, 255, 255, 0.1); color: #ffffff; font-size: 0.66rem; }
    .badge-ai-pill { background: var(--brand-gradient); color: #ffffff; font-weight: 700; }

    .modal-backdrop {
      position: fixed; inset: 0;
      background: rgba(3, 6, 14, 0.8);
      backdrop-filter: blur(10px);
      display: flex; align-items: center; justify-content: center;
      z-index: 1000; padding: 1.25rem;
      animation: fadeIn 0.14s ease-out;
    }
    .modal-card {
      background: var(--bg-surface);
      border: 1px solid var(--border-default);
      border-radius: var(--radius-lg);
      max-width: 780px; width: 100%; max-height: 84vh;
      display: flex; flex-direction: column;
      box-shadow: var(--shadow-lg); overflow: hidden;
    }
    .modal-header {
      display: flex; align-items: center; justify-content: space-between;
      padding: 0.95rem 1.2rem;
      border-bottom: 1px solid var(--border-subtle);
      background: rgba(19, 28, 49, 0.85);
    }
    .modal-header-left, .modal-header-right { display: flex; align-items: center; gap: 0.6rem; }
    .modal-header-left h3 { font-size: 0.98rem; color: #ffffff; }
    .modal-close-btn {
      background: transparent; border: none; color: var(--text-muted);
      cursor: pointer; display: flex; align-items: center; justify-content: center;
      padding: 0.3rem; border-radius: 6px;
    }
    .modal-close-btn:hover { color: #ffffff; background: rgba(255, 255, 255, 0.08); }
    .modal-body { padding: 1.15rem; flex: 1; overflow-y: auto; background: #060912; }
    .modal-terminal { max-height: none; padding: 0; }
    .reports-search-box { margin-bottom: 1rem; }
    .input-with-search { position: relative; display: flex; align-items: center; }
    .search-input { padding-left: 2.2rem; }
    :host ::ng-deep .search-icon-pos { position: absolute; left: 0.85rem; color: var(--text-muted); pointer-events: none; }
    .loading-inline { display: flex; align-items: center; justify-content: center; gap: 0.6rem; padding: 2rem; color: var(--text-secondary); font-size: 0.85rem; }
    .spinner-sm {
      width: 18px; height: 18px;
      border: 2px solid rgba(56, 189, 248, 0.2); border-top-color: #38bdf8;
      border-radius: 50%; animation: spin 0.8s linear infinite;
    }
    .empty-reports { text-align: center; padding: 2.5rem 1rem; color: var(--text-secondary); }
    .empty-icon-wrap {
      width: 50px; height: 50px; border-radius: 12px;
      background: rgba(30, 41, 59, 0.6); border: 1px solid var(--border-default);
      display: flex; align-items: center; justify-content: center;
      margin: 0 auto 0.9rem auto; color: var(--accent-cyan);
    }
    .empty-reports small { color: var(--text-muted); display: block; margin-top: 0.3rem; }
    .reports-list { display: flex; flex-direction: column; gap: 0.65rem; }
    .report-item-card {
      display: flex; align-items: center; justify-content: space-between;
      padding: 0.9rem 1.1rem;
      background: var(--bg-card); border: 1px solid var(--border-default);
      border-radius: var(--radius-md); gap: 1rem; transition: all var(--transition-fast);
    }
    .report-item-card:hover { border-color: var(--border-hover); background: var(--bg-card-hover); }
    .report-item-title { display: flex; align-items: center; gap: 0.5rem; margin-bottom: 0.3rem; }
    .report-item-title strong { font-size: 0.92rem; color: #ffffff; }
    .report-tag {
      font-family: var(--font-mono); font-size: 0.64rem; font-weight: 700;
      padding: 0.1rem 0.42rem; border-radius: 4px;
      background: rgba(148, 163, 184, 0.12); color: var(--text-secondary);
    }
    .report-ai-badge {
      display: inline-flex; align-items: center; gap: 0.25rem;
      font-size: 0.66rem; font-weight: 700; padding: 0.1rem 0.45rem; border-radius: 4px;
      background: rgba(99, 102, 241, 0.16); border: 1px solid rgba(99, 102, 241, 0.35); color: #a5b4fc;
    }
    .report-item-meta {
      display: flex; align-items: center; flex-wrap: wrap; gap: 0.8rem;
      font-size: 0.75rem; color: var(--text-muted);
    }
    .report-item-meta span { display: inline-flex; align-items: center; gap: 0.28rem; }
    .report-item-actions { display: flex; align-items: center; gap: 0.4rem; }
    .btn-delete-rep { color: #fb7185; border-color: rgba(244, 63, 94, 0.28); }
    .btn-delete-rep:hover { background: rgba(244, 63, 94, 0.15); border-color: #f43f5e; color: #ffffff; }

    :host ::ng-deep .icon-cyan { color: #38bdf8; }
    :host ::ng-deep .icon-rose { color: #f43f5e; }
    :host ::ng-deep .icon-indigo { color: #818cf8; }

    @keyframes spin { to { transform: rotate(360deg); } }

    @media (max-width: 1120px) {
      .workspace-meta-pill { display: none; }
      .ig-split-layout { flex-direction: column; }
    }

    @media (max-width: 960px) {
      .nav-rail { display: none; }
      .mobile-nav-strip { display: flex; }
      .topbar { padding: 0 1rem; }
      .workspace-viewport { padding: 1rem 1rem 2.5rem 1rem; }
      .cmd-trigger-btn span { display: none; }
    }
  `]
})
export class AppComponent implements OnInit, OnDestroy {
  private readonly api = inject(ApiService);
  private readonly titleService = inject(Title);

  mainAppMode: MainAppMode = 'osint';
  railCollapsed = false;
  showCommandPalette = false;
  commandSearchTerm = '';

  isLoading = false;
  loadingStatusText: string | null = null;
  activeJobId: string | null = null;
  lastRequest: AnalyzeRequest | null = null;
  errorMessage: string | null = null;
  envConfig: ConfigResponse | null = null;
  analysis: AnalyzeResponse | null = null;
  activeTab: ActiveTab = 'engagement';

  savedReports: SavedReportSummary[] = [];
  showReportsModal = false;
  isLoadingReports = false;
  reportsSearchTerm = '';

  jobLogs: LogEntry[] = [];
  showLogsModal = false;
  logsExpanded = true;
  copiedLogs = false;

  private pollTimer: any = null;
  private sub?: Subscription;

  get currentWorkspaceTitle(): string {
    if (this.mainAppMode === 'osint') return 'Omni-Hunter & Forense Multi-Formato';
    if (this.mainAppMode === 'multi') return 'Social Listening 360°';
    return 'Instagram Deep Recon';
  }

  get currentWorkspaceSubtitle(): string {
    if (this.mainAppMode === 'osint') return '17 Entidades • Forense de Arquivos • Link Analysis';
    if (this.mainAppMode === 'multi') return 'Coleta Transmídia & Auditoria IA';
    return 'Perfil, Mídia, Audiência & Dossiê OSINT';
  }

  get commands(): CommandAction[] {
    return [
      {
        id: 'go-osint',
        title: 'Ir para Omni-Hunter & Forense',
        subtitle: 'Investigar 17 tipos de entidades, arquivos, mídia, logs e grafo Maltego',
        icon: 'shield',
        group: 'Workspace',
        run: () => this.switchMode('osint'),
      },
      {
        id: 'go-multi',
        title: 'Ir para Social Listening 360°',
        subtitle: 'Busca paralela em YouTube, Reddit, TikTok, X, Threads, Instagram e Web',
        icon: 'radio',
        group: 'Workspace',
        run: () => this.switchMode('multi'),
      },
      {
        id: 'go-ig',
        title: 'Ir para Instagram Deep Recon',
        subtitle: 'Análise profunda de perfil, engajamento, comentários e dossiê de IA',
        icon: 'instagram',
        group: 'Workspace',
        run: () => this.switchMode('instagram'),
      },
      {
        id: 'open-reports',
        title: 'Abrir Histórico de Relatórios Salvos',
        subtitle: 'Consultar e reabrir análises persistidas no PostgreSQL / SQLite',
        icon: 'database',
        group: 'Operações',
        run: () => this.openReportsModal(),
      },
      {
        id: 'open-logs',
        title: 'Abrir Console de Telemetria',
        subtitle: 'Inspecionar eventos e logs detalhados das execuções recentes',
        icon: 'terminal',
        group: 'Operações',
        run: () => (this.showLogsModal = true),
      },
      {
        id: 'toggle-rail',
        title: this.railCollapsed ? 'Expandir Barra Lateral' : 'Recolher Barra Lateral',
        subtitle: 'Alternar modo compacto da navegação principal',
        icon: 'layout-grid',
        group: 'Interface',
        run: () => (this.railCollapsed = !this.railCollapsed),
      },
    ];
  }

  get filteredCommands(): CommandAction[] {
    const t = this.commandSearchTerm.trim().toLowerCase();
    if (!t) return this.commands;
    return this.commands.filter(c =>
      c.title.toLowerCase().includes(t) ||
      c.subtitle.toLowerCase().includes(t) ||
      c.group.toLowerCase().includes(t)
    );
  }

  get filteredReports(): SavedReportSummary[] {
    if (!this.reportsSearchTerm.trim()) {
      return this.savedReports;
    }
    const term = this.reportsSearchTerm.toLowerCase().trim();
    return this.savedReports.filter(r =>
      r.username.toLowerCase().includes(term) ||
      (r.full_name && r.full_name.toLowerCase().includes(term))
    );
  }

  ngOnInit(): void {
    this.loadConfig();
    this.fetchSavedReports();
    this.updateDocumentTitle();
  }

  ngOnDestroy(): void {
    this.stopPolling();
    this.sub?.unsubscribe();
  }

  @HostListener('window:keydown', ['$event'])
  onGlobalKeydown(event: KeyboardEvent): void {
    if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
      event.preventDefault();
      this.openCommandPalette();
    } else if (event.key === 'Escape') {
      if (this.showCommandPalette) this.showCommandPalette = false;
      if (this.showLogsModal) this.showLogsModal = false;
      if (this.showReportsModal) this.showReportsModal = false;
    }
  }

  openCommandPalette(): void {
    this.commandSearchTerm = '';
    this.showCommandPalette = true;
  }

  executeCommand(cmd: CommandAction): void {
    this.showCommandPalette = false;
    cmd.run();
  }

  switchMode(mode: MainAppMode): void {
    this.mainAppMode = mode;
    this.updateDocumentTitle();
  }

  updateDocumentTitle(): void {
    if (this.mainAppMode === 'instagram' && this.analysis?.info?.username) {
      this.titleService.setTitle(`@${this.analysis.info.username} | Argos OSINT`);
    } else {
      this.titleService.setTitle(`${this.currentWorkspaceTitle} | Argos OSINT`);
    }
  }

  openReportsModal(): void {
    this.showReportsModal = true;
    this.fetchSavedReports();
  }

  fetchSavedReports(): void {
    this.isLoadingReports = true;
    this.api.getReports().subscribe({
      next: (data) => {
        this.savedReports = (data || []) as SavedReportSummary[];
        this.isLoadingReports = false;
      },
      error: () => {
        this.isLoadingReports = false;
      }
    });
  }

  loadSavedReport(reportId: string): void {
    this.mainAppMode = 'instagram';
    this.isLoading = true;
    this.loadingStatusText = 'Carregando análise persistida do banco...';
    this.showReportsModal = false;
    this.api.getReportById(reportId).subscribe({
      next: (res) => {
        this.analysis = res;
        if ((res as any)?.ai_report) {
          this.activeTab = 'ai';
        }
        this.isLoading = false;
        this.loadingStatusText = null;
        this.errorMessage = null;
        this.updateDocumentTitle();
        this.jobLogs = [
          {
            timestamp: new Date().toLocaleTimeString(),
            message: `Relatório histórico carregado com sucesso (@${res.info.username}).`,
            level: 'success'
          }
        ];
      },
      error: () => {
        this.isLoading = false;
        this.loadingStatusText = null;
        this.errorMessage = 'Não foi possível carregar a análise salva do banco de dados.';
      }
    });
  }

  deleteSavedReport(reportId: string, event: Event): void {
    event.stopPropagation();
    if (!confirm('Deseja realmente remover este relatório do banco de dados?')) {
      return;
    }
    this.api.deleteReport(reportId).subscribe({
      next: () => {
        this.savedReports = this.savedReports.filter(r => r.id !== reportId);
      },
      error: (err) => {
        alert('Erro ao excluir: ' + (err.message || 'Falha na requisição'));
      }
    });
  }

  loadConfig(): void {
    this.api.getConfig().subscribe({
      next: (config) => {
        this.envConfig = config;
      },
      error: () => {}
    });
  }

  private stopPolling(): void {
    if (this.pollTimer) {
      clearTimeout(this.pollTimer);
      this.pollTimer = null;
    }
  }

  onAnalyze(request: AnalyzeRequest): void {
    this.stopPolling();
    this.sub?.unsubscribe();
    this.isLoading = true;
    this.errorMessage = null;
    this.lastRequest = request;
    this.titleService.setTitle(`@${request.username} | Argos OSINT`);

    this.jobLogs = [
      {
        timestamp: new Date().toLocaleTimeString(),
        message: `Iniciando análise para @${request.username} (${request.use_async ? 'Job em segundo plano' : 'Requisição direta'})...`,
        level: 'info'
      }
    ];

    if (request.use_async) {
      this.loadingStatusText = 'Iniciando job em segundo plano...';
      this.startAsyncAnalysis(request);
    } else {
      this.loadingStatusText = 'Disparando coleta direta no backend...';
      this.startSyncAnalysis(request);
    }
  }

  private startSyncAnalysis(request: AnalyzeRequest): void {
    this.sub = this.api.analyze(request).subscribe({
      next: (res) => {
        this.analysis = res;
        this.isLoading = false;
        this.loadingStatusText = null;
        this.updateDocumentTitle();
        this.fetchSavedReports();
        this.jobLogs.push({
          timestamp: new Date().toLocaleTimeString(),
          message: 'Análise concluída com sucesso. Dashboard gerado.',
          level: 'success'
        });
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha ao processar análise do perfil.';
        this.isLoading = false;
        this.loadingStatusText = null;
        this.jobLogs.push({
          timestamp: new Date().toLocaleTimeString(),
          message: `Falha na requisição direta: ${this.errorMessage}`,
          level: 'error'
        });
      }
    });
  }

  private startAsyncAnalysis(request: AnalyzeRequest): void {
    this.sub = this.api.analyzeAsync(request).subscribe({
      next: (startRes) => {
        this.activeJobId = startRes.job_id;
        this.loadingStatusText = startRes.progress || 'Análise iniciada em background...';
        this.jobLogs.push({
          timestamp: new Date().toLocaleTimeString(),
          message: `Job ${startRes.job_id} registrado no backend. Aguardando processamento...`,
          level: 'info'
        });
        this.pollJobStatus(startRes.job_id);
      },
      error: (err: Error) => {
        this.errorMessage = err.message || 'Falha ao iniciar job assíncrono.';
        this.isLoading = false;
        this.loadingStatusText = null;
        this.activeJobId = null;
        this.jobLogs.push({
          timestamp: new Date().toLocaleTimeString(),
          message: `Erro ao disparar job assíncrono: ${this.errorMessage}`,
          level: 'error'
        });
      }
    });
  }

  private pollJobStatus(jobId: string): void {
    this.pollTimer = setTimeout(() => {
      this.sub = this.api.getJob(jobId).subscribe({
        next: (job) => {
          this.loadingStatusText = job.progress;
          if (job.logs && job.logs.length > 0) {
            this.jobLogs = job.logs;
          }

          if ((job.status === 'completed' || !!job.result) && job.result) {
            this.analysis = job.result;
            this.isLoading = false;
            this.loadingStatusText = null;
            this.activeJobId = null;
            this.updateDocumentTitle();
            this.fetchSavedReports();
            if (!this.jobLogs.some(l => l.level === 'success')) {
              this.jobLogs.push({
                timestamp: new Date().toLocaleTimeString(),
                message: 'Análise finalizada com sucesso. Dashboard carregado.',
                level: 'success'
              });
            }
          } else if (job.status === 'failed') {
            this.errorMessage = job.error || 'Falha na execução do job em segundo plano.';
            this.isLoading = false;
            this.loadingStatusText = null;
            this.activeJobId = null;
            this.updateDocumentTitle();
          } else if (job.status === 'cancelled') {
            this.errorMessage = 'A análise foi cancelada pelo usuário.';
            this.isLoading = false;
            this.loadingStatusText = null;
            this.activeJobId = null;
            this.updateDocumentTitle();
          } else {
            this.pollJobStatus(jobId);
          }
        },
        error: (err: Error) => {
          this.errorMessage = `Erro ao consultar status da análise: ${err.message}`;
          this.isLoading = false;
          this.loadingStatusText = null;
          this.activeJobId = null;
        }
      });
    }, 1200);
  }

  cancelCurrentJob(): void {
    if (!this.activeJobId) {
      this.isLoading = false;
      this.stopPolling();
      return;
    }
    const jobId = this.activeJobId;
    this.stopPolling();
    this.api.cancelJob(jobId).subscribe({
      next: () => {
        this.isLoading = false;
        this.activeJobId = null;
        this.loadingStatusText = null;
        this.errorMessage = 'Análise cancelada com sucesso.';
        this.jobLogs.push({
          timestamp: new Date().toLocaleTimeString(),
          message: 'Análise cancelada pelo usuário.',
          level: 'warning'
        });
      },
      error: () => {
        this.isLoading = false;
        this.activeJobId = null;
        this.loadingStatusText = null;
      }
    });
  }

  copyLogs(): void {
    if (!this.jobLogs || this.jobLogs.length === 0) return;
    const text = this.jobLogs
      .map(l => `[${l.timestamp}] [${(l.level || 'info').toUpperCase()}] ${l.message}`)
      .join('\n');
    navigator.clipboard.writeText(text).then(() => {
      this.copiedLogs = true;
      setTimeout(() => (this.copiedLogs = false), 2000);
    });
  }

  retryWithAsync(): void {
    if (!this.lastRequest) return;
    this.onAnalyze({
      ...this.lastRequest,
      use_async: true
    });
  }

  setActiveTab(tab: ActiveTab): void {
    this.activeTab = tab;
  }
}
