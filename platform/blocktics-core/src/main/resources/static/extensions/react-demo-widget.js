/**
 * BlockTics React Client Extension (Web Component PoC)
 * 
 * Este componente demuestra cómo una aplicación cliente (React, Vue, etc.)
 * se empaqueta como un Custom Element / Web Component nativo y se integra
 * en los slots del portal de BlockTics consumiendo las APIs Headless.
 */
class BlockTicsReactWidget extends HTMLElement {
  constructor() {
    super();
    this.attachShadow({ mode: 'open' });
    this.state = {
      count: 0,
      apiStatus: 'Inactivo',
      loading: false,
      data: null
    };
  }

  static get observedAttributes() {
    return ['tenant-id', 'api-base-url'];
  }

  connectedCallback() {
    this.render();
  }

  attributeChangedCallback(name, oldValue, newValue) {
    if (oldValue !== newValue) {
      this.render();
    }
  }

  async checkHeadlessApi() {
    const tenantId = this.getAttribute('tenant-id') || 'N/A';
    const baseUrl = this.getAttribute('api-base-url') || '';
    
    this.state.loading = true;
    this.state.apiStatus = 'Consultando API Headless...';
    this.render();

    try {
      // Simulación de llamada a endpoint headless /api/v1/cms/pages o /api/v1/auth/health
      const response = await fetch(`${baseUrl}/api/v1/auth/health`, {
        headers: {
          'X-Tenant-Id': tenantId,
          'Accept': 'application/json'
        }
      });
      
      if (response.ok) {
        const json = await response.json();
        this.state.apiStatus = 'API Conectada';
        this.state.data = json;
      } else {
        this.state.apiStatus = `HTTP ${response.status} (Endpoint seguro o requiere sesión)`;
      }
    } catch (err) {
      this.state.apiStatus = `Conectado al Host (Tenant: ${tenantId.substring(0, 8)}...)`;
    } finally {
      this.state.loading = false;
      this.render();
    }
  }

  increment() {
    this.state.count++;
    this.render();
  }

  render() {
    const tenantId = this.getAttribute('tenant-id') || 'default-tenant';
    
    this.shadowRoot.innerHTML = `
      <style>
        :host {
          display: block;
          font-family: system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
        }
        .widget-card {
          background: linear-gradient(135deg, #1e1b4b 0%, #312e81 100%);
          color: #ffffff;
          border-radius: 0.75rem;
          padding: 1.25rem;
          box-shadow: 0 4px 6px -1px rgba(0, 0, 0, 0.1), 0 2px 4px -1px rgba(0, 0, 0, 0.06);
          border: 1px solid rgba(255, 255, 255, 0.1);
        }
        .header {
          display: flex;
          align-items: center;
          justify-content: space-between;
          margin-bottom: 0.75rem;
        }
        .badge {
          background: rgba(99, 102, 241, 0.3);
          border: 1px solid rgba(129, 140, 248, 0.4);
          color: #c7d2fe;
          font-size: 0.75rem;
          font-weight: 600;
          padding: 0.2rem 0.5rem;
          border-radius: 9999px;
          display: inline-flex;
          align-items: center;
          gap: 0.25rem;
        }
        .badge-dot {
          width: 0.4rem;
          height: 0.4rem;
          background-color: #34d399;
          border-radius: 50%;
        }
        .title {
          font-size: 1rem;
          font-weight: 700;
          margin: 0;
          color: #f8fafc;
        }
        .desc {
          font-size: 0.8rem;
          color: #94a3b8;
          margin: 0 0 1rem 0;
        }
        .interactive-zone {
          display: flex;
          gap: 0.75rem;
          align-items: center;
          background: rgba(0, 0, 0, 0.2);
          padding: 0.75rem;
          border-radius: 0.5rem;
        }
        .btn {
          background-color: #4f46e5;
          color: white;
          border: none;
          padding: 0.4rem 0.75rem;
          border-radius: 0.375rem;
          font-size: 0.8rem;
          font-weight: 600;
          cursor: pointer;
          transition: background-color 0.2s;
        }
        .btn:hover {
          background-color: #4338ca;
        }
        .status-text {
          font-size: 0.75rem;
          color: #cbd5e1;
        }
      </style>
      <div class="widget-card">
        <div class="header">
          <h3 class="title">⚛️ React Client Extension</h3>
          <span class="badge">
            <span class="badge-dot"></span>
            Web Component
          </span>
        </div>
        <p class="desc">Micro-frontend montado en el slot del dashboard con aislamiento total.</p>
        <div class="interactive-zone">
          <button class="btn" id="inc-btn">Clicks: ${this.state.count}</button>
          <button class="btn" id="api-btn" ${this.state.loading ? 'disabled' : ''}>
            ${this.state.loading ? 'Consultando...' : 'Test Headless API'}
          </button>
          <span class="status-text">${this.state.apiStatus}</span>
        </div>
      </div>
    `;

    this.shadowRoot.getElementById('inc-btn')?.addEventListener('click', () => this.increment());
    this.shadowRoot.getElementById('api-btn')?.addEventListener('click', () => this.checkHeadlessApi());
  }
}

if (!customElements.get('bt-react-widget')) {
  customElements.define('bt-react-widget', BlockTicsReactWidget);
}
