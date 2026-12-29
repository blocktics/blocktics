/**
 * Editor interactivo de Plantillas de Contenido Web (Alpine.js).
 * Carga dinámicamente las variables de la estructura seleccionada, permite insertarlas
 * con un clic, generar una plantilla base y previsualizar con datos de ejemplo.
 */
window.contentTemplateEditor = function (initialStructureId) {
    return {
        structureId: initialStructureId || '',
        structureName: '',
        fields: [],
        starterTemplate: '',
        loadingSchema: false,
        previewHtml: '',
        showPreview: false,
        previewLoading: false,
        previewError: '',

        init() {
            if (this.structureId) {
                this.loadStructureSchema(this.structureId);
            }
        },

        async loadStructureSchema(id) {
            if (!id) {
                this.fields = [];
                this.structureName = '';
                this.starterTemplate = '';
                return;
            }
            this.loadingSchema = true;
            try {
                const res = await fetch('/admin/cms/structures/' + encodeURIComponent(id) + '/schema', {
                    headers: { 'Accept': 'application/json' }
                });
                if (res.ok) {
                    const data = await res.json();
                    this.structureName = data.name || '';
                    this.fields = Array.isArray(data.fields) ? data.fields : [];
                    this.starterTemplate = data.starterTemplate || '';
                }
            } catch (e) {
                console.error('Error cargando esquema de estructura:', e);
            } finally {
                this.loadingSchema = false;
            }
        },

        snippetForField(field) {
            if (!field || !field.name) return '';
            if (field.type === 'richtext') return '{{{' + field.name + '}}}';
            if (field.type === 'boolean') return '{{#if ' + field.name + '}}\n  ...\n{{/if}}';
            if (field.type === 'image') return '<img src="{{' + field.name + '}}" alt="' + (field.label || '') + '" class="w-full rounded-xl">';
            if (field.type === 'repeatable') {
                const subLines = (field.fields || []).map(sf =>
                    sf.type === 'richtext' ? '  {{{' + sf.name + '}}}' : '  {{' + sf.name + '}}'
                ).join('\n');
                return '{{#each ' + field.name + '}}\n' + (subLines || '  {{this}}') + '\n{{/each}}';
            }
            return '{{' + field.name + '}}';
        },

        insertSnippet(snippet) {
            const textarea = document.getElementById('templateBody');
            if (!textarea) return;
            const start = textarea.selectionStart || 0;
            const end = textarea.selectionEnd || 0;
            const before = textarea.value.substring(0, start);
            const after = textarea.value.substring(end);
            textarea.value = before + snippet + after;
            textarea.selectionStart = textarea.selectionEnd = start + snippet.length;
            textarea.focus();
        },

        applyStarterTemplate() {
            const textarea = document.getElementById('templateBody');
            if (!textarea || !this.starterTemplate) return;
            if (textarea.value.trim() && !confirm('¿Reemplazar el contenido actual del editor por la plantilla base generada desde la estructura?')) {
                return;
            }
            textarea.value = this.starterTemplate;
            textarea.focus();
        },

        async runPreview() {
            const textarea = document.getElementById('templateBody');
            if (!textarea || !this.structureId) return;
            this.previewLoading = true;
            this.previewError = '';
            this.showPreview = true;
            try {
                const csrfInput = document.querySelector('input[name="_csrf"]');
                const headers = { 'Content-Type': 'application/json', 'Accept': 'application/json' };
                if (csrfInput) headers['X-CSRF-TOKEN'] = csrfInput.value;

                const res = await fetch('/admin/cms/content-templates/preview', {
                    method: 'POST',
                    headers,
                    body: JSON.stringify({
                        structureId: this.structureId,
                        templateBody: textarea.value
                    })
                });
                const data = await res.json();
                if (res.ok) {
                    this.previewHtml = data.html || '';
                } else {
                    this.previewError = data.error || 'No se pudo generar la vista previa.';
                }
            } catch (e) {
                this.previewError = 'Error de conexión al generar la vista previa.';
            } finally {
                this.previewLoading = false;
            }
        }
    };
};
