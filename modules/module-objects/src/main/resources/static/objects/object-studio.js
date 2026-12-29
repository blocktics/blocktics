/**
 * BlockTics Object Studio (FlowDeck-style) para definir Objetos Dinámicos y sus tablas físicas.
 */
window.objectStudio = function () {
    const FIELD_TYPES = [
        { type: 'text',       label: 'Texto corto',       badge: 'Aa',  pg: 'VARCHAR(500)', desc: 'Línea simple de texto',            color: 'bg-blue-50 text-blue-700 border-blue-200' },
        { type: 'email',      label: 'Correo electrónico',badge: '@',   pg: 'VARCHAR(500)', desc: 'Dirección de correo validada',     color: 'bg-cyan-50 text-cyan-700 border-cyan-200' },
        { type: 'phone',      label: 'Teléfono',          badge: '☎',   pg: 'VARCHAR(500)', desc: 'Número telefónico o celular',      color: 'bg-lime-50 text-lime-700 border-lime-200' },
        { type: 'textarea',   label: 'Área de texto',     badge: '¶',   pg: 'TEXT',         desc: 'Párrafo multilínea sin formato',   color: 'bg-sky-50 text-sky-700 border-sky-200' },
        { type: 'richtext',   label: 'HTML / Enriquecido',badge: '</>', pg: 'TEXT',         desc: 'Contenido HTML formateado',        color: 'bg-violet-50 text-violet-700 border-violet-200' },
        { type: 'number',     label: 'Número',            badge: '#',   pg: 'NUMERIC(19,4)',desc: 'Valor numérico entero o decimal',  color: 'bg-amber-50 text-amber-700 border-amber-200' },
        { type: 'date',       label: 'Fecha',             badge: '📅',  pg: 'DATE',         desc: 'Selector de fecha (YYYY-MM-DD)',   color: 'bg-teal-50 text-teal-700 border-teal-200' },
        { type: 'boolean',    label: 'Booleano (Sí/No)',  badge: '✓/✗', pg: 'BOOLEAN',      desc: 'Interruptor verdadero / falso',    color: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
        { type: 'select',     label: 'Selección',         badge: '▾',   pg: 'VARCHAR(500)', desc: 'Lista desplegable de opciones',    color: 'bg-pink-50 text-pink-700 border-pink-200' },
        { type: 'image',      label: 'Imagen (URL)',      badge: '🖼',  pg: 'VARCHAR(1000)',desc: 'URL de imagen con vista previa',   color: 'bg-orange-50 text-orange-700 border-orange-200' },
        { type: 'file',       label: 'Archivo / Adjunto', badge: '📎',  pg: 'VARCHAR(1000)',desc: 'Documento o archivo adjunto',      color: 'bg-yellow-50 text-yellow-700 border-yellow-200' },
        { type: 'repeatable', label: 'Grupo repetible',   badge: '[ ]', pg: 'JSONB',        desc: 'Lista JSONB de elementos',         color: 'bg-indigo-50 text-indigo-700 border-indigo-200' }
    ];

    function slugifyCol(text) {
        if (!text) return 'campo';
        let clean = text
            .normalize('NFD').replace(/[\u0300-\u036f]/g, '')
            .toLowerCase()
            .replace(/[^a-z0-9]+/g, '_')
            .replace(/^_+|_+$/g, '');
        if (!clean || /^[0-9]/.test(clean)) clean = 'campo_' + clean;
        return clean.slice(0, 48);
    }

    function uniqueName(base, list) {
        const existing = new Set((list || []).map(f => f.name));
        if (!existing.has(base)) return base;
        let idx = 2;
        while (existing.has(base + '_' + idx)) idx++;
        return base + '_' + idx;
    }

    function hydrateFields(raw) {
        if (!Array.isArray(raw)) return [];
        return raw.map(f => ({
            _uid: 'f_' + Math.random().toString(36).slice(2, 10),
            name: f.name || '',
            label: f.label || '',
            type: f.type || 'text',
            required: Boolean(f.required),
            placeholder: f.placeholder || '',
            helpText: f.helpText || '',
            options: Array.isArray(f.options) ? f.options.map(String) : []
        }));
    }

    function cleanForJson(list) {
        return (list || []).map(f => {
            const out = {
                name: (f.name || '').trim().toLowerCase(),
                label: (f.label || '').trim(),
                type: f.type,
                required: Boolean(f.required)
            };
            if (f.placeholder && f.placeholder.trim()) out.placeholder = f.placeholder.trim();
            if (f.helpText && f.helpText.trim()) out.helpText = f.helpText.trim();
            if (f.type === 'select') out.options = (f.options || []).map(s => s.trim()).filter(Boolean);
            return out;
        });
    }

    return {
        fieldTypes: FIELD_TYPES,
        fields: [],
        selectedIndex: null,
        activeTab: 'visual',   // visual | relations | json
        rightPanel: 'palette', // palette | field | settings
        rawJsonText: '[]',
        jsonError: '',
        dragPayload: null,
        isCanvasOver: false,
        optionsText: '',

        init() {
            const el = document.getElementById('initial-object-fields-json');
            if (el && el.value) {
                try {
                    this.fields = hydrateFields(JSON.parse(el.value));
                } catch (e) {
                    this.fields = [];
                }
            }
            if (window.location.hash === '#relaciones') {
                this.activeTab = 'relations';
            }
            this.syncJson();
        },

        typeMeta(type) {
            return FIELD_TYPES.find(t => t.type === type) || FIELD_TYPES[0];
        },

        get selectedField() {
            if (this.selectedIndex === null) return null;
            return this.fields[this.selectedIndex] || null;
        },

        selectField(idx) {
            this.selectedIndex = idx;
            const f = this.selectedField;
            this.optionsText = f && Array.isArray(f.options) ? f.options.join('\n') : '';
            this.rightPanel = 'field';
        },

        showPalette() {
            this.selectedIndex = null;
            this.rightPanel = 'palette';
        },

        openSettings() {
            this.selectedIndex = null;
            this.rightPanel = 'settings';
        },

        addField(type, insertIdx = null) {
            const meta = this.typeMeta(type);
            const f = {
                _uid: 'f_' + Math.random().toString(36).slice(2, 10),
                name: uniqueName(slugifyCol(meta.label), this.fields),
                label: meta.label,
                type: meta.type,
                required: false,
                placeholder: '',
                helpText: '',
                options: meta.type === 'select' ? ['Opción 1', 'Opción 2'] : []
            };
            if (insertIdx !== null && insertIdx >= 0 && insertIdx <= this.fields.length) {
                this.fields.splice(insertIdx, 0, f);
                this.selectField(insertIdx);
            } else {
                this.fields.push(f);
                this.selectField(this.fields.length - 1);
            }
            this.syncJson();
        },

        removeField(idx) {
            this.fields.splice(idx, 1);
            this.selectedIndex = null;
            this.rightPanel = 'palette';
            this.syncJson();
        },

        moveField(idx, delta) {
            const target = idx + delta;
            if (target < 0 || target >= this.fields.length) return;
            const [moved] = this.fields.splice(idx, 1);
            this.fields.splice(target, 0, moved);
            this.selectField(target);
            this.syncJson();
        },

        onPaletteDragStart(event, type) {
            this.dragPayload = { source: 'palette', type };
            event.dataTransfer.effectAllowed = 'copy';
        },

        onFieldDragStart(event, idx) {
            this.dragPayload = { source: 'canvas', idx };
            event.dataTransfer.effectAllowed = 'move';
        },

        onCanvasDrop(event, targetIdx = null) {
            event.preventDefault();
            this.isCanvasOver = false;
            if (!this.dragPayload) return;
            if (this.dragPayload.source === 'palette') {
                this.addField(this.dragPayload.type, targetIdx);
            } else if (this.dragPayload.source === 'canvas' && targetIdx !== null) {
                const from = this.dragPayload.idx;
                if (from !== targetIdx) {
                    const [moved] = this.fields.splice(from, 1);
                    this.fields.splice(targetIdx, 0, moved);
                    this.selectField(targetIdx);
                    this.syncJson();
                }
            }
            this.dragPayload = null;
        },

        onLabelInput() {
            const f = this.selectedField;
            if (!f) return;
            if (!f._customName) {
                const others = this.fields.filter((_, i) => i !== this.selectedIndex);
                f.name = uniqueName(slugifyCol(f.label), others);
            }
            this.syncJson();
        },

        onNameInput() {
            const f = this.selectedField;
            if (f) f._customName = true;
            this.syncJson();
        },

        onOptionsInput() {
            const f = this.selectedField;
            if (!f) return;
            f.options = this.optionsText.split('\n').map(s => s.trim()).filter(Boolean);
            this.syncJson();
        },

        syncJson() {
            this.rawJsonText = JSON.stringify(cleanForJson(this.fields), null, 2);
            this.jsonError = '';
        },

        applyRawJson() {
            try {
                const parsed = JSON.parse(this.rawJsonText);
                if (!Array.isArray(parsed)) {
                    this.jsonError = 'El JSON debe ser un arreglo de campos ([ ... ]).';
                    return;
                }
                this.fields = hydrateFields(parsed);
                this.selectedIndex = null;
                this.rightPanel = 'palette';
                this.syncJson();
                this.activeTab = 'visual';
            } catch (e) {
                this.jsonError = 'JSON inválido: ' + e.message;
            }
        },

        beforeSubmit(event) {
            this.syncJson();
            if (this.fields.length === 0) {
                event.preventDefault();
                alert('Agrega al menos un campo al objeto antes de guardar.');
                return false;
            }
            return true;
        }
    };
};
