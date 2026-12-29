/**
 * BlockTics Client Extension: <bt-architecture-explorer>
 *
 * Referencia oficial de cómo integrar islas interactivas (Vanilla Web Components, React, Vue o Svelte)
 * dentro de cualquier página CMS de BlockTics mediante el widget `client-extension`.
 *
 * Contrato de entrada desde el CMS:
 *   - data-site       : código del sitio actual
 *   - data-page       : slug de la página actual
 *   - data-base-path  : ruta base (/public/<sitio> o /private/<sitio>)
 *   - data-props      : JSON con propiedades configuradas por el editor en el Page Builder
 *
 * Para montar React en este mismo patrón:
 *   import { createRoot } from 'react-dom/client';
 *   connectedCallback() {
 *     const props = JSON.parse(this.dataset.props || '{}');
 *     this._root = createRoot(this);
 *     this._root.render(<MyReactApp {...props} site={this.dataset.site} />);
 *   }
 *   disconnectedCallback() { this._root?.unmount(); }
 */

const TABS = [
  {
    id: 'core',
    badge: 'Núcleo compartido',
    label: 'BlockTics Core',
    headline: 'Un solo núcleo Java 25 + Spring Boot 3 listo para producción',
    description:
      'Incluye autenticación RBAC multi-tenant, CMS visual, motor ADT seguro, personalizador de diseño sin JARs, navegación jerárquica y runner de Site Initializers.',
    highlights: [
      'Aislamiento estricto por instanceId en todas las consultas',
      'Actualizas una sola imagen Docker y todos tus proyectos heredan mejoras',
      'SSR rápido con Thymeleaf + HTMX + Alpine.js y SEO nativo'
    ],
    snippetTitle: 'docker-compose.yml (Runtime Core)',
    snippet: `services:
  blocktics-core:
    image: blocktics/core:latest
    environment:
      BLOCKTICS_INITIALIZER_ENABLED: "true"
      BLOCKTICS_INITIALIZER_SOURCE: "classpath:initializers/mi-proyecto"
    volumes:
      - ./modules-custom:/app/plugins`
  },
  {
    id: 'sdk',
    badge: 'Desacoplado',
    label: 'SDK + Workspaces',
    headline: 'Cada cliente vive en su propio workspace liviano',
    description:
      'Tus proyectos (clínicas, marketplaces, academias) solo dependen de blocktics-sdk. No clonan ni duplican el repositorio core.',
    highlights: [
      'SPIs limpios: BlockTicsApp, SiteInitializerHandler y AppContext',
      'Compila únicamente tu lógica de negocio en segundos',
      'Despliegue reproducible con Docker y manifest declarativo'
    ],
    snippetTitle: 'build.gradle.kts (Workspace de negocio)',
    snippet: `dependencies {
  compileOnly("io.blocktics:blocktics-sdk:1.0.0-SNAPSHOT")
}

// Implementa tus entidades, endpoints y Site Initializer
// sin tocar una sola línea de blocktics-core.`
  },
  {
    id: 'cms',
    badge: 'Zero-JAR Themes',
    label: 'CMS + ADT + Temas',
    headline: 'Diseño moderno 100% configurable desde el navegador',
    description:
      'Combina 12 blueprints sectoriales, presets de color, tipografías, degradados fijos o animados y plantillas ADT editables en vivo.',
    highlights: [
      'Personalizador en tiempo real con vista Desktop / Tablet / Móvil',
      '11 widgets nativos listos para arrastrar y soltar en zonas',
      'Motor ADT libre de SpEL y reflexión: cero riesgo de SSTI'
    ],
    snippetTitle: 'SiteThemeConfig (JSON declarativo)',
    snippet: `{
  "preset": "midnight",
  "headerLayout": "split-cta",
  "backgroundMode": "gradient-animated",
  "gradientFrom": "#0f172a",
  "gradientVia": "#1e3a8a",
  "gradientTo": "#0ea5e9"
}`
  },
  {
    id: 'react',
    badge: 'Framework-agnostic',
    label: 'React / Vue / Islas',
    headline: 'Integra React, Vue o Svelte donde realmente aporta valor',
    description:
      'Sin convertir todo el portal en una SPA pesada. Compila tus widgets interactivos con Vite como Custom Elements y móntalos en cualquier página con el widget Client Extension.',
    highlights: [
      'Compatible con React 18/19, Vue 3, Svelte 5 o Vanilla Web Components',
      'Recibe data-site, data-page y data-props desde el Page Builder',
      'Validación estricta de tagName y scriptUrl en el servidor'
    ],
    snippetTitle: 'React como Client Extension (Vite ES Module)',
    snippet: `import { createRoot } from 'react-dom/client';
import { BookingWidget } from './BookingWidget';

class BtBookingElement extends HTMLElement {
  connectedCallback() {
    const props = JSON.parse(this.dataset.props || '{}');
    this.root = createRoot(this);
    this.root.render(<BookingWidget {...props} site={this.dataset.site} />);
  }
  disconnectedCallback() { this.root?.unmount(); }
}
customElements.define('bt-booking-widget', BtBookingElement);`
  }
];

class BtArchitectureExplorer extends HTMLElement {
  constructor() {
    super();
    this.attachShadow({ mode: 'open' });
    this._activeTab = 'core';
    this._projects = 3;
  }

  connectedCallback() {
    try {
      const props = JSON.parse(this.dataset.props || '{}');
      if (props.defaultTab && TABS.some((t) => t.id === props.defaultTab)) {
        this._activeTab = props.defaultTab;
      }
      if (props.defaultProjects && Number(props.defaultProjects) >= 1) {
        this._projects = Math.min(10, Math.max(1, Number(props.defaultProjects)));
      }
    } catch {
      // ignore malformed props
    }
    this._render();
  }

  _selectTab(tabId) {
    this._activeTab = tabId;
    this._render();
  }

  _updateProjects(val) {
    this._projects = Number(val);
    const weeksEl = this.shadowRoot.querySelector('[data-out="weeks"]');
    const countEl = this.shadowRoot.querySelector('[data-out="count"]');
    const savingsEl = this.shadowRoot.querySelector('[data-out="savings"]');
    const modulesEl = this.shadowRoot.querySelector('[data-out="modules"]');
    if (countEl) countEl.textContent = `${this._projects} ${this._projects === 1 ? 'proyecto' : 'proyectos'}`;
    if (weeksEl) weeksEl.textContent = `${this._projects * 9} semanas`;
    if (savingsEl) savingsEl.textContent = `${Math.min(78, 45 + this._projects * 5)}%`;
    if (modulesEl) modulesEl.textContent = `${this._projects * 6} módulos`;
  }

  _escapeHtml(str) {
    return String(str)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;');
  }

  _render() {
    const current = TABS.find((t) => t.id === this._activeTab) || TABS[0];
    const basePath = this.dataset.basePath || '/public/blocktics';
    const weeksSaved = this._projects * 9;
    const costReduction = Math.min(78, 45 + this._projects * 5);
    const modulesReused = this._projects * 6;

    this.shadowRoot.innerHTML = `
      <style>
        :host {
          display: block;
          font-family: inherit;
          color: #f8fafc;
        }
        * { box-sizing: border-box; }
        .shell {
          position: relative;
          overflow: hidden;
          border-radius: 1.5rem;
          background: radial-gradient(120% 100% at 10% 0%, rgba(37, 99, 235, 0.28), transparent 55%),
                      linear-gradient(145deg, #020617 0%, #0f172a 55%, #111827 100%);
          border: 1px solid rgba(148, 163, 184, 0.2);
          box-shadow: 0 24px 48px -20px rgba(2, 6, 23, 0.65);
          padding: 1.75rem;
        }
        @media (min-width: 768px) {
          .shell { padding: 2.25rem; }
        }
        .topbar {
          display: flex;
          flex-wrap: wrap;
          align-items: center;
          justify-content: space-between;
          gap: 1rem;
          margin-bottom: 1.5rem;
        }
        .pill {
          display: inline-flex;
          align-items: center;
          gap: 0.45rem;
          padding: 0.35rem 0.85rem;
          border-radius: 999px;
          background: rgba(255, 255, 255, 0.08);
          border: 1px solid rgba(255, 255, 255, 0.14);
          font-size: 0.72rem;
          font-weight: 700;
          letter-spacing: 0.06em;
          text-transform: uppercase;
          color: #93c5fd;
        }
        .dot {
          width: 7px;
          height: 7px;
          border-radius: 999px;
          background: #38bdf8;
          box-shadow: 0 0 10px #38bdf8;
        }
        .tabs {
          display: flex;
          flex-wrap: wrap;
          gap: 0.5rem;
        }
        .tab {
          appearance: none;
          border: 1px solid rgba(148, 163, 184, 0.22);
          background: rgba(15, 23, 42, 0.65);
          color: #cbd5e1;
          font-size: 0.82rem;
          font-weight: 600;
          padding: 0.55rem 0.95rem;
          border-radius: 0.75rem;
          cursor: pointer;
          transition: all 180ms ease;
        }
        .tab:hover {
          background: rgba(255, 255, 255, 0.1);
          color: #ffffff;
          transform: translateY(-1px);
        }
        .tab.active {
          background: var(--bt-brand-600, #2563eb);
          border-color: var(--bt-brand-500, #3b82f6);
          color: #ffffff;
          box-shadow: 0 8px 20px -6px rgba(37, 99, 235, 0.6);
        }
        .grid {
          display: grid;
          grid-template-columns: 1fr;
          gap: 1.5rem;
          align-items: start;
          animation: fadeSlide 240ms ease;
        }
        @media (min-width: 960px) {
          .grid { grid-template-columns: 1.1fr 0.9fr; gap: 2rem; }
        }
        @keyframes fadeSlide {
          from { opacity: 0; transform: translateY(6px); }
          to { opacity: 1; transform: translateY(0); }
        }
        .badge {
          display: inline-block;
          font-size: 0.72rem;
          font-weight: 700;
          text-transform: uppercase;
          letter-spacing: 0.06em;
          color: #38bdf8;
          margin-bottom: 0.5rem;
        }
        h3 {
          margin: 0;
          font-size: 1.45rem;
          line-height: 1.25;
          font-weight: 800;
          color: #ffffff;
          letter-spacing: -0.02em;
        }
        .desc {
          margin: 0.75rem 0 1.25rem;
          font-size: 0.92rem;
          line-height: 1.6;
          color: #cbd5e1;
        }
        .list {
          list-style: none;
          padding: 0;
          margin: 0;
          display: grid;
          gap: 0.65rem;
        }
        .list li {
          display: flex;
          align-items: flex-start;
          gap: 0.6rem;
          font-size: 0.87rem;
          color: #e2e8f0;
        }
        .check {
          flex-shrink: 0;
          width: 1.25rem;
          height: 1.25rem;
          border-radius: 999px;
          background: rgba(56, 189, 248, 0.16);
          color: #38bdf8;
          display: inline-flex;
          align-items: center;
          justify-content: center;
          font-size: 0.72rem;
          font-weight: 800;
          margin-top: 1px;
        }
        .code-card {
          background: rgba(2, 6, 23, 0.82);
          border: 1px solid rgba(148, 163, 184, 0.2);
          border-radius: 1rem;
          overflow: hidden;
        }
        .code-head {
          display: flex;
          align-items: center;
          justify-content: space-between;
          padding: 0.65rem 1rem;
          background: rgba(30, 41, 59, 0.65);
          border-bottom: 1px solid rgba(148, 163, 184, 0.15);
          font-size: 0.75rem;
          color: #94a3b8;
          font-weight: 600;
        }
        .dots { display: flex; gap: 0.35rem; }
        .dots span { width: 9px; height: 9px; border-radius: 999px; background: rgba(148, 163, 184, 0.35); }
        pre {
          margin: 0;
          padding: 1rem 1.1rem;
          overflow-x: auto;
          font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
          font-size: 0.78rem;
          line-height: 1.55;
          color: #e2e8f0;
        }
        .roi {
          margin-top: 1.75rem;
          padding-top: 1.5rem;
          border-top: 1px solid rgba(148, 163, 184, 0.18);
          display: grid;
          grid-template-columns: 1fr;
          gap: 1.25rem;
          align-items: center;
        }
        @media (min-width: 960px) {
          .roi { grid-template-columns: 1.1fr 1.4fr; }
        }
        .slider-label {
          display: flex;
          justify-content: space-between;
          align-items: center;
          font-size: 0.84rem;
          font-weight: 600;
          color: #cbd5e1;
          margin-bottom: 0.55rem;
        }
        .slider-val {
          color: #38bdf8;
          font-weight: 800;
        }
        input[type="range"] {
          width: 100%;
          accent-color: var(--bt-brand-500, #3b82f6);
          cursor: pointer;
        }
        .metrics {
          display: grid;
          grid-template-columns: repeat(3, minmax(0, 1fr));
          gap: 0.75rem;
        }
        .metric {
          background: rgba(255, 255, 255, 0.05);
          border: 1px solid rgba(148, 163, 184, 0.16);
          border-radius: 0.9rem;
          padding: 0.85rem;
          text-align: center;
        }
        .metric strong {
          display: block;
          font-size: 1.25rem;
          font-weight: 800;
          color: #ffffff;
          letter-spacing: -0.02em;
        }
        .metric span {
          display: block;
          margin-top: 0.2rem;
          font-size: 0.72rem;
          color: #94a3b8;
        }
        .cta-row {
          margin-top: 1.25rem;
          display: flex;
          flex-wrap: wrap;
          align-items: center;
          justify-content: space-between;
          gap: 0.75rem;
          font-size: 0.76rem;
          color: #94a3b8;
        }
        .cta-link {
          display: inline-flex;
          align-items: center;
          gap: 0.4rem;
          padding: 0.55rem 1rem;
          border-radius: 0.75rem;
          background: rgba(255, 255, 255, 0.1);
          border: 1px solid rgba(255, 255, 255, 0.18);
          color: #ffffff;
          text-decoration: none;
          font-weight: 600;
          font-size: 0.8rem;
          transition: background 180ms ease;
        }
        .cta-link:hover {
          background: var(--bt-brand-600, #2563eb);
          border-color: var(--bt-brand-500, #3b82f6);
        }
      </style>

      <div class="shell">
        <div class="topbar">
          <span class="pill"><span class="dot"></span>Client Extension en vivo · Custom Element</span>
          <div class="tabs" role="tablist" aria-label="Capas de arquitectura BlockTics">
            ${TABS.map(
              (t) => `<button type="button" class="tab ${t.id === current.id ? 'active' : ''}" data-tab="${t.id}" role="tab" aria-selected="${t.id === current.id}">${t.label}</button>`
            ).join('')}
          </div>
        </div>

        <div class="grid">
          <div>
            <span class="badge">${current.badge}</span>
            <h3>${current.headline}</h3>
            <p class="desc">${current.description}</p>
            <ul class="list">
              ${current.highlights
                .map((h) => `<li><span class="check">✓</span><span>${h}</span></li>`)
                .join('')}
            </ul>
          </div>

          <div class="code-card">
            <div class="code-head">
              <div class="dots"><span></span><span></span><span></span></div>
              <span>${current.snippetTitle}</span>
            </div>
            <pre><code>${this._escapeHtml(current.snippet)}</code></pre>
          </div>
        </div>

        <div class="roi">
          <div>
            <div class="slider-label">
              <span>Simulador de ahorro multi-proyecto</span>
              <span class="slider-val" data-out="count">${this._projects} ${this._projects === 1 ? 'proyecto' : 'proyectos'}</span>
            </div>
            <input type="range" min="1" max="10" value="${this._projects}" aria-label="Cantidad de proyectos sobre BlockTics"/>
          </div>
          <div class="metrics">
            <div class="metric">
              <strong data-out="weeks">${weeksSaved} semanas</strong>
              <span>Time-to-market ahorrado</span>
            </div>
            <div class="metric">
              <strong data-out="savings">${costReduction}%</strong>
              <span>Menos código repetido</span>
            </div>
            <div class="metric">
              <strong data-out="modules">${modulesReused} módulos</strong>
              <span>Core reutilizados</span>
            </div>
          </div>
        </div>

        <div class="cta-row">
          <span>Montado dinámicamente vía <code>&lt;bt-architecture-explorer&gt;</code> · mismo contrato para React, Vue o Svelte.</span>
          <a class="cta-link" href="${basePath}/contacto">Solicitar arquitectura →</a>
        </div>
      </div>
    `;

    this.shadowRoot.querySelectorAll('.tab').forEach((btn) => {
      btn.addEventListener('click', () => this._selectTab(btn.dataset.tab));
    });
    const slider = this.shadowRoot.querySelector('input[type="range"]');
    if (slider) {
      slider.addEventListener('input', (e) => this._updateProjects(e.target.value));
    }
  }
}

if (!customElements.get('bt-architecture-explorer')) {
  customElements.define('bt-architecture-explorer', BtArchitectureExplorer);
}
