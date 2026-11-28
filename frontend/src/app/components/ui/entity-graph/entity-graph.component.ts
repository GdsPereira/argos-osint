import {
  Component,
  ElementRef,
  EventEmitter,
  HostListener,
  Input,
  OnChanges,
  OnDestroy,
  OnInit,
  Output,
  SimpleChanges,
  ViewChild,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { EntityGraphData, GraphEdge, GraphNode } from '../../../models/osint.model';
import { IconComponent } from '../icon/icon.component';

export type GraphLayoutMode = 'concentric' | 'hierarchy' | 'force';

interface NeighborConnection {
  node: GraphNode;
  relationship: string;
  direction: 'outgoing' | 'incoming';
}

@Component({
  selector: 'app-entity-graph',
  standalone: true,
  imports: [CommonModule, FormsModule, IconComponent],
  template: `
    <div class="graph-shell" [class.fullscreen-mode]="isFullscreen">
      <!-- TOP COMMAND BAR -->
      <div class="graph-toolbar">
        <div class="toolbar-primary">
          <!-- Busca / Destaque Instantâneo de Nós -->
          <div class="node-search-box">
            <app-icon name="search" [size]="13" customClass="search-ico"></app-icon>
            <input
              type="text"
              class="node-search-input"
              [(ngModel)]="nodeSearchQuery"
              (input)="onSearchInput()"
              placeholder="Localizar nó, IP, vazamento, sócio..."
              aria-label="Filtrar ou localizar nó no grafo"
            />
            <button
              *ngIf="nodeSearchQuery"
              type="button"
              class="search-clear-btn"
              (click)="clearNodeSearch()"
              aria-label="Limpar filtro de busca no grafo">
              ✕
            </button>
          </div>

          <!-- Seletor de Algoritmo de Layout -->
          <div class="layout-switcher" role="group" aria-label="Algoritmo de organização do grafo">
            <button
              type="button"
              class="layout-btn"
              [class.active]="layoutMode === 'concentric'"
              (click)="setLayoutMode('concentric')"
              title="Anéis Radiais Concêntricos agrupados por criticidade e categoria">
              <app-icon name="radio" [size]="13"></app-icon>
              <span>Radial</span>
            </button>
            <button
              type="button"
              class="layout-btn"
              [class.active]="layoutMode === 'hierarchy'"
              (click)="setLayoutMode('hierarchy')"
              title="Árvore Hierárquica Direcional (Alvo → Camadas → Pivôs)">
              <app-icon name="git-branch" [size]="13"></app-icon>
              <span>Árvore</span>
            </button>
            <button
              type="button"
              class="layout-btn"
              [class.active]="layoutMode === 'force'"
              (click)="setLayoutMode('force')"
              title="Simulação Física Orgânica com Anti-Colisão">
              <app-icon name="network" [size]="13"></app-icon>
              <span>Física</span>
            </button>
          </div>

          <!-- Filtros Rápidos de Categoria com Contadores -->
          <div class="filter-group" role="group" aria-label="Filtrar categorias de nós">
            <button
              type="button"
              class="filter-chip"
              [class.active]="activeTypeFilter === 'all'"
              (click)="setTypeFilter('all')">
              Todos ({{ totalVisibleCount('all') }})
            </button>
            <button
              *ngIf="totalVisibleCount('breach') > 0"
              type="button"
              class="filter-chip chip-danger"
              [class.active]="activeTypeFilter === 'breach'"
              (click)="setTypeFilter('breach')">
              Leaks / CVEs ({{ totalVisibleCount('breach') }})
            </button>
            <button
              *ngIf="totalVisibleCount('company') > 0"
              type="button"
              class="filter-chip"
              [class.active]="activeTypeFilter === 'company'"
              (click)="setTypeFilter('company')">
              CNPJ / Sócios ({{ totalVisibleCount('company') }})
            </button>
            <button
              *ngIf="totalVisibleCount('infra') > 0"
              type="button"
              class="filter-chip"
              [class.active]="activeTypeFilter === 'infra'"
              (click)="setTypeFilter('infra')">
              Infra / IPs ({{ totalVisibleCount('infra') }})
            </button>
            <button
              *ngIf="totalVisibleCount('social_account') > 0"
              type="button"
              class="filter-chip"
              [class.active]="activeTypeFilter === 'social_account'"
              (click)="setTypeFilter('social_account')">
              Contas ({{ totalVisibleCount('social_account') }})
            </button>
            <button
              *ngIf="totalVisibleCount('mention') > 0"
              type="button"
              class="filter-chip"
              [class.active]="activeTypeFilter === 'mention'"
              (click)="setTypeFilter('mention')">
              Menções ({{ totalVisibleCount('mention') }})
            </button>
          </div>
        </div>

        <!-- Controles de Viewport, Evidência Manual e Exportação -->
        <div class="toolbar-actions">
          <button
            type="button"
            class="btn-tool"
            [class.active]="showAddNodeForm"
            (click)="showAddNodeForm = !showAddNodeForm"
            title="Inserir vínculo ou evidência manual">
            <app-icon name="plus" [size]="13"></app-icon>
            <span>Nó Manual</span>
          </button>

          <div class="zoom-cluster">
            <button type="button" class="btn-icon" (click)="zoomOut()" title="Afastar" aria-label="Afastar zoom">
              <app-icon name="minus" [size]="13"></app-icon>
            </button>
            <span class="zoom-readout">{{ zoomPercent }}%</span>
            <button type="button" class="btn-icon" (click)="zoomIn()" title="Aproximar" aria-label="Aproximar zoom">
              <app-icon name="plus" [size]="13"></app-icon>
            </button>
            <button type="button" class="btn-icon" (click)="fitToViewport()" title="Enquadrar todo o grafo na tela" aria-label="Enquadrar grafo">
              <app-icon name="crosshair" [size]="13"></app-icon>
            </button>
          </div>

          <button
            type="button"
            class="btn-tool"
            [class.active]="showInspectorPanel"
            (click)="toggleInspectorPanel()"
            title="Mostrar/ocultar painel inspetor lateral">
            <app-icon name="sliders" [size]="13"></app-icon>
            <span>Inspetor</span>
          </button>

          <button
            type="button"
            class="btn-icon"
            (click)="toggleFullscreen()"
            [title]="isFullscreen ? 'Sair da Tela Cheia (Esc)' : 'Expandir Grafo em Tela Cheia'"
            [attr.aria-label]="isFullscreen ? 'Sair da Tela Cheia' : 'Tela Cheia'">
            <app-icon [name]="isFullscreen ? 'minimize' : 'maximize'" [size]="13"></app-icon>
          </button>

          <div class="export-cluster">
            <button type="button" class="btn-tool" (click)="exportGraphMl()" title="Exportar GraphML (Gephi / Maltego / Cytoscape)">
              <app-icon name="share-2" [size]="12"></app-icon>
              <span>GraphML</span>
            </button>
            <button type="button" class="btn-tool" (click)="exportPng()" title="Baixar imagem PNG de alta resolução">
              <app-icon name="download" [size]="12"></app-icon>
              <span>PNG</span>
            </button>
          </div>
        </div>
      </div>

      <!-- FORMULÁRIO INLINE DE EVIDÊNCIA MANUAL -->
      <div class="add-node-bar" *ngIf="showAddNodeForm">
        <span class="add-node-anchor">
          Conectar em: <strong>{{ selectedNode ? selectedNode.label : (graphData?.target || 'Alvo Central') }}</strong>
        </span>
        <select class="add-node-select" [(ngModel)]="customNodeType" aria-label="Tipo do novo nó">
          <option value="person">Pessoa / Sócio</option>
          <option value="company">Empresa / CNPJ</option>
          <option value="email">E-mail</option>
          <option value="domain">Domínio / Host</option>
          <option value="social_account">Conta Social / Telefone</option>
          <option value="crypto">Carteira Cripto</option>
          <option value="geo">Localização / GPS</option>
          <option value="hash">Hash / Artefato</option>
          <option value="breach">Data Breach / Alerta</option>
        </select>
        <input
          type="text"
          class="add-node-input"
          [(ngModel)]="customNodeLabel"
          placeholder="Identificador (ex: socio&#64;empresa.com.br, +55 11 99999-0000...)"
          aria-label="Rótulo do nó manual"
        />
        <input
          type="text"
          class="add-node-input rel-input"
          [(ngModel)]="customNodeRelation"
          placeholder="Vínculo (ex: socio_administrador)"
          aria-label="Relação do vínculo"
        />
        <button type="button" class="btn-confirm" (click)="addCustomNode()">Adicionar</button>
        <button type="button" class="btn-cancel" (click)="showAddNodeForm = false">Cancelar</button>
      </div>

      <!-- STAGE PRINCIPAL: CANVAS + INSPETOR LATERAL ACOPLADO (SEM SOBREPOSIÇÃO) -->
      <div class="graph-stage-grid" [class.inspector-collapsed]="!showInspectorPanel">
        <!-- COLUNA ESQUERDA: VIEWPORT DO CANVAS -->
        <div class="canvas-viewport" #containerRef>
          <canvas
            #canvasRef
            (mousedown)="onMouseDown($event)"
            (mousemove)="onMouseMove($event)"
            (mouseup)="onMouseUp()"
            (mouseleave)="onMouseLeave()"
            (dblclick)="onDoubleClick($event)"
            (wheel)="onWheel($event)">
          </canvas>

          <!-- Badges Flutuantes Discretas no Canto Superior Esquerdo -->
          <div class="canvas-hud-top">
            <span class="hud-stat">
              <strong>{{ nodes.length }}</strong> nós • <strong>{{ edges.length }}</strong> vínculos
            </span>
            <span class="hud-bridge" *ngIf="bridgeNodesCount > 0">
              ⚡ {{ bridgeNodesCount }} {{ bridgeNodesCount === 1 ? 'Nó Ponte' : 'Nós Pontes' }}
            </span>
            <span class="hud-breach" *ngIf="breachNodesCount > 0" (click)="setTypeFilter('breach')">
              🚨 {{ breachNodesCount }} {{ breachNodesCount === 1 ? 'Exposição / Alerta' : 'Exposições / Alertas' }}
            </span>
          </div>

          <!-- Tooltip Leve apenas no Hover -->
          <div
            *ngIf="hoveredNode && hoveredNode !== selectedNode"
            class="graph-tooltip"
            [style.left.px]="tooltipX"
            [style.top.px]="tooltipY">
            <div class="tt-top">
              <span class="tt-type" [style.color]="getNodeColor(hoveredNode)">{{ getTypeLabel(hoveredNode.type) }}</span>
              <span class="tt-cat" *ngIf="hoveredNode.category">{{ hoveredNode.category }}</span>
            </div>
            <div class="tt-label">{{ hoveredNode.label }}</div>
            <div class="tt-hint">Clique para inspecionar • Duplo-clique para expandir Transform</div>
          </div>

          <!-- Legenda Semântica Compacta -->
          <div class="graph-legend">
            <span class="legend-item"><span class="dot dot-target"></span> Alvo</span>
            <span class="legend-item"><span class="dot dot-breach"></span> Vazamento / CVE</span>
            <span class="legend-item"><span class="dot dot-company"></span> CNPJ / Sócio</span>
            <span class="legend-item"><span class="dot dot-domain"></span> Domínio / Rede</span>
            <span class="legend-item"><span class="dot dot-tracker"></span> IP / E-mail</span>
            <span class="legend-item"><span class="dot dot-social"></span> Conta Social</span>
            <span class="legend-item"><span class="dot dot-crypto"></span> Cripto / GEO</span>
            <span class="legend-item"><span class="dot dot-bridge"></span> Nó Ponte</span>
          </div>
        </div>

        <!-- COLUNA DIREITA: PAINEL INSPETOR DEDICADO (330px) -->
        <aside class="graph-inspector-aside" *ngIf="showInspectorPanel" aria-label="Inspetor de Entidades do Grafo">
          <!-- ESTADO A: NÓ SELECIONADO -->
          <ng-container *ngIf="selectedNode as sn; else topologyOverview">
            <div class="insp-header">
              <div class="insp-badges">
                <span class="insp-type-pill" [style.borderColor]="getNodeColor(sn)" [style.color]="getNodeColor(sn)">
                  {{ getTypeLabel(sn.type) }}
                </span>
                <span class="insp-cat-pill" *ngIf="sn.category">{{ sn.category }}</span>
                <span class="insp-bridge-pill" *ngIf="sn.bridge">⚡ PONTE</span>
              </div>
              <button
                type="button"
                class="insp-close-btn"
                (click)="clearSelection()"
                title="Voltar ao resumo do grafo"
                aria-label="Desmarcar nó selecionado">
                ✕
              </button>
            </div>

            <div class="insp-title-row">
              <h4 class="insp-title">{{ sn.label }}</h4>
              <button
                type="button"
                class="btn-copy-mini"
                (click)="copyNodeValue(sn)"
                [title]="copiedFeedback ? 'Copiado!' : 'Copiar identificador'">
                <app-icon [name]="copiedFeedback ? 'check' : 'copy'" [size]="12"></app-icon>
              </button>
            </div>

            <!-- Ações Táticas Primárias -->
            <div class="insp-cta-stack">
              <button
                type="button"
                class="btn-insp-primary"
                (click)="triggerNodePivot(sn, true)"
                title="Executa Transforms neste nó e mescla novas entidades ao grafo atual">
                <app-icon name="zap" [size]="14"></app-icon>
                <span>Expandir Pivô no Grafo</span>
              </button>

              <div class="insp-cta-row">
                <button
                  type="button"
                  class="btn-insp-secondary"
                  (click)="triggerNodePivot(sn, false)"
                  title="Tornar este nó o novo alvo central da bancada">
                  <app-icon name="crosshair" [size]="13"></app-icon>
                  <span>Focar Alvo</span>
                </button>

                <button
                  type="button"
                  class="btn-insp-secondary btn-breach-check"
                  (click)="triggerBreachLookup(sn)"
                  title="Auditar Data Breaches e vazamentos especificamente para este identificador">
                  <app-icon name="shield" [size]="13"></app-icon>
                  <span>Checar Leaks</span>
                </button>
              </div>

              <div class="insp-cta-row">
                <button
                  type="button"
                  class="btn-insp-ghost"
                  (click)="togglePinNode(sn)">
                  <app-icon name="pin" [size]="12"></app-icon>
                  <span>{{ sn.pinned ? 'Soltar Posição' : 'Fixar Posição' }}</span>
                </button>
                <a
                  *ngIf="sn.metadata?.['url']"
                  [href]="sn.metadata?.['url']"
                  target="_blank"
                  rel="noopener noreferrer"
                  class="btn-insp-ghost">
                  <app-icon name="external-link" [size]="12"></app-icon>
                  <span>Abrir Fonte ↗</span>
                </a>
              </div>
            </div>

            <!-- Classes de Dados Vazados (Especial para nós de Data Breach) -->
            <div class="insp-section" *ngIf="sn.metadata?.['data_classes']?.length">
              <span class="insp-sec-title text-rose">Dados Expostos no Incidente</span>
              <div class="leak-classes-wrap">
                <span class="leak-class-pill" *ngFor="let dc of sn.metadata?.['data_classes']">
                  {{ dc }}
                </span>
              </div>
            </div>

            <!-- Tabela de Propriedades Forenses do Nó -->
            <div class="insp-section">
              <span class="insp-sec-title">Atributos &amp; Metadados</span>
              <div class="insp-kv-table">
                <div class="insp-kv-row">
                  <span>Grau de Conexão</span>
                  <strong>{{ getConnectedNeighbors(sn).length }} vínculo(s)</strong>
                </div>
                <div class="insp-kv-row" *ngIf="sn.metadata?.['source_engine']">
                  <span>Motor / Fonte</span>
                  <strong>{{ sn.metadata?.['source_engine'] }}</strong>
                </div>
                <div class="insp-kv-row" *ngIf="sn.metadata?.['date']">
                  <span>Data do Registro</span>
                  <strong>{{ sn.metadata?.['date'] }}</strong>
                </div>
                <div class="insp-kv-row" *ngIf="sn.metadata?.['records_count']">
                  <span>Contas Afetadas</span>
                  <strong>{{ sn.metadata?.['records_count'] | number }}</strong>
                </div>
                <div class="insp-kv-row" *ngIf="sn.metadata?.['password_risk'] && sn.metadata?.['password_risk'] !== 'unknown'">
                  <span>Risco de Senha</span>
                  <strong class="text-rose">{{ sn.metadata?.['password_risk'] | uppercase }}</strong>
                </div>
                <div class="insp-kv-row" *ngIf="sn.metadata?.['malware']">
                  <span>Família Malware</span>
                  <strong class="text-rose">{{ sn.metadata?.['malware'] }}</strong>
                </div>
                <div class="insp-kv-row" *ngIf="sn.metadata?.['qualificacao']">
                  <span>Qualificação QSA</span>
                  <strong>{{ sn.metadata?.['qualificacao'] }}</strong>
                </div>
                <div class="insp-kv-row" *ngIf="sn.metadata?.['documento']">
                  <span>Documento</span>
                  <code>{{ sn.metadata?.['documento'] }}</code>
                </div>
                <div class="insp-kv-row" *ngIf="sn.metadata?.['indicator']">
                  <span>Indicador</span>
                  <strong>{{ sn.metadata?.['indicator'] }}</strong>
                </div>
                <div class="insp-kv-row" *ngIf="sn.metadata?.['pivot_query']">
                  <span>Chave de Pivô</span>
                  <code>{{ sn.metadata?.['pivot_query'] }}</code>
                </div>
              </div>
            </div>

            <!-- Lista Navegável de Conexões Diretas -->
            <div class="insp-section">
              <span class="insp-sec-title">Vizinhos Conectados ({{ getConnectedNeighbors(sn).length }})</span>
              <div class="neighbors-list">
                <button
                  type="button"
                  class="neighbor-item"
                  *ngFor="let nb of getConnectedNeighbors(sn)"
                  (click)="focusOnNode(nb.node)">
                  <span class="nb-dot" [style.background]="getNodeColor(nb.node)"></span>
                  <div class="nb-copy">
                    <strong>{{ nb.node.label }}</strong>
                    <small>{{ nb.direction === 'outgoing' ? '→' : '←' }} {{ nb.relationship }}</small>
                  </div>
                  <app-icon name="chevron-right" [size]="13"></app-icon>
                </button>
              </div>
            </div>
          </ng-container>

          <!-- ESTADO B: VISÃO TOPOLÓGICA GERAL (QUANDO NENHUM NÓ ESTÁ CLICADO) -->
          <ng-template #topologyOverview>
            <div class="insp-header">
              <div class="insp-badges">
                <span class="insp-type-pill" style="border-color:#38bdf8;color:#38bdf8;">TOPOLOGIA 360°</span>
              </div>
            </div>
            <h4 class="insp-title">Mapa de Vínculos &amp; Alertas</h4>
            <p class="insp-helper">
              Clique em qualquer nó no canvas para inspecionar metadados, dados vazados e disparar pivôs de 2º grau.
            </p>

            <!-- Alertas Prioritários no Grafo (Breaches / Stealers / Pontes) -->
            <div class="insp-section" *ngIf="priorityNodes.length > 0">
              <span class="insp-sec-title text-amber">Entidades Críticas &amp; Pontes ({{ priorityNodes.length }})</span>
              <div class="neighbors-list">
                <button
                  type="button"
                  class="neighbor-item"
                  *ngFor="let pn of priorityNodes | slice:0:10"
                  (click)="focusOnNode(pn)">
                  <span class="nb-dot" [style.background]="getNodeColor(pn)"></span>
                  <div class="nb-copy">
                    <strong>{{ pn.label }}</strong>
                    <small>{{ pn.type === 'breach' ? '🚨 Exposição / Alerta' : (pn.bridge ? '⚡ Nó Ponte Multi-Vínculo' : getTypeLabel(pn.type)) }}</small>
                  </div>
                  <app-icon name="chevron-right" [size]="13"></app-icon>
                </button>
              </div>
            </div>

            <!-- Distribuição por Categoria -->
            <div class="insp-section">
              <span class="insp-sec-title">Distribuição de Entidades</span>
              <div class="type-breakdown-list">
                <button
                  type="button"
                  class="breakdown-row"
                  *ngFor="let grp of categoryBreakdown"
                  (click)="setTypeFilter(grp.filterKey)">
                  <span class="bd-left">
                    <span class="nb-dot" [style.background]="grp.color"></span>
                    <span>{{ grp.label }}</span>
                  </span>
                  <strong class="bd-count">{{ grp.count }}</strong>
                </button>
              </div>
            </div>

            <div class="insp-shortcuts">
              <div><code>Clique</code> Inspecionar nó e conexões</div>
              <div><code>Duplo-Clique</code> Expandir Transform</div>
              <div><code>Arrastar</code> Mover e fixar posição</div>
              <div><code>Scroll</code> Zoom direcional no cursor</div>
            </div>
          </ng-template>
        </aside>
      </div>
    </div>
  `,
  styles: [`
    .graph-shell {
      display: flex;
      flex-direction: column;
      background: #070b15;
      border: 1px solid rgba(148, 163, 184, 0.16);
      border-radius: 14px;
      overflow: hidden;
      box-shadow: 0 16px 40px -12px rgba(0, 0, 0, 0.72);
    }

    .graph-shell.fullscreen-mode {
      position: fixed;
      inset: 12px;
      z-index: 980;
      border-color: rgba(56, 189, 248, 0.45);
      box-shadow: 0 30px 90px rgba(0, 0, 0, 0.92);
    }

    .graph-shell.fullscreen-mode .graph-stage-grid {
      height: calc(100vh - 82px);
    }

    /* TOOLBAR */
    .graph-toolbar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.55rem;
      padding: 0.6rem 0.85rem;
      background: #0b1120;
      border-bottom: 1px solid rgba(148, 163, 184, 0.12);
    }

    .toolbar-primary,
    .toolbar-actions {
      display: flex;
      align-items: center;
      gap: 0.45rem;
      flex-wrap: wrap;
    }

    .node-search-box {
      display: flex;
      align-items: center;
      gap: 0.38rem;
      background: #060912;
      border: 1px solid rgba(148, 163, 184, 0.18);
      border-radius: 8px;
      padding: 0.25rem 0.55rem;
      min-width: 215px;
      transition: border-color 0.16s;
    }

    .node-search-box:focus-within {
      border-color: #38bdf8;
    }

    .node-search-input {
      background: transparent;
      border: none;
      outline: none;
      color: #f8fafc;
      font-size: 0.74rem;
      width: 100%;
    }

    .node-search-input::placeholder {
      color: #64748b;
    }

    .search-clear-btn {
      background: transparent;
      border: none;
      color: #94a3b8;
      font-size: 0.72rem;
      cursor: pointer;
      padding: 0 2px;
    }

    .layout-switcher,
    .filter-group,
    .zoom-cluster,
    .export-cluster {
      display: inline-flex;
      align-items: center;
      gap: 0.22rem;
      background: rgba(15, 23, 42, 0.85);
      border: 1px solid rgba(148, 163, 184, 0.12);
      padding: 0.18rem;
      border-radius: 8px;
    }

    .layout-btn,
    .filter-chip {
      display: inline-flex;
      align-items: center;
      gap: 0.3rem;
      background: transparent;
      border: none;
      color: #94a3b8;
      font-size: 0.71rem;
      font-weight: 600;
      padding: 0.26rem 0.55rem;
      border-radius: 6px;
      cursor: pointer;
      transition: all 0.15s;
      white-space: nowrap;
    }

    .layout-btn:hover,
    .filter-chip:hover {
      color: #f8fafc;
      background: rgba(255, 255, 255, 0.05);
    }

    .layout-btn.active {
      background: rgba(56, 189, 248, 0.16);
      color: #38bdf8;
      box-shadow: inset 0 0 0 1px rgba(56, 189, 248, 0.38);
    }

    .filter-chip.active {
      background: #2563eb;
      color: #ffffff;
    }

    .filter-chip.chip-danger {
      color: #fda4af;
    }

    .filter-chip.chip-danger.active {
      background: #e11d48;
      color: #ffffff;
    }

    .btn-icon {
      background: transparent;
      border: none;
      color: #cbd5e1;
      width: 26px;
      height: 26px;
      border-radius: 6px;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      transition: background 0.15s, color 0.15s;
    }

    .btn-icon:hover {
      background: rgba(255, 255, 255, 0.1);
      color: #ffffff;
    }

    .zoom-readout {
      font-family: var(--font-mono);
      font-size: 0.68rem;
      color: #94a3b8;
      min-width: 42px;
      text-align: center;
    }

    .btn-tool {
      display: inline-flex;
      align-items: center;
      gap: 0.3rem;
      background: rgba(15, 23, 42, 0.85);
      border: 1px solid rgba(148, 163, 184, 0.16);
      color: #cbd5e1;
      font-size: 0.71rem;
      font-weight: 600;
      padding: 0.28rem 0.58rem;
      border-radius: 7px;
      cursor: pointer;
      transition: all 0.15s;
    }

    .btn-tool:hover,
    .btn-tool.active {
      border-color: rgba(56, 189, 248, 0.45);
      color: #38bdf8;
      background: rgba(56, 189, 248, 0.1);
    }

    /* ADD NODE BAR */
    .add-node-bar {
      display: flex;
      align-items: center;
      gap: 0.45rem;
      flex-wrap: wrap;
      padding: 0.55rem 0.85rem;
      background: #0f172a;
      border-bottom: 1px solid rgba(56, 189, 248, 0.28);
      font-size: 0.74rem;
      color: #cbd5e1;
    }

    .add-node-select,
    .add-node-input {
      background: #060912;
      border: 1px solid rgba(148, 163, 184, 0.22);
      color: #f8fafc;
      border-radius: 6px;
      padding: 0.3rem 0.5rem;
      font-size: 0.74rem;
    }

    .add-node-input {
      flex: 1;
      min-width: 190px;
    }

    .add-node-input.rel-input {
      flex: 0.55;
      min-width: 140px;
    }

    .btn-confirm {
      background: #2563eb;
      color: #ffffff;
      border: none;
      border-radius: 6px;
      padding: 0.32rem 0.75rem;
      font-size: 0.73rem;
      font-weight: 700;
      cursor: pointer;
    }

    .btn-cancel {
      background: transparent;
      color: #94a3b8;
      border: 1px solid rgba(148, 163, 184, 0.2);
      border-radius: 6px;
      padding: 0.32rem 0.6rem;
      font-size: 0.73rem;
      cursor: pointer;
    }

    /* MAIN GRID: CANVAS + DOCKED INSPECTOR */
    .graph-stage-grid {
      display: grid;
      grid-template-columns: minmax(0, 1fr) 330px;
      height: 560px;
      min-height: 480px;
    }

    .graph-stage-grid.inspector-collapsed {
      grid-template-columns: minmax(0, 1fr);
    }

    @media (max-width: 1060px) {
      .graph-stage-grid {
        grid-template-columns: 1fr;
        height: auto;
      }
      .canvas-viewport {
        height: 460px !important;
      }
      .graph-inspector-aside {
        border-left: none !important;
        border-top: 1px solid rgba(148, 163, 184, 0.14);
        max-height: 380px;
      }
    }

    .canvas-viewport {
      position: relative;
      width: 100%;
      height: 100%;
      background:
        radial-gradient(circle at 50% 48%, rgba(30, 41, 59, 0.42) 0%, rgba(6, 9, 18, 0.98) 76%);
      overflow: hidden;
      cursor: grab;
    }

    .canvas-viewport:active {
      cursor: grabbing;
    }

    canvas {
      display: block;
      width: 100%;
      height: 100%;
    }

    .canvas-hud-top {
      position: absolute;
      top: 10px;
      left: 12px;
      display: flex;
      align-items: center;
      gap: 0.45rem;
      flex-wrap: wrap;
      pointer-events: none;
    }

    .hud-stat,
    .hud-bridge,
    .hud-breach {
      font-size: 0.7rem;
      padding: 0.22rem 0.55rem;
      border-radius: 999px;
      backdrop-filter: blur(8px);
    }

    .hud-stat {
      background: rgba(15, 23, 42, 0.78);
      border: 1px solid rgba(148, 163, 184, 0.16);
      color: #94a3b8;
    }

    .hud-stat strong {
      color: #e2e8f0;
    }

    .hud-bridge {
      background: rgba(245, 158, 11, 0.16);
      border: 1px solid rgba(245, 158, 11, 0.42);
      color: #fde68a;
      font-weight: 700;
    }

    .hud-breach {
      pointer-events: auto;
      cursor: pointer;
      background: rgba(244, 63, 94, 0.18);
      border: 1px solid rgba(244, 63, 94, 0.48);
      color: #fecdd3;
      font-weight: 700;
    }

    .graph-tooltip {
      position: absolute;
      pointer-events: none;
      background: rgba(11, 17, 32, 0.96);
      border: 1px solid rgba(56, 189, 248, 0.42);
      box-shadow: 0 10px 26px rgba(0, 0, 0, 0.7);
      border-radius: 8px;
      padding: 0.5rem 0.7rem;
      max-width: 260px;
      z-index: 12;
      transform: translate(14px, 12px);
    }

    .tt-top {
      display: flex;
      align-items: center;
      gap: 0.4rem;
      margin-bottom: 0.18rem;
    }

    .tt-type {
      font-size: 0.63rem;
      font-weight: 800;
      text-transform: uppercase;
      letter-spacing: 0.05em;
    }

    .tt-cat {
      font-size: 0.62rem;
      color: #94a3b8;
      background: rgba(255, 255, 255, 0.08);
      padding: 0.04rem 0.35rem;
      border-radius: 4px;
    }

    .tt-label {
      font-size: 0.8rem;
      font-weight: 700;
      color: #f8fafc;
      word-break: break-word;
    }

    .tt-hint {
      font-size: 0.66rem;
      color: #64748b;
      margin-top: 0.18rem;
    }

    .graph-legend {
      position: absolute;
      bottom: 10px;
      left: 12px;
      right: 12px;
      width: fit-content;
      max-width: calc(100% - 24px);
      background: rgba(11, 17, 32, 0.82);
      backdrop-filter: blur(8px);
      border: 1px solid rgba(148, 163, 184, 0.12);
      border-radius: 8px;
      padding: 0.34rem 0.68rem;
      display: flex;
      flex-wrap: wrap;
      gap: 0.65rem;
      font-size: 0.68rem;
      color: #94a3b8;
      pointer-events: none;
    }

    .legend-item {
      display: inline-flex;
      align-items: center;
      gap: 0.32rem;
    }

    .dot {
      width: 8px;
      height: 8px;
      border-radius: 50%;
    }

    .dot-target { background: #ec4899; box-shadow: 0 0 6px #ec4899; }
    .dot-breach { background: #f43f5e; box-shadow: 0 0 6px #f43f5e; }
    .dot-company { background: #a855f7; }
    .dot-domain { background: #10b981; }
    .dot-tracker { background: #f59e0b; }
    .dot-social { background: #3b82f6; }
    .dot-crypto { background: #06b6d4; }
    .dot-bridge { background: transparent; border: 2px solid #fbbf24; }

    /* DOCKED INSPECTOR PANEL */
    .graph-inspector-aside {
      background: #0b1120;
      border-left: 1px solid rgba(148, 163, 184, 0.14);
      padding: 0.9rem 0.95rem;
      overflow-y: auto;
      display: flex;
      flex-direction: column;
      gap: 0.8rem;
    }

    .insp-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 0.4rem;
    }

    .insp-badges {
      display: flex;
      align-items: center;
      gap: 0.35rem;
      flex-wrap: wrap;
    }

    .insp-type-pill {
      font-size: 0.63rem;
      font-weight: 800;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      border: 1px solid;
      padding: 0.12rem 0.45rem;
      border-radius: 999px;
      background: rgba(15, 23, 42, 0.9);
    }

    .insp-cat-pill {
      font-size: 0.64rem;
      color: #94a3b8;
      background: rgba(148, 163, 184, 0.12);
      padding: 0.12rem 0.42rem;
      border-radius: 5px;
    }

    .insp-bridge-pill {
      font-size: 0.62rem;
      font-weight: 800;
      color: #fde68a;
      background: rgba(245, 158, 11, 0.18);
      border: 1px solid rgba(245, 158, 11, 0.45);
      padding: 0.1rem 0.4rem;
      border-radius: 5px;
    }

    .insp-close-btn {
      background: transparent;
      border: none;
      color: #94a3b8;
      cursor: pointer;
      font-size: 0.82rem;
      padding: 0.18rem 0.36rem;
      border-radius: 5px;
    }

    .insp-close-btn:hover {
      background: rgba(255, 255, 255, 0.08);
      color: #ffffff;
    }

    .insp-title-row {
      display: flex;
      align-items: flex-start;
      justify-content: space-between;
      gap: 0.45rem;
    }

    .insp-title {
      font-size: 0.95rem;
      font-weight: 700;
      color: #f8fafc;
      word-break: break-word;
      margin: 0;
      line-height: 1.3;
    }

    .insp-helper {
      font-size: 0.74rem;
      color: #94a3b8;
      line-height: 1.45;
      margin: -0.25rem 0 0 0;
    }

    .btn-copy-mini {
      background: rgba(148, 163, 184, 0.1);
      border: 1px solid rgba(148, 163, 184, 0.18);
      color: #cbd5e1;
      border-radius: 6px;
      width: 26px;
      height: 26px;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      flex-shrink: 0;
    }

    .btn-copy-mini:hover {
      color: #38bdf8;
      border-color: #38bdf8;
    }

    .insp-cta-stack {
      display: flex;
      flex-direction: column;
      gap: 0.4rem;
    }

    .insp-cta-row {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 0.4rem;
    }

    .btn-insp-primary {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 0.4rem;
      background: linear-gradient(135deg, #2563eb 0%, #4f46e5 55%, #06b6d4 100%);
      color: #ffffff;
      border: 1px solid rgba(255, 255, 255, 0.14);
      border-radius: 8px;
      padding: 0.48rem 0.7rem;
      font-size: 0.75rem;
      font-weight: 700;
      cursor: pointer;
      transition: filter 0.15s;
    }

    .btn-insp-primary:hover {
      filter: brightness(1.12);
    }

    .btn-insp-secondary {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 0.32rem;
      background: rgba(30, 41, 59, 0.85);
      border: 1px solid rgba(148, 163, 184, 0.22);
      color: #e2e8f0;
      border-radius: 7px;
      padding: 0.38rem 0.5rem;
      font-size: 0.71rem;
      font-weight: 600;
      cursor: pointer;
      transition: all 0.15s;
    }

    .btn-insp-secondary:hover {
      border-color: #38bdf8;
      color: #ffffff;
    }

    .btn-insp-secondary.btn-breach-check {
      background: rgba(244, 63, 94, 0.14);
      border-color: rgba(244, 63, 94, 0.38);
      color: #fda4af;
    }

    .btn-insp-secondary.btn-breach-check:hover {
      background: rgba(244, 63, 94, 0.26);
      color: #ffffff;
    }

    .btn-insp-ghost {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 0.3rem;
      background: rgba(15, 23, 42, 0.65);
      border: 1px solid rgba(148, 163, 184, 0.14);
      color: #94a3b8;
      border-radius: 6px;
      padding: 0.32rem 0.45rem;
      font-size: 0.69rem;
      text-decoration: none;
      cursor: pointer;
    }

    .btn-insp-ghost:hover {
      color: #f8fafc;
      border-color: rgba(148, 163, 184, 0.3);
    }

    .insp-section {
      display: flex;
      flex-direction: column;
      gap: 0.42rem;
      padding-top: 0.6rem;
      border-top: 1px solid rgba(148, 163, 184, 0.1);
    }

    .insp-sec-title {
      font-size: 0.66rem;
      font-weight: 800;
      text-transform: uppercase;
      letter-spacing: 0.06em;
      color: #64748b;
    }

    .text-rose { color: #fb7185 !important; }
    .text-amber { color: #fbbf24 !important; }

    .leak-classes-wrap {
      display: flex;
      flex-wrap: wrap;
      gap: 0.3rem;
    }

    .leak-class-pill {
      font-size: 0.67rem;
      font-weight: 700;
      background: rgba(244, 63, 94, 0.15);
      border: 1px solid rgba(244, 63, 94, 0.38);
      color: #fecdd3;
      padding: 0.15rem 0.45rem;
      border-radius: 5px;
    }

    .insp-kv-table {
      display: flex;
      flex-direction: column;
      gap: 0.32rem;
    }

    .insp-kv-row {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      gap: 0.5rem;
      font-size: 0.72rem;
      color: #94a3b8;
    }

    .insp-kv-row strong,
    .insp-kv-row code {
      color: #e2e8f0;
      text-align: right;
      word-break: break-word;
      font-size: 0.71rem;
    }

    .neighbors-list,
    .type-breakdown-list {
      display: flex;
      flex-direction: column;
      gap: 0.28rem;
      max-height: 215px;
      overflow-y: auto;
    }

    .neighbor-item,
    .breakdown-row {
      display: flex;
      align-items: center;
      gap: 0.48rem;
      width: 100%;
      text-align: left;
      background: rgba(15, 23, 42, 0.75);
      border: 1px solid rgba(148, 163, 184, 0.1);
      border-radius: 7px;
      padding: 0.38rem 0.55rem;
      color: #cbd5e1;
      cursor: pointer;
      transition: all 0.14s;
    }

    .neighbor-item:hover,
    .breakdown-row:hover {
      background: rgba(30, 41, 59, 0.95);
      border-color: rgba(56, 189, 248, 0.35);
      color: #ffffff;
    }

    .nb-dot {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      flex-shrink: 0;
    }

    .nb-copy {
      flex: 1;
      min-width: 0;
      display: flex;
      flex-direction: column;
    }

    .nb-copy strong {
      font-size: 0.73rem;
      color: #f1f5f9;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .nb-copy small {
      font-size: 0.64rem;
      color: #64748b;
      font-family: var(--font-mono);
    }

    .breakdown-row {
      justify-content: space-between;
      font-size: 0.73rem;
    }

    .bd-left {
      display: inline-flex;
      align-items: center;
      gap: 0.45rem;
    }

    .bd-count {
      font-family: var(--font-mono);
      font-size: 0.72rem;
      color: #38bdf8;
    }

    .insp-shortcuts {
      margin-top: auto;
      padding-top: 0.65rem;
      border-top: 1px solid rgba(148, 163, 184, 0.1);
      display: flex;
      flex-direction: column;
      gap: 0.25rem;
      font-size: 0.67rem;
      color: #64748b;
    }

    .insp-shortcuts code {
      color: #94a3b8;
      background: rgba(148, 163, 184, 0.1);
      padding: 0.06rem 0.32rem;
      border-radius: 4px;
      margin-right: 0.25rem;
    }
  `],
})
export class EntityGraphComponent implements OnInit, OnChanges, OnDestroy {
  @Input() graphData: EntityGraphData | null = null;
  @Output() nodePivot = new EventEmitter<{ query: string; expand: boolean; node: GraphNode }>();
  @Output() breachInspect = new EventEmitter<string>();
  @Output() graphModified = new EventEmitter<EntityGraphData>();

  @ViewChild('canvasRef', { static: true }) canvasRef!: ElementRef<HTMLCanvasElement>;
  @ViewChild('containerRef', { static: true }) containerRef!: ElementRef<HTMLDivElement>;

  private ctx!: CanvasRenderingContext2D;
  private animationFrameId: number | null = null;
  private resizeHandler = () => this.resizeCanvas();
  private lastTargetKey = '';

  nodes: GraphNode[] = [];
  edges: GraphEdge[] = [];

  layoutMode: GraphLayoutMode = 'concentric';
  nodeSearchQuery = '';
  activeTypeFilter = 'all';
  showInspectorPanel = true;
  isFullscreen = false;
  copiedFeedback = false;

  private zoom = 1.0;
  private panX = 0;
  private panY = 0;

  private isDraggingCanvas = false;
  private draggedNode: GraphNode | null = null;
  private dragMoved = false;
  private startMouseX = 0;
  private startMouseY = 0;

  hoveredNode: GraphNode | null = null;
  selectedNode: GraphNode | null = null;
  tooltipX = 0;
  tooltipY = 0;

  showAddNodeForm = false;
  customNodeLabel = '';
  customNodeType: GraphNode['type'] = 'person';
  customNodeRelation = 'vinculo_manual';

  // Raios dos anéis concêntricos para guia visual
  private concentricRadii: number[] = [];

  get zoomPercent(): number {
    return Math.round(this.zoom * 100);
  }

  get bridgeNodesCount(): number {
    return this.nodes.filter(n => n.bridge || (n.degree >= 2 && n.type !== 'target')).length;
  }

  get breachNodesCount(): number {
    return this.nodes.filter(n => n.type === 'breach').length;
  }

  get priorityNodes(): GraphNode[] {
    return this.nodes
      .filter(n => n.type === 'breach' || n.bridge || (n.degree >= 2 && n.type !== 'target'))
      .sort((a, b) => {
        const scoreA = (a.type === 'breach' ? 100 : 0) + (a.bridge ? 50 : 0) + (a.degree || 0);
        const scoreB = (b.type === 'breach' ? 100 : 0) + (b.bridge ? 50 : 0) + (b.degree || 0);
        return scoreB - scoreA;
      });
  }

  get categoryBreakdown(): Array<{ label: string; count: number; color: string; filterKey: string }> {
    const groups = [
      { label: 'Data Breaches / CVEs / Stealers', filterKey: 'breach', color: '#f43f5e' },
      { label: 'Empresas CNPJ & Sócios QSA', filterKey: 'company', color: '#a855f7' },
      { label: 'Domínios, IPs & Infraestrutura', filterKey: 'infra', color: '#10b981' },
      { label: 'Contas Sociais & Identidades', filterKey: 'social_account', color: '#3b82f6' },
      { label: 'Menções Web & Arquivos', filterKey: 'mention', color: '#64748b' },
    ];
    return groups
      .map(g => ({ ...g, count: this.totalVisibleCount(g.filterKey) }))
      .filter(g => g.count > 0);
  }

  @HostListener('document:keydown.escape')
  onEscapeKey(): void {
    if (this.isFullscreen) {
      this.isFullscreen = false;
      setTimeout(() => {
        this.resizeCanvas();
        this.fitToViewport();
      }, 30);
    } else if (this.selectedNode) {
      this.clearSelection();
    }
  }

  ngOnInit(): void {
    this.initCanvas();
    if (this.graphData) {
      this.loadGraphData(true);
    }
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['graphData'] && this.graphData) {
      const incomingTarget = String(this.graphData.target || '');
      const isFreshTarget = incomingTarget !== this.lastTargetKey;
      this.lastTargetKey = incomingTarget;
      this.loadGraphData(isFreshTarget);
    }
  }

  ngOnDestroy(): void {
    if (this.animationFrameId) {
      cancelAnimationFrame(this.animationFrameId);
    }
    window.removeEventListener('resize', this.resizeHandler);
  }

  toggleFullscreen(): void {
    this.isFullscreen = !this.isFullscreen;
    setTimeout(() => {
      this.resizeCanvas();
      this.fitToViewport();
    }, 35);
  }

  toggleInspectorPanel(): void {
    this.showInspectorPanel = !this.showInspectorPanel;
    setTimeout(() => {
      this.resizeCanvas();
      this.fitToViewport();
    }, 35);
  }

  setLayoutMode(mode: GraphLayoutMode): void {
    this.layoutMode = mode;
    if (mode === 'concentric') {
      this.applyConcentricLayout();
      this.stopSimulation();
      this.fitToViewport();
    } else if (mode === 'hierarchy') {
      this.applyHierarchyLayout();
      this.stopSimulation();
      this.fitToViewport();
    } else {
      this.concentricRadii = [];
      this.startForceSimulation(180);
    }
  }

  setTypeFilter(filter: string): void {
    this.activeTypeFilter = filter;
    this.render();
  }

  onSearchInput(): void {
    const q = this.nodeSearchQuery.trim().toLowerCase();
    if (q.length >= 2) {
      const match = this.nodes.find(n => n.label.toLowerCase().includes(q));
      if (match) {
        this.centerOnPoint(match.x || 0, match.y || 0, Math.max(this.zoom, 1.05));
      }
    }
    this.render();
  }

  clearNodeSearch(): void {
    this.nodeSearchQuery = '';
    this.render();
  }

  clearSelection(): void {
    this.selectedNode = null;
    this.render();
  }

  focusOnNode(node: GraphNode): void {
    this.selectedNode = node;
    if (this.shouldFilterNode(node)) {
      this.activeTypeFilter = 'all';
    }
    this.centerOnPoint(node.x || 0, node.y || 0, Math.max(this.zoom, 1.12));
    this.render();
  }

  togglePinNode(node: GraphNode): void {
    node.pinned = !node.pinned;
    this.render();
  }

  copyNodeValue(node: GraphNode): void {
    const text = String(node.metadata?.['pivot_query'] || node.label || '');
    if (navigator?.clipboard) {
      navigator.clipboard.writeText(text).catch(() => {});
    }
    this.copiedFeedback = true;
    setTimeout(() => (this.copiedFeedback = false), 1600);
  }

  triggerBreachLookup(node: GraphNode): void {
    const q = String(
      node.metadata?.['email'] ||
      node.metadata?.['domain'] ||
      node.metadata?.['pivot_query'] ||
      node.label
    ).trim();
    if (q) {
      this.breachInspect.emit(q);
    }
  }

  totalVisibleCount(filterKey: string): number {
    if (filterKey === 'all') return this.nodes.length;
    return this.nodes.filter(n => n.type !== 'target' && !this.matchesFilterExclusion(n, filterKey)).length;
  }

  getConnectedNeighbors(node: GraphNode): NeighborConnection[] {
    const nodeMap = new Map<string, GraphNode>();
    this.nodes.forEach(n => nodeMap.set(n.id, n));
    const list: NeighborConnection[] = [];
    for (const e of this.edges) {
      if (e.source === node.id) {
        const other = nodeMap.get(e.target);
        if (other) list.push({ node: other, relationship: e.relationship, direction: 'outgoing' });
      } else if (e.target === node.id) {
        const other = nodeMap.get(e.source);
        if (other) list.push({ node: other, relationship: e.relationship, direction: 'incoming' });
      }
    }
    return list;
  }

  getTypeLabel(type: GraphNode['type']): string {
    const labels: Record<string, string> = {
      target: 'Alvo Central',
      breach: 'Exposição / Alerta',
      company: 'Empresa / CNPJ',
      person: 'Pessoa / Sócio',
      domain: 'Domínio / Host',
      tracker: 'IP / Infra / Tracker',
      email: 'E-mail',
      social_account: 'Conta Confirmada',
      social_link: 'Link Social',
      crypto: 'Blockchain / Cripto',
      geo: 'Geolocalização',
      hash: 'Hash / Malware',
      file: 'Artefato Forense',
      mention: 'Menção Web',
    };
    return labels[type] || type;
  }

  private initCanvas(): void {
    const canvas = this.canvasRef.nativeElement;
    this.ctx = canvas.getContext('2d')!;
    this.resizeCanvas();
    window.addEventListener('resize', this.resizeHandler);
  }

  private resizeCanvas(): void {
    if (!this.containerRef?.nativeElement || !this.canvasRef?.nativeElement || !this.ctx) return;
    const container = this.containerRef.nativeElement;
    const canvas = this.canvasRef.nativeElement;
    const width = container.clientWidth || 820;
    const height = container.clientHeight || 560;
    const dpr = window.devicePixelRatio || 1;

    canvas.width = width * dpr;
    canvas.height = height * dpr;
    canvas.style.width = `${width}px`;
    canvas.style.height = `${height}px`;

    this.ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    this.render();
  }

  private loadGraphData(isFreshTarget: boolean): void {
    if (!this.graphData) return;

    // Preserva coordenadas existentes quando expandimos um pivô no mesmo alvo
    const existingPositions = new Map<string, { x: number; y: number; pinned?: boolean }>();
    if (!isFreshTarget) {
      for (const prev of this.nodes) {
        if (prev.x !== undefined && prev.y !== undefined) {
          existingPositions.set(prev.id, { x: prev.x, y: prev.y, pinned: prev.pinned });
        }
      }
    } else {
      this.selectedNode = null;
      this.activeTypeFilter = 'all';
      this.nodeSearchQuery = '';
    }

    this.edges = (this.graphData.edges || []).map(e => ({ ...e }));

    // Mapa auxiliar de pai para posicionar nós recém-expandidos perto da origem
    const parentLookup = new Map<string, string>();
    for (const e of this.edges) {
      if (!parentLookup.has(e.target)) {
        parentLookup.set(e.target, e.source);
      }
    }

    this.nodes = (this.graphData.nodes || []).map((n, idx) => {
      const saved = existingPositions.get(n.id);
      if (saved) {
        return { ...n, x: saved.x, y: saved.y, pinned: saved.pinned, vx: 0, vy: 0 };
      }
      const parentId = parentLookup.get(n.id);
      const parentPos = parentId ? existingPositions.get(parentId) : undefined;
      const angle = (idx * 2.399963) % (Math.PI * 2); // Golden angle distribution
      return {
        ...n,
        x: parentPos ? parentPos.x + Math.cos(angle) * 125 : 0,
        y: parentPos ? parentPos.y + Math.sin(angle) * 125 : 0,
        vx: 0,
        vy: 0,
      };
    });

    // Revalida selectedNode se ainda existir
    if (this.selectedNode) {
      this.selectedNode = this.nodes.find(n => n.id === this.selectedNode!.id) || null;
    }

    if (this.layoutMode === 'concentric') {
      this.applyConcentricLayout();
      setTimeout(() => this.fitToViewport(), 10);
    } else if (this.layoutMode === 'hierarchy') {
      this.applyHierarchyLayout();
      setTimeout(() => this.fitToViewport(), 10);
    } else {
      if (isFreshTarget) {
        this.applyConcentricLayout();
      }
      this.concentricRadii = [];
      this.startForceSimulation(isFreshTarget ? 160 : 120);
    }
  }

  /**
   * Layout 1: Radial Concêntrico Determinístico agrupado por categoria e distância topológica.
   */
  private applyConcentricLayout(): void {
    const cx = 0;
    const cy = 0;
    const targetNode = this.nodes.find(n => n.type === 'target') || this.nodes[0];
    if (!targetNode) return;

    targetNode.x = cx;
    targetNode.y = cy;

    // Calcula distância BFS a partir do alvo central
    const bfsDepth = this.computeBfsDepth(targetNode.id);

    const ring1Types = new Set(['breach', 'company', 'person', 'email', 'crypto', 'hash', 'file']);
    const ring1: GraphNode[] = [];
    const ring2: GraphNode[] = [];
    const ring3: GraphNode[] = [];

    const typeOrder: Record<string, number> = {
      breach: 1,
      company: 2,
      person: 3,
      email: 4,
      crypto: 5,
      hash: 6,
      file: 7,
      domain: 8,
      tracker: 9,
      geo: 10,
      social_account: 11,
      social_link: 12,
      mention: 13,
    };

    for (const n of this.nodes) {
      if (n === targetNode) continue;
      const depth = bfsDepth.get(n.id) ?? 1;
      if (depth >= 2 && !n.bridge) {
        ring3.push(n);
      } else if (ring1Types.has(n.type) || n.bridge) {
        ring1.push(n);
      } else {
        ring2.push(n);
      }
    }

    // Se ring1 estiver vazio, promove parte de ring2 para o primeiro anel ficar equilibrado
    if (ring1.length === 0 && ring2.length > 0) {
      const promoteCount = Math.min(8, Math.ceil(ring2.length / 2));
      ring1.push(...ring2.splice(0, promoteCount));
    }

    const sortByCategory = (arr: GraphNode[]) =>
      arr.sort((a, b) => (typeOrder[a.type] || 99) - (typeOrder[b.type] || 99) || a.label.localeCompare(b.label));

    sortByCategory(ring1);
    sortByCategory(ring2);
    sortByCategory(ring3);

    this.concentricRadii = [];
    const r1 = Math.max(165, ring1.length * 22);
    this.placeRing(ring1, cx, cy, r1, -Math.PI / 2);
    if (ring1.length > 0) this.concentricRadii.push(r1);

    if (ring2.length > 0) {
      const r2 = Math.max(r1 + 145, ring2.length * 19);
      this.placeRing(ring2, cx, cy, r2, -Math.PI / 2 + 0.24);
      this.concentricRadii.push(r2);

      if (ring3.length > 0) {
        const r3 = Math.max(r2 + 145, ring3.length * 20);
        this.placeRing(ring3, cx, cy, r3, -Math.PI / 2 + 0.12);
        this.concentricRadii.push(r3);
      }
    } else if (ring3.length > 0) {
      const r3 = Math.max(r1 + 155, ring3.length * 20);
      this.placeRing(ring3, cx, cy, r3, -Math.PI / 2 + 0.18);
      this.concentricRadii.push(r3);
    }
  }

  private placeRing(ringNodes: GraphNode[], cx: number, cy: number, radius: number, startAngle: number): void {
    const count = ringNodes.length;
    if (!count) return;
    for (let i = 0; i < count; i++) {
      const n = ringNodes[i];
      if (n.pinned && n.x !== undefined && n.y !== undefined) continue;
      const angle = startAngle + (i / count) * Math.PI * 2;
      n.x = cx + Math.cos(angle) * radius;
      n.y = cy + Math.sin(angle) * radius;
      n.vx = 0;
      n.vy = 0;
    }
  }

  /**
   * Layout 2: Árvore Hierárquica (Esquerda -> Direita por profundidade de vínculo e categoria).
   */
  private applyHierarchyLayout(): void {
    this.concentricRadii = [];
    const targetNode = this.nodes.find(n => n.type === 'target') || this.nodes[0];
    if (!targetNode) return;

    const bfsDepth = this.computeBfsDepth(targetNode.id);
    const columns = new Map<number, GraphNode[]>();

    for (const n of this.nodes) {
      let col = n === targetNode ? 0 : (bfsDepth.get(n.id) ?? 1);
      // Separa menções e contas numerosas numa coluna secundária para manter legibilidade vertical
      if (col === 1 && (n.type === 'mention' || n.type === 'social_account') && this.nodes.length > 14) {
        col = 2;
      } else if (col >= 2 && this.nodes.length > 14) {
        col = col + 1;
      }
      if (!columns.has(col)) columns.set(col, []);
      columns.get(col)!.push(n);
    }

    const colSpacing = 290;
    const rowSpacing = 54;
    const sortedCols = Array.from(columns.keys()).sort((a, b) => a - b);

    sortedCols.forEach((colKey, colIdx) => {
      const list = columns.get(colKey)!;
      list.sort((a, b) => a.type.localeCompare(b.type) || a.label.localeCompare(b.label));
      const totalH = (list.length - 1) * rowSpacing;
      const xPos = colIdx * colSpacing;
      list.forEach((node, rowIdx) => {
        if (node.pinned && node.x !== undefined && node.y !== undefined) return;
        node.x = xPos;
        node.y = -totalH / 2 + rowIdx * rowSpacing;
        node.vx = 0;
        node.vy = 0;
      });
    });
  }

  private computeBfsDepth(rootId: string): Map<string, number> {
    const depth = new Map<string, number>([[rootId, 0]]);
    const adj = new Map<string, string[]>();
    for (const e of this.edges) {
      if (!adj.has(e.source)) adj.set(e.source, []);
      if (!adj.has(e.target)) adj.set(e.target, []);
      adj.get(e.source)!.push(e.target);
      adj.get(e.target)!.push(e.source);
    }
    const queue: string[] = [rootId];
    while (queue.length > 0) {
      const curr = queue.shift()!;
      const d = depth.get(curr)!;
      for (const nxt of adj.get(curr) || []) {
        if (!depth.has(nxt)) {
          depth.set(nxt, d + 1);
          queue.push(nxt);
        }
      }
    }
    return depth;
  }

  /**
   * Layout 3: Simulação Física Orgânica com Anti-Colisão de Rótulos.
   */
  private startForceSimulation(maxFrames = 160): void {
    this.stopSimulation();
    let frame = 0;
    const step = () => {
      this.updateForcePhysics();
      this.render();
      frame++;
      if (frame < maxFrames || this.draggedNode) {
        this.animationFrameId = requestAnimationFrame(step);
      } else if (frame === maxFrames) {
        this.fitToViewport();
      }
    };
    this.animationFrameId = requestAnimationFrame(step);
  }

  private stopSimulation(): void {
    if (this.animationFrameId) {
      cancelAnimationFrame(this.animationFrameId);
      this.animationFrameId = null;
    }
  }

  private updateForcePhysics(): void {
    const minDist = 105;
    // 1. Repulsão Coulomb + Anti-Colisão
    for (let i = 0; i < this.nodes.length; i++) {
      for (let j = i + 1; j < this.nodes.length; j++) {
        const na = this.nodes[i];
        const nb = this.nodes[j];
        const dx = (nb.x || 0) - (na.x || 0);
        const dy = (nb.y || 0) - (na.y || 0);
        const dist = Math.sqrt(dx * dx + dy * dy) || 0.5;

        if (dist < 280) {
          const push = dist < minDist ? (minDist - dist) * 0.08 : ((280 - dist) / dist) * 0.035;
          const fx = (dx / dist) * push;
          const fy = (dy / dist) * push;
          if (na !== this.draggedNode && na.type !== 'target' && !na.pinned) {
            na.vx = (na.vx || 0) - fx;
            na.vy = (na.vy || 0) - fy;
          }
          if (nb !== this.draggedNode && nb.type !== 'target' && !nb.pinned) {
            nb.vx = (nb.vx || 0) + fx;
            nb.vy = (nb.vy || 0) + fy;
          }
        }
      }
    }

    // 2. Molas das Arestas
    const nodeMap = new Map<string, GraphNode>();
    this.nodes.forEach(n => nodeMap.set(n.id, n));

    for (const edge of this.edges) {
      const src = nodeMap.get(edge.source);
      const tgt = nodeMap.get(edge.target);
      if (!src || !tgt) continue;

      const dx = (tgt.x || 0) - (src.x || 0);
      const dy = (tgt.y || 0) - (src.y || 0);
      const dist = Math.sqrt(dx * dx + dy * dy) || 1;
      const ideal = src.type === 'target' || tgt.type === 'target' ? 185 : 140;
      const spring = (dist - ideal) * 0.012;

      if (src !== this.draggedNode && src.type !== 'target' && !src.pinned) {
        src.vx = (src.vx || 0) + (dx / dist) * spring;
        src.vy = (src.vy || 0) + (dy / dist) * spring;
      }
      if (tgt !== this.draggedNode && tgt.type !== 'target' && !tgt.pinned) {
        tgt.vx = (tgt.vx || 0) - (dx / dist) * spring;
        tgt.vy = (tgt.vy || 0) - (dy / dist) * spring;
      }
    }

    // 3. Integração com amortecimento
    for (const node of this.nodes) {
      if (node === this.draggedNode || node.pinned) continue;
      if (node.type === 'target') {
        node.x = 0;
        node.y = 0;
        continue;
      }
      node.vx = ((node.vx || 0) - (node.x || 0) * 0.0008) * 0.82;
      node.vy = ((node.vy || 0) - (node.y || 0) * 0.0008) * 0.82;
      node.x = (node.x || 0) + node.vx;
      node.y = (node.y || 0) + node.vy;
    }
  }

  /**
   * Enquadra todos os nós visíveis perfeitamente no viewport atual.
   */
  fitToViewport(): void {
    if (!this.containerRef?.nativeElement) return;
    const visible = this.nodes.filter(n => !this.shouldFilterNode(n));
    if (visible.length === 0) return;

    const width = this.containerRef.nativeElement.clientWidth || 820;
    const height = this.containerRef.nativeElement.clientHeight || 560;

    let minX = Infinity;
    let maxX = -Infinity;
    let minY = Infinity;
    let maxY = -Infinity;

    for (const n of visible) {
      const x = n.x || 0;
      const y = n.y || 0;
      if (x < minX) minX = x;
      if (x > maxX) maxX = x;
      if (y < minY) minY = y;
      if (y > maxY) maxY = y;
    }

    const padX = 150;
    const padY = 115;
    const graphW = Math.max(260, maxX - minX + padX * 2);
    const graphH = Math.max(220, maxY - minY + padY * 2);

    const scale = Math.min(width / graphW, height / graphH);
    this.zoom = Math.max(0.38, Math.min(1.25, scale));

    const midX = (minX + maxX) / 2;
    const midY = (minY + maxY) / 2;
    this.panX = width / 2 - midX * this.zoom;
    this.panY = height / 2 - midY * this.zoom;

    this.render();
  }

  private centerOnPoint(wx: number, wy: number, targetZoom = this.zoom): void {
    const width = this.containerRef.nativeElement.clientWidth || 820;
    const height = this.containerRef.nativeElement.clientHeight || 560;
    this.zoom = targetZoom;
    this.panX = width / 2 - wx * this.zoom;
    this.panY = height / 2 - wy * this.zoom;
  }

  private render(): void {
    if (!this.ctx || !this.containerRef?.nativeElement) return;
    const width = this.containerRef.nativeElement.clientWidth || 820;
    const height = this.containerRef.nativeElement.clientHeight || 560;

    this.ctx.clearRect(0, 0, width, height);
    this.ctx.save();
    this.ctx.translate(this.panX, this.panY);
    this.ctx.scale(this.zoom, this.zoom);

    // 0. Dot-Matrix Grid
    const gridStep = 42;
    const startX = Math.floor((-this.panX / this.zoom) / gridStep) * gridStep - gridStep;
    const endX = startX + width / this.zoom + gridStep * 3;
    const startY = Math.floor((-this.panY / this.zoom) / gridStep) * gridStep - gridStep;
    const endY = startY + height / this.zoom + gridStep * 3;
    this.ctx.fillStyle = 'rgba(148, 163, 184, 0.11)';
    for (let gx = startX; gx < endX; gx += gridStep) {
      for (let gy = startY; gy < endY; gy += gridStep) {
        this.ctx.fillRect(gx, gy, 1.2, 1.2);
      }
    }

    // 0B. Anéis Guia Sutis no Modo Radial
    if (this.layoutMode === 'concentric' && this.concentricRadii.length > 0) {
      this.ctx.save();
      this.ctx.setLineDash([4, 6]);
      this.ctx.strokeStyle = 'rgba(148, 163, 184, 0.11)';
      this.ctx.lineWidth = 1;
      for (const r of this.concentricRadii) {
        this.ctx.beginPath();
        this.ctx.arc(0, 0, r, 0, Math.PI * 2);
        this.ctx.stroke();
      }
      this.ctx.restore();
    }

    const nodeMap = new Map<string, GraphNode>();
    this.nodes.forEach(n => nodeMap.set(n.id, n));

    const focusNode = this.hoveredNode || this.selectedNode;
    const searchTerm = this.nodeSearchQuery.trim().toLowerCase();
    const neighborIds = new Set<string>();
    if (focusNode) {
      neighborIds.add(focusNode.id);
      for (const e of this.edges) {
        if (e.source === focusNode.id) neighborIds.add(e.target);
        if (e.target === focusNode.id) neighborIds.add(e.source);
      }
    }

    // 1. Arestas Bézier Curvas com Setas Direcionais
    for (const edge of this.edges) {
      const src = nodeMap.get(edge.source);
      const tgt = nodeMap.get(edge.target);
      if (!src || !tgt) continue;
      if (this.shouldFilterNode(src) || this.shouldFilterNode(tgt)) continue;

      const isFocusedEdge = Boolean(focusNode && (src === focusNode || tgt === focusNode));
      const isBreachEdge = tgt.type === 'breach' || src.type === 'breach';
      const isDimmed = Boolean(
        (focusNode && !isFocusedEdge) ||
        (searchTerm && !this.nodeMatchesSearch(src, searchTerm) && !this.nodeMatchesSearch(tgt, searchTerm))
      );

      const sx = src.x || 0;
      const sy = src.y || 0;
      const tx = tgt.x || 0;
      const ty = tgt.y || 0;
      const dx = tx - sx;
      const dy = ty - sy;
      const dist = Math.sqrt(dx * dx + dy * dy) || 1;

      // Curvatura sutil quadrática para separação visual limpa
      const curveOffset = this.layoutMode === 'hierarchy' ? 0 : Math.min(22, dist * 0.09);
      const mx = (sx + tx) / 2 - (dy / dist) * curveOffset;
      const my = (sy + ty) / 2 + (dx / dist) * curveOffset;

      this.ctx.beginPath();
      this.ctx.moveTo(sx, sy);
      if (this.layoutMode === 'hierarchy') {
        const c1x = sx + dx * 0.45;
        const c2x = sx + dx * 0.55;
        this.ctx.bezierCurveTo(c1x, sy, c2x, ty, tx, ty);
      } else {
        this.ctx.quadraticCurveTo(mx, my, tx, ty);
      }

      if (isFocusedEdge) {
        this.ctx.strokeStyle = isBreachEdge ? 'rgba(244, 63, 94, 0.88)' : 'rgba(56, 189, 248, 0.85)';
        this.ctx.lineWidth = 2.0;
      } else if (isDimmed) {
        this.ctx.strokeStyle = 'rgba(148, 163, 184, 0.06)';
        this.ctx.lineWidth = 1.0;
      } else {
        this.ctx.strokeStyle = isBreachEdge ? 'rgba(244, 63, 94, 0.34)' : 'rgba(148, 163, 184, 0.2)';
        this.ctx.lineWidth = 1.15;
      }
      this.ctx.stroke();

      // Seta direcional
      const endAngle = this.layoutMode === 'hierarchy'
        ? Math.atan2(ty - sy, tx - sx)
        : Math.atan2(ty - my, tx - mx);
      const tgtRadius = this.getNodeRadius(tgt);
      const ax = tx - Math.cos(endAngle) * (tgtRadius + 4);
      const ay = ty - Math.sin(endAngle) * (tgtRadius + 4);

      this.ctx.beginPath();
      this.ctx.moveTo(ax, ay);
      this.ctx.lineTo(ax - 6.5 * Math.cos(endAngle - 0.44), ay - 6.5 * Math.sin(endAngle - 0.44));
      this.ctx.lineTo(ax - 6.5 * Math.cos(endAngle + 0.44), ay - 6.5 * Math.sin(endAngle + 0.44));
      this.ctx.closePath();
      this.ctx.fillStyle = isFocusedEdge
        ? (isBreachEdge ? '#fb7185' : '#38bdf8')
        : (isDimmed ? 'rgba(148, 163, 184, 0.08)' : 'rgba(148, 163, 184, 0.32)');
      this.ctx.fill();

      // Rótulo da aresta em foco
      if (isFocusedEdge && edge.relationship) {
        const lx = this.layoutMode === 'hierarchy' ? (sx + tx) / 2 : 0.25 * sx + 0.5 * mx + 0.25 * tx;
        const ly = this.layoutMode === 'hierarchy' ? (sy + ty) / 2 : 0.25 * sy + 0.5 * my + 0.25 * ty;
        this.ctx.font = '600 9px "JetBrains Mono", monospace';
        const txt = edge.relationship;
        const tw = this.ctx.measureText(txt).width + 10;
        this.ctx.fillStyle = 'rgba(6, 9, 18, 0.92)';
        this.ctx.fillRect(lx - tw / 2, ly - 7.5, tw, 15);
        this.ctx.strokeStyle = isBreachEdge ? 'rgba(244, 63, 94, 0.5)' : 'rgba(56, 189, 248, 0.4)';
        this.ctx.lineWidth = 0.8;
        this.ctx.strokeRect(lx - tw / 2, ly - 7.5, tw, 15);
        this.ctx.fillStyle = isBreachEdge ? '#fda4af' : '#7dd3fc';
        this.ctx.textAlign = 'center';
        this.ctx.textBaseline = 'middle';
        this.ctx.fillText(txt, lx, ly);
        this.ctx.textBaseline = 'alphabetic';
      }
    }

    // 2. Nós Táticos com Halo Semântico e Pill Legível
    for (const node of this.nodes) {
      if (this.shouldFilterNode(node)) continue;

      const isTarget = node.type === 'target';
      const isSelected = this.selectedNode === node;
      const isHovered = this.hoveredNode === node;
      const isSearchHit = Boolean(searchTerm && this.nodeMatchesSearch(node, searchTerm));
      const isBridge = Boolean(node.bridge || (node.degree >= 2 && !isTarget));
      const isDimmed = Boolean(
        (focusNode && !neighborIds.has(node.id)) ||
        (searchTerm && !isSearchHit)
      );

      this.ctx.save();
      if (isDimmed) {
        this.ctx.globalAlpha = 0.24;
      }

      const radius = this.getNodeRadius(node);
      const color = this.getNodeColor(node);
      const nx = node.x || 0;
      const ny = node.y || 0;

      // Halo exterior para Alvo, Selecionado, Busca, Breach ou Ponte
      if (isTarget || isSelected || isHovered || isSearchHit || node.type === 'breach' || isBridge) {
        this.ctx.beginPath();
        this.ctx.arc(nx, ny, radius + (isSelected || isSearchHit ? 9 : 6.5), 0, Math.PI * 2);
        this.ctx.fillStyle = isSearchHit
          ? 'rgba(56, 189, 248, 0.34)'
          : node.type === 'breach'
            ? 'rgba(244, 63, 94, 0.24)'
            : isBridge
              ? 'rgba(251, 191, 36, 0.2)'
              : 'rgba(56, 189, 248, 0.22)';
        this.ctx.fill();

        if (isBridge && !isTarget) {
          this.ctx.beginPath();
          this.ctx.arc(nx, ny, radius + 4.2, 0, Math.PI * 2);
          this.ctx.lineWidth = 1.5;
          this.ctx.strokeStyle = '#fbbf24';
          this.ctx.stroke();
        }
      }

      // Núcleo escuro + anel colorido
      this.ctx.beginPath();
      this.ctx.arc(nx, ny, radius, 0, Math.PI * 2);
      this.ctx.fillStyle = isTarget ? color : (node.type === 'breach' ? '#2a0915' : '#0b1120');
      this.ctx.fill();
      this.ctx.lineWidth = isSelected || isHovered || isSearchHit ? 3.0 : 2.2;
      this.ctx.strokeStyle = isSelected || isHovered || isSearchHit ? '#ffffff' : color;
      this.ctx.stroke();

      // Indicador de nó fixado (pin)
      if (node.pinned && !isTarget) {
        this.ctx.beginPath();
        this.ctx.arc(nx + radius * 0.72, ny - radius * 0.72, 3.2, 0, Math.PI * 2);
        this.ctx.fillStyle = '#38bdf8';
        this.ctx.fill();
      }

      // Glifo central
      this.ctx.fillStyle = isTarget ? '#ffffff' : color;
      this.ctx.font = `700 ${isTarget ? 10.5 : 8.5}px "JetBrains Mono", monospace`;
      this.ctx.textAlign = 'center';
      this.ctx.textBaseline = 'middle';
      this.ctx.fillText(this.getNodeGlyph(node.type), nx, ny + 0.5);
      this.ctx.textBaseline = 'alphabetic';

      // Rótulo pill abaixo do nó
      const maxChars = isSelected || isHovered ? 38 : 26;
      const labelText = node.label.length > maxChars ? node.label.slice(0, maxChars - 1) + '…' : node.label;
      this.ctx.font = isTarget || isSelected
        ? '700 11px "Plus Jakarta Sans", Inter, sans-serif'
        : '600 9.5px "Plus Jakarta Sans", Inter, sans-serif';
      const labelW = this.ctx.measureText(labelText).width + 12;
      const ly = ny + radius + 14;

      this.ctx.fillStyle = isSelected || isSearchHit ? 'rgba(15, 23, 42, 0.96)' : 'rgba(6, 9, 18, 0.84)';
      this.ctx.fillRect(nx - labelW / 2, ly - 9.5, labelW, 15);
      if (isSelected || isSearchHit || node.type === 'breach') {
        this.ctx.strokeStyle = node.type === 'breach' ? 'rgba(244, 63, 94, 0.55)' : 'rgba(56, 189, 248, 0.55)';
        this.ctx.lineWidth = 0.9;
        this.ctx.strokeRect(nx - labelW / 2, ly - 9.5, labelW, 15);
      }

      this.ctx.fillStyle = isSelected || isHovered || isTarget
        ? '#ffffff'
        : node.type === 'breach'
          ? '#fecdd3'
          : 'rgba(226, 232, 240, 0.92)';
      this.ctx.textAlign = 'center';
      this.ctx.fillText(labelText, nx, ly + 1.5);

      this.ctx.restore();
    }

    this.ctx.restore();
  }

  private getNodeRadius(node: GraphNode): number {
    if (node.type === 'target') return 21;
    if (node.type === 'breach') return 14;
    return Math.max(11, Math.min(16, 9.5 + (node.degree || 1) * 1.6));
  }

  private nodeMatchesSearch(node: GraphNode, searchLower: string): boolean {
    if (node.label.toLowerCase().includes(searchLower)) return true;
    if (node.category?.toLowerCase().includes(searchLower)) return true;
    const pq = String(node.metadata?.['pivot_query'] || '').toLowerCase();
    return pq.includes(searchLower);
  }

  private getNodeGlyph(type: GraphNode['type']): string {
    switch (type) {
      case 'target': return 'HQ';
      case 'company': return 'PJ';
      case 'person': return 'ID';
      case 'email': return '@';
      case 'domain': return 'DNS';
      case 'social_account':
      case 'social_link': return 'SOC';
      case 'crypto': return 'BLK';
      case 'geo': return 'GPS';
      case 'hash': return 'SHA';
      case 'file': return 'DOC';
      case 'breach': return 'LEAK';
      case 'tracker': return 'IP';
      default: return 'WEB';
    }
  }

  getNodeColor(node: GraphNode): string {
    switch (node.type) {
      case 'target': return '#ec4899';
      case 'breach': return '#f43f5e';
      case 'company':
      case 'person': return '#a855f7';
      case 'social_account':
      case 'social_link': return '#3b82f6';
      case 'domain': return '#10b981';
      case 'tracker':
      case 'email':
      case 'hash': return '#f59e0b';
      case 'crypto':
      case 'geo': return '#06b6d4';
      case 'file': return '#6366f1';
      case 'mention': return '#64748b';
      default: return '#8b5cf6';
    }
  }

  private matchesFilterExclusion(node: GraphNode, filterKey: string): boolean {
    if (filterKey === 'all' || node.type === 'target') return false;
    if (filterKey === 'social_account') {
      return node.type !== 'social_account' && node.type !== 'social_link';
    }
    if (filterKey === 'company') {
      return node.type !== 'company' && node.type !== 'person';
    }
    if (filterKey === 'infra') {
      return !['domain', 'tracker', 'email', 'crypto', 'geo', 'hash'].includes(node.type);
    }
    if (filterKey === 'mention') {
      return node.type !== 'mention' && node.type !== 'file';
    }
    return node.type !== filterKey;
  }

  private shouldFilterNode(node: GraphNode): boolean {
    return this.matchesFilterExclusion(node, this.activeTypeFilter);
  }

  // ==========================================
  // Interações de Mouse e Canvas
  // ==========================================

  private screenToWorld(clientX: number, clientY: number): { x: number; y: number; rect: DOMRect } {
    const rect = this.canvasRef.nativeElement.getBoundingClientRect();
    return {
      x: (clientX - rect.left - this.panX) / this.zoom,
      y: (clientY - rect.top - this.panY) / this.zoom,
      rect,
    };
  }

  private hitTestNode(wx: number, wy: number): GraphNode | undefined {
    for (let i = this.nodes.length - 1; i >= 0; i--) {
      const n = this.nodes[i];
      if (this.shouldFilterNode(n)) continue;
      const r = this.getNodeRadius(n) + 6;
      const dx = (n.x || 0) - wx;
      const dy = (n.y || 0) - wy;
      if (dx * dx + dy * dy <= r * r) {
        return n;
      }
    }
    return undefined;
  }

  onMouseDown(e: MouseEvent): void {
    const { x, y } = this.screenToWorld(e.clientX, e.clientY);
    const clicked = this.hitTestNode(x, y);
    this.dragMoved = false;

    if (clicked) {
      this.selectedNode = clicked;
      this.draggedNode = clicked;
      this.render();
    } else {
      this.isDraggingCanvas = true;
      this.startMouseX = e.clientX - this.panX;
      this.startMouseY = e.clientY - this.panY;
    }
  }

  onMouseMove(e: MouseEvent): void {
    const { x, y, rect } = this.screenToWorld(e.clientX, e.clientY);

    if (this.draggedNode) {
      this.dragMoved = true;
      this.draggedNode.x = x;
      this.draggedNode.y = y;
      if (this.draggedNode.type !== 'target') {
        this.draggedNode.pinned = true;
      }
      this.render();
      return;
    }

    if (this.isDraggingCanvas) {
      this.dragMoved = true;
      this.panX = e.clientX - this.startMouseX;
      this.panY = e.clientY - this.startMouseY;
      this.render();
      return;
    }

    const hovered = this.hitTestNode(x, y) || null;
    if (hovered !== this.hoveredNode || hovered) {
      this.hoveredNode = hovered;
      if (hovered) {
        this.tooltipX = Math.min(rect.width - 250, e.clientX - rect.left);
        this.tooltipY = Math.min(rect.height - 90, e.clientY - rect.top);
      }
      this.render();
    }
  }

  onMouseUp(): void {
    if (!this.dragMoved && !this.draggedNode && this.isDraggingCanvas) {
      // Clique simples no fundo desmarca o nó atual
      this.selectedNode = null;
      this.render();
    }
    this.isDraggingCanvas = false;
    this.draggedNode = null;
  }

  onMouseLeave(): void {
    this.hoveredNode = null;
    this.isDraggingCanvas = false;
    this.draggedNode = null;
    this.render();
  }

  onDoubleClick(e: MouseEvent): void {
    const { x, y } = this.screenToWorld(e.clientX, e.clientY);
    const clicked = this.hitTestNode(x, y);
    if (clicked) {
      this.triggerNodePivot(clicked, true);
    }
  }

  onWheel(e: WheelEvent): void {
    e.preventDefault();
    const rect = this.canvasRef.nativeElement.getBoundingClientRect();
    const mx = e.clientX - rect.left;
    const my = e.clientY - rect.top;
    const prevZoom = this.zoom;
    const factor = e.deltaY < 0 ? 1.12 : 0.89;
    const nextZoom = Math.max(0.28, Math.min(3.2, prevZoom * factor));

    // Zoom centrado na posição do cursor
    this.panX = mx - ((mx - this.panX) / prevZoom) * nextZoom;
    this.panY = my - ((my - this.panY) / prevZoom) * nextZoom;
    this.zoom = nextZoom;
    this.render();
  }

  zoomIn(): void {
    const w = (this.containerRef.nativeElement.clientWidth || 820) / 2;
    const h = (this.containerRef.nativeElement.clientHeight || 560) / 2;
    const next = Math.min(3.2, this.zoom * 1.18);
    this.panX = w - ((w - this.panX) / this.zoom) * next;
    this.panY = h - ((h - this.panY) / this.zoom) * next;
    this.zoom = next;
    this.render();
  }

  zoomOut(): void {
    const w = (this.containerRef.nativeElement.clientWidth || 820) / 2;
    const h = (this.containerRef.nativeElement.clientHeight || 560) / 2;
    const next = Math.max(0.28, this.zoom * 0.84);
    this.panX = w - ((w - this.panX) / this.zoom) * next;
    this.panY = h - ((h - this.panY) / this.zoom) * next;
    this.zoom = next;
    this.render();
  }

  triggerNodePivot(node: GraphNode, expand: boolean): void {
    const pivotQuery =
      node.metadata?.['pivot_query'] ||
      node.metadata?.['domain'] ||
      node.metadata?.['email'] ||
      node.metadata?.['url'] ||
      node.label.replace(/^@\S+\s+\((.+)\)$/, '$1').replace(/^\[.*?\]\s*/, '');
    if (pivotQuery) {
      this.nodePivot.emit({ query: String(pivotQuery), expand, node });
    }
  }

  addCustomNode(): void {
    const label = this.customNodeLabel.trim();
    if (!label || !this.graphData) return;

    const anchorNode = this.selectedNode || this.nodes[0];
    if (!anchorNode) return;

    const newId = `manual_${Date.now()}`;
    const angle = Math.random() * Math.PI * 2;
    const newNode: GraphNode = {
      id: newId,
      label,
      type: this.customNodeType,
      category: 'manual_evidence',
      degree: 1,
      pinned: true,
      metadata: {
        pivot_query: label,
        indicator: 'Evidência manual adicionada pelo analista',
      },
      x: (anchorNode.x || 0) + Math.cos(angle) * 150,
      y: (anchorNode.y || 0) + Math.sin(angle) * 150,
      vx: 0,
      vy: 0,
    };

    const newEdge: GraphEdge = {
      source: anchorNode.id,
      target: newId,
      relationship: this.customNodeRelation.trim() || 'vinculo_manual',
      weight: 1.5,
    };

    anchorNode.degree = (anchorNode.degree || 1) + 1;
    if (anchorNode.degree >= 2 && anchorNode.type !== 'target') {
      anchorNode.bridge = true;
    }

    this.nodes.push(newNode);
    this.edges.push(newEdge);
    this.selectedNode = newNode;
    this.graphData.nodes = [...this.nodes];
    this.graphData.edges = [...this.edges];
    this.graphData.total_nodes = this.nodes.length;
    this.graphData.total_edges = this.edges.length;

    this.customNodeLabel = '';
    this.showAddNodeForm = false;
    this.render();
    this.graphModified.emit(this.graphData);
  }

  exportGraphMl(): void {
    if (!this.graphData) return;
    const esc = (s: any) =>
      String(s ?? '')
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;');

    const lines: string[] = [
      '<?xml version="1.0" encoding="UTF-8"?>',
      '<graphml xmlns="http://graphml.graphdrawing.org/xmlns">',
      '  <key id="label" for="node" attr.name="label" attr.type="string"/>',
      '  <key id="type" for="node" attr.name="type" attr.type="string"/>',
      '  <key id="category" for="node" attr.name="category" attr.type="string"/>',
      '  <key id="degree" for="node" attr.name="degree" attr.type="int"/>',
      '  <key id="bridge" for="node" attr.name="bridge" attr.type="boolean"/>',
      '  <key id="relationship" for="edge" attr.name="relationship" attr.type="string"/>',
      '  <key id="weight" for="edge" attr.name="weight" attr.type="double"/>',
      '  <graph id="ArgosOsintGraph" edgedefault="directed">',
    ];

    for (const n of this.graphData.nodes) {
      lines.push(`    <node id="${esc(n.id)}">`);
      lines.push(`      <data key="label">${esc(n.label)}</data>`);
      lines.push(`      <data key="type">${esc(n.type)}</data>`);
      lines.push(`      <data key="category">${esc(n.category)}</data>`);
      lines.push(`      <data key="degree">${n.degree || 0}</data>`);
      lines.push(`      <data key="bridge">${Boolean(n.bridge)}</data>`);
      lines.push('    </node>');
    }

    this.graphData.edges.forEach((e, idx) => {
      lines.push(`    <edge id="e${idx}" source="${esc(e.source)}" target="${esc(e.target)}">`);
      lines.push(`      <data key="relationship">${esc(e.relationship)}</data>`);
      lines.push(`      <data key="weight">${e.weight || 1.0}</data>`);
      lines.push('    </edge>');
    });

    lines.push('  </graph>');
    lines.push('</graphml>');

    const blob = new Blob([lines.join('\n')], { type: 'application/graphml+xml' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.download = `argos_grafo_${this.graphData.target || 'osint'}.graphml`;
    link.href = url;
    link.click();
    URL.revokeObjectURL(url);
  }

  exportPng(): void {
    const canvas = this.canvasRef.nativeElement;
    const link = document.createElement('a');
    link.download = `argos_grafo_${this.graphData?.target || 'analise'}.png`;
    link.href = canvas.toDataURL('image/png');
    link.click();
  }
}
