/**
 * Formulario dinámico de Contenido Web basado en la Estructura JSON seleccionada (Alpine.js).
 * Carga los campos de la estructura y filtra las Plantillas de visualización asociadas (1:N).
 */
window.contentDynamicForm = function (initialStructureId, initialTemplateId, isEdit) {
    return {
        structureId: initialStructureId || '',
        templateId: initialTemplateId || '',
        isEdit: Boolean(isEdit),
        fields: [],
        templates: [],
        values: {},
        loading: false,
        schemaError: '',

        init() {
            const dataEl = document.getElementById('initial-content-data-json');
            if (dataEl && dataEl.value) {
                try {
                    const parsed = JSON.parse(dataEl.value);
                    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
                        this.values = parsed;
                    }
                } catch (e) {
                    this.values = {};
                }
            }
            if (this.structureId) {
                this.loadStructure(this.structureId, true);
            }
        },

        async loadStructure(id, preserveTemplate) {
            this.schemaError = '';
            if (!id) {
                this.fields = [];
                this.templates = [];
                if (!preserveTemplate) this.templateId = '';
                return;
            }
            this.loading = true;
            try {
                const siteSelect = document.getElementById('siteId');
                const siteParam = siteSelect && siteSelect.value ? '?siteId=' + encodeURIComponent(siteSelect.value) : '';
                const res = await fetch('/admin/cms/structures/' + encodeURIComponent(id) + '/schema' + siteParam, {
                    headers: { 'Accept': 'application/json' }
                });
                if (!res.ok) {
                    this.schemaError = 'No se pudo cargar el esquema de la estructura seleccionada.';
                    return;
                }
                const schema = await res.json();
                this.fields = Array.isArray(schema.fields) ? schema.fields : [];
                this.templates = Array.isArray(schema.templates) ? schema.templates : [];

                // Inicializar valores por defecto si faltan
                this.hydrateDefaults(this.fields, this.values);

                // Seleccionar plantilla por defecto si no hay una válida seleccionada
                const validCurrent = this.templates.some(t => t.id === this.templateId);
                if (!preserveTemplate || !validCurrent) {
                    const def = this.templates.find(t => t.isDefault) || this.templates[0];
                    this.templateId = def ? def.id : '';
                }
            } catch (e) {
                this.schemaError = 'Error cargando estructura: ' + e.message;
            } finally {
                this.loading = false;
            }
        },

        hydrateDefaults(fieldDefs, targetObj) {
            for (const f of fieldDefs) {
                if (f.type === 'repeatable') {
                    if (!Array.isArray(targetObj[f.name])) {
                        targetObj[f.name] = [];
                    }
                } else if (f.type === 'boolean') {
                    if (typeof targetObj[f.name] !== 'boolean') {
                        targetObj[f.name] = targetObj[f.name] === true || targetObj[f.name] === 'true';
                    }
                } else if (targetObj[f.name] === undefined || targetObj[f.name] === null) {
                    targetObj[f.name] = f.defaultValue != null ? f.defaultValue : '';
                }
            }
        },

        addRepeatableItem(field) {
            if (!Array.isArray(this.values[field.name])) {
                this.values[field.name] = [];
            }
            const item = {};
            this.hydrateDefaults(field.fields || [], item);
            this.values[field.name].push(item);
        },

        removeRepeatableItem(fieldName, idx) {
            if (Array.isArray(this.values[fieldName])) {
                this.values[fieldName].splice(idx, 1);
            }
        },

        get serializedData() {
            return JSON.stringify(this.values || {});
        },

        beforeSubmit(event) {
            if (!this.structureId) {
                event.preventDefault();
                alert('Todo contenido debe tener una Estructura seleccionada.');
                return false;
            }
            if (!this.templateId) {
                event.preventDefault();
                alert('Todo contenido debe tener una Plantilla de visualización asociada.');
                return false;
            }
            return true;
        }
    };
};
