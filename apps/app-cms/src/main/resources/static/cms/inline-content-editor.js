/**
 * Elegir, crear y editar contenidos desde el modo edición de la página (RULE-CONTENT-009).
 *
 * La página abre este editor con los eventos bt-content-pick, bt-content-create, bt-content-edit y bt-content-draw ({card, id}) y recibe
 * bt-content-ready ({card, content}) con el contenido ya dibujado. Los campos reutilizan contentDynamicForm.
 */
window.inlineContentEditor = function (options) {
    const base = '/admin/cms/sites/' + encodeURIComponent(options.siteId) + '/inline-contents';
    const form = window.contentDynamicForm('', '', false);
    // Cada apertura invalida las respuestas pendientes de la anterior
    let request = 0;
    let card = null;

    async function call(path, body) {
        const headers = { 'Accept': 'application/json' };
        const init = { headers };
        if (body) {
            const token = document.querySelector('meta[name="_csrf"]');
            const header = document.querySelector('meta[name="_csrf_header"]');
            if (token && header) headers[header.content] = token.content;
            headers['Content-Type'] = 'application/json';
            init.method = 'POST';
            init.body = JSON.stringify(body);
        }
        let res;
        try {
            res = await fetch(base + path, init);
        } catch (e) {
            throw new Error('No hay conexión con el servidor. Tus cambios siguen aquí: inténtalo de nuevo.');
        }
        // Sin segundo factor, el panel redirige a los administradores a configurarlo (RULE-AUTH-003)
        if (res.redirected && new URL(res.url).pathname.endsWith('/admin/mfa')) {
            throw new Error('Tu cuenta necesita el segundo factor para editar. Actívalo en otra pestaña, en «Seguridad (MFA)» del panel, e inténtalo de nuevo.');
        }
        const isJson = (res.headers.get('content-type') || '').includes('application/json');
        if (res.redirected || !isJson) throw new Error('Tu sesión terminó o no tienes acceso. Inicia sesión en otra pestaña e inténtalo de nuevo.');
        const data = await res.json();
        if (!res.ok) throw new Error(data.message || 'No se pudo completar la acción.');
        return data;
    }

    const view = name => '?' + name + '=' + encodeURIComponent(options.locale || '');

    return {
        // Del formulario del panel: valores por defecto y grupos repetibles
        hydrateDefaults: form.hydrateDefaults,
        addRepeatableItem(field) { form.addRepeatableItem.call(this, field); this.dirty = true; },
        removeRepeatableItem(name, index) { form.removeRepeatableItem.call(this, name, index); this.dirty = true; },

        canWrite: options.canWrite === 'true',
        loading: false,
        saving: false,
        error: '',

        // Listado
        picking: false,
        items: [],
        query: '',
        structureFilter: '',
        currentId: '',

        // Editor
        editing: false,
        dirty: false,
        id: '',
        status: '',
        global: false,
        canPublish: false,
        version: '',
        locale: '',
        languages: [],
        pages: [],
        structures: [],
        structure: null,
        structureId: '',
        templateId: '',
        fields: [],
        values: {},
        title: '',
        excerpt: '',
        category: '',

        get card() { return card; },
        get publishable() { return this.canPublish && this.status !== 'PUBLISHED'; },
        get structureNames() { return [...new Set(this.items.map(i => i.structure).filter(Boolean))].sort((a, b) => a.localeCompare(b)); },
        get visibleItems() {
            const plain = text => (text || '').normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
            const q = plain(this.query.trim());
            return this.items.filter(i => (!this.structureFilter || i.structure === this.structureFilter)
                && (!q || plain([i.title, i.excerpt, i.category].join(' ')).includes(q)));
        },

        statusLabel(status) {
            return { DRAFT: 'Borrador', REVIEW: 'En revisión', APPROVED: 'Aprobado', REJECTED: 'Rechazado', ARCHIVED: 'Archivado' }[status] || status;
        },

        /** Ejecuta una carga; si mientras tanto se abrió otra cosa, descarta el resultado. */
        async load(action) {
            const mine = ++request;
            this.loading = true;
            this.error = '';
            try {
                const result = await action();
                return mine === request ? result : null;
            } catch (e) {
                if (mine === request) this.error = e.message;
                return null;
            } finally {
                if (mine === request) this.loading = false;
            }
        },

        async openPicker(target) {
            if (!this.discard()) return;
            this.editing = false;
            card = target;
            this.currentId = target.getAttribute('data-id') || '';
            this.query = '';
            this.structureFilter = '';
            this.items = [];
            this.picking = true;
            this.$nextTick(() => this.$refs.search.focus());
            this.items = await this.load(() => call('')) || [];
        },

        async pick(item) {
            const content = await this.load(() => call('/' + item.id + '/card' + view('locale')));
            if (!content) return;
            this.picking = false;
            this.ready(content, 'Contenido elegido. Pulsa «Guardar Distribución» para conservarlo en la página.');
        },

        /** Dibuja un contenido recién arrastrado desde el cajón; si falla, queda la tarjeta de resumen. */
        async draw(target, id) {
            try {
                const content = await call('/' + id + '/card' + view('locale'));
                window.dispatchEvent(new CustomEvent('bt-content-ready', { detail: { card: target, content } }));
            } catch (e) {
                console.warn('No se pudo dibujar el contenido:', e.message);
            }
        },

        ready(content, message) {
            window.dispatchEvent(new CustomEvent('bt-content-ready', { detail: { card, content, message } }));
        },

        reset(target) {
            card = target;
            this.picking = false;
            this.editing = true;
            this.dirty = false;
            this.saving = false;
            this.error = '';
            Object.assign(this, {
                id: '', status: '', global: false, canPublish: false, version: '', locale: '', languages: [], pages: [],
                structure: null, structureId: '', templateId: '', fields: [], values: {}, title: '', excerpt: '', category: ''
            });
        },

        async openCreate(target) {
            if (!this.discard()) return;
            this.reset(target);
            this.canPublish = options.canPublish === 'true';
            this.structures = await this.load(() => call('/structures')) || [];
        },

        chooseStructure() {
            const chosen = this.structures.find(s => s.id === this.structureId) || null;
            const template = chosen && (chosen.templates.find(t => t.isDefault) || chosen.templates[0]);
            this.show(chosen, template ? template.id : '', {});
        },

        async openEdit(target, id) {
            if (this.editing && this.id === id) return;
            if (!this.discard()) return;
            this.reset(target);
            this.id = id;
            // Se edita el idioma en que se está viendo la página
            await this.openLanguage(options.locale || '');
        },

        async openLanguage(locale) {
            const id = this.id;
            const detail = await this.load(() => call('/' + id + '?locale=' + encodeURIComponent(locale)));
            if (!detail) return false;
            Object.assign(this, {
                status: detail.status, global: detail.global, canPublish: detail.canPublish, version: detail.version,
                locale: detail.locale, languages: detail.languages, pages: detail.pages,
                title: detail.title || '', excerpt: detail.excerpt || '', category: detail.category || ''
            });
            this.show(detail.structure, detail.templateId, detail.data);
            this.dirty = false;
            return true;
        },

        async changeLanguage(select) {
            if (!this.discard() || !await this.openLanguage(select.value)) select.value = this.locale;
        },

        /** Muestra los campos de la estructura; los valores van primero para que cada campo nazca con el suyo. */
        show(structure, templateId, data) {
            const fields = structure ? structure.fields : [];
            const values = JSON.parse(JSON.stringify(data || {}));
            this.fields = [];
            this.hydrateDefaults(fields, values);
            fields.filter(f => f.type === 'repeatable').forEach(f => values[f.name].forEach(item => this.hydrateDefaults(f.fields || [], item)));
            this.values = values;
            this.structure = structure;
            this.structureId = structure ? structure.id : '';
            const templates = structure ? structure.templates : [];
            const valid = templates.find(t => t.id === templateId) || templates.find(t => t.isDefault) || templates[0];
            this.templateId = valid ? valid.id : (templateId || '');
            this.fields = fields;
        },

        async save(publish) {
            if (this.saving) return;
            this.saving = true;
            this.error = '';
            const mine = request;
            const body = {
                title: this.title, excerpt: this.excerpt, category: this.category, structureId: this.structureId,
                templateId: this.templateId || null, data: this.values, locale: this.locale, version: this.version, publish: Boolean(publish)
            };
            const created = !this.id;
            try {
                const content = await call((created ? '' : '/' + this.id) + view('viewLocale'), body);
                this.ready(content, created
                    ? 'Contenido creado. Pulsa «Guardar Distribución» para conservarlo en la página.'
                    : (publish ? 'Contenido publicado.' : 'Contenido guardado.'));
                if (mine !== request) return;
                this.dirty = false;
                this.editing = false;
            } catch (e) {
                if (mine === request) this.error = e.message;
            } finally {
                this.saving = false;
            }
        },

        /** Verdadero si no hay cambios sin guardar o si se acepta perderlos. */
        discard() {
            if (this.saving) return false;
            if (this.editing && this.dirty && !window.confirm('Hay cambios sin guardar en el contenido. ¿Descartarlos?')) return false;
            this.dirty = false;
            return true;
        },

        closeEditor() {
            if (!this.discard()) return;
            request++;
            this.loading = false;
            this.editing = false;
        },

        closeWithEscape() {
            // La biblioteca de medios se cierra con la misma tecla
            if (document.querySelector('[aria-label="Biblioteca de medios"]:not(.hidden)')) return;
            if (this.picking) this.picking = false;
            else if (this.editing) this.closeEditor();
        }
    };
};
