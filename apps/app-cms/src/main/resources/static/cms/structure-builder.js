/**
 * Constructor visual Drag & Drop de Estructuras de Contenido Web (estilo FlowDeck Studio).
 * Componente Alpine.js para /admin/cms/structures/new y /edit.
 */
window.structureBuilder = function () {
    const FIELD_TYPES = [
        { type: 'text',       label: 'Texto corto',       badge: 'Aa',  desc: 'Línea simple de texto',            color: 'bg-blue-50 text-blue-700 border-blue-200' },
        { type: 'email',      label: 'Correo electrónico',badge: '@',   desc: 'Dirección de correo validada',     color: 'bg-cyan-50 text-cyan-700 border-cyan-200' },
        { type: 'phone',      label: 'Teléfono',          badge: '☎',   desc: 'Número telefónico o celular',      color: 'bg-lime-50 text-lime-700 border-lime-200' },
        { type: 'textarea',   label: 'Área de texto',     badge: '¶',   desc: 'Párrafo multilínea sin formato',   color: 'bg-sky-50 text-sky-700 border-sky-200' },
        { type: 'richtext',   label: 'HTML / Enriquecido',badge: '</>', desc: 'Contenido HTML formateado',        color: 'bg-violet-50 text-violet-700 border-violet-200' },
        { type: 'number',     label: 'Número',            badge: '#',   desc: 'Valor numérico entero o decimal',  color: 'bg-amber-50 text-amber-700 border-amber-200' },
        { type: 'date',       label: 'Fecha',             badge: '📅',  desc: 'Selector de fecha (YYYY-MM-DD)',   color: 'bg-teal-50 text-teal-700 border-teal-200' },
        { type: 'boolean',    label: 'Booleano (Sí/No)',  badge: '✓/✗', desc: 'Interruptor verdadero / falso',    color: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
        { type: 'select',     label: 'Selección',         badge: '▾',   desc: 'Lista desplegable de opciones',    color: 'bg-pink-50 text-pink-700 border-pink-200' },
        { type: 'image',      label: 'Imagen (URL)',      badge: '🖼',  desc: 'URL de imagen con vista previa',   color: 'bg-orange-50 text-orange-700 border-orange-200' },
        { type: 'file',       label: 'Archivo / Adjunto', badge: '📎',  desc: 'Documento o archivo adjunto',      color: 'bg-yellow-50 text-yellow-700 border-yellow-200' },
        { type: 'repeatable', label: 'Grupo repetible',   badge: '[ ]', desc: 'Lista de elementos con subcampos', color: 'bg-indigo-50 text-indigo-700 border-indigo-200' }
    ];

    function slugifyFieldName(text) {
        if (!text) return 'campo';
        let clean = text
            .normalize('NFD').replace(/[\u0300-\u036f]/g, '')
            .toLowerCase()
            .replace(/[^a-z0-9]+/g, '_')
            .replace(/^_+|_+$/g, '');
        if (!clean || /^[0-9]/.test(clean)) clean = 'campo_' + clean;
        return clean.slice(0, 50);
    }

    function uniqueName(base, list) {
        const existing = new Set((list || []).map(f => f.name));
        if (!existing.has(base)) return base;
        let idx = 2;
        while (existing.has(base + '_' + idx)) idx++;
        return base + '_' + idx;
    }

    function createFieldOfType(type, existingList) {
        const meta = FIELD_TYPES.find(t => t.type === type) || FIELD_TYPES[0];
        const baseName = slugifyFieldName(meta.label);
        return {
            _uid: 'f_' + Math.random().toString(36).slice(2, 10),
            name: uniqueName(baseName, existingList),
            label: meta.label,
            type: meta.type,
            required: false,
            placeholder: '',
            helpText: '',
            defaultValue: '',
            options: meta.type === 'select' ? ['Opción 1', 'Opción 2'] : [],
            fields: meta.type === 'repeatable' ? [
                {
                    _uid: 'f_' + Math.random().toString(36).slice(2, 10),
                    name: 'titulo',
                    label: 'Título',
                    type: 'text',
                    required: true,
                    placeholder: '',
                    helpText: '',
                    defaultValue: '',
                    options: [],
                    fields: []
                }
            ] : []
        };
    }

    function hydrateFields(rawList) {
        if (!Array.isArray(rawList)) return [];
        return rawList.map(f => ({
            _uid: 'f_' + Math.random().toString(36).slice(2, 10),
            name: f.name || '',
            label: f.label || '',
            type: f.type || 'text',
            required: Boolean(f.required),
            placeholder: f.placeholder || '',
            helpText: f.helpText || '',
            defaultValue: f.defaultValue != null ? String(f.defaultValue) : '',
            options: Array.isArray(f.options) ? f.options.map(String) : [],
            fields: Array.isArray(f.fields) ? hydrateFields(f.fields) : []
        }));
    }

    function cleanForJson(list) {
        return (list || []).map(f => {
            const out = {
                name: (f.name || '').trim(),
                label: (f.label || '').trim(),
                type: f.type,
                required: Boolean(f.required)
            };
            if (f.placeholder && f.placeholder.trim()) out.placeholder = f.placeholder.trim();
            if (f.helpText && f.helpText.trim()) out.helpText = f.helpText.trim();
            if (f.defaultValue !== '' && f.defaultValue != null) out.defaultValue = f.defaultValue;
            if (f.type === 'select') {
                out.options = (f.options || []).map(s => s.trim()).filter(Boolean);
            }
            if (f.type === 'repeatable') {
                out.fields = cleanForJson(f.fields || []);
            }
            return out;
        });
    }

    return {
        fieldTypes: FIELD_TYPES,
        fields: [],
        selectedPath: null,
        activeTab: 'visual',   // visual | json
        rightPanel: 'palette', // palette | field | settings
        rawJsonText: '[]',
        jsonError: '',
        dragPayload: null,
        isCanvasOver: false,
        overGroupIndex: null,
        optionsText: '',

        init() {
            const initialEl = document.getElementById('initial-fields-json');
            if (initialEl && initialEl.value) {
                try {
                    const parsed = JSON.parse(initialEl.value);
                    this.fields = hydrateFields(parsed);
                } catch (e) {
                    this.fields = [];
                }
            }
            this.syncJson();
            this.rightPanel = 'palette';
        },

        typeMeta(type) {
            return FIELD_TYPES.find(t => t.type === type) || FIELD_TYPES[0];
        },

        get selectedField() {
            if (!this.selectedPath) return null;
            if (this.selectedPath.parentIndex === null) {
                return this.fields[this.selectedPath.index] || null;
            }
            const group = this.fields[this.selectedPath.parentIndex];
            if (!group || !Array.isArray(group.fields)) return null;
            return group.fields[this.selectedPath.index] || null;
        },

        get isSelectedNested() {
            return this.selectedPath !== null && this.selectedPath.parentIndex !== null;
        },

        selectField(index, parentIndex = null) {
            this.selectedPath = { parentIndex, index };
            const f = this.selectedField;
            this.optionsText = f && Array.isArray(f.options) ? f.options.join('\n') : '';
            this.rightPanel = 'field';
        },

        showPalette() {
            this.selectedPath = null;
            this.rightPanel = 'palette';
        },

        openSettings() {
            this.selectedPath = null;
            this.rightPanel = 'settings';
        },

        isSelected(index, parentIndex = null) {
            return this.rightPanel === 'field'
                && this.selectedPath !== null
                && this.selectedPath.parentIndex === parentIndex
                && this.selectedPath.index === index;
        },

        addField(type, parentIndex = null) {
            if (parentIndex !== null) {
                if (type === 'repeatable') {
                    alert('No se pueden anidar grupos repetibles dentro de otro grupo repetible.');
                    return;
                }
                const group = this.fields[parentIndex];
                if (!group) return;
                if (!Array.isArray(group.fields)) group.fields = [];
                const field = createFieldOfType(type, group.fields);
                group.fields.push(field);
                this.selectField(group.fields.length - 1, parentIndex);
            } else {
                const field = createFieldOfType(type, this.fields);
                this.fields.push(field);
                this.selectField(this.fields.length - 1, null);
            }
            this.syncJson();
        },

        removeField(index, parentIndex = null) {
            if (parentIndex !== null) {
                const group = this.fields[parentIndex];
                if (group && Array.isArray(group.fields)) {
                    group.fields.splice(index, 1);
                }
            } else {
                this.fields.splice(index, 1);
            }
            this.selectedPath = null;
            this.rightPanel = 'palette';
            this.syncJson();
        },

        moveField(index, delta, parentIndex = null) {
            const list = parentIndex !== null ? this.fields[parentIndex]?.fields : this.fields;
            if (!list) return;
            const target = index + delta;
            if (target < 0 || target >= list.length) return;
            const [moved] = list.splice(index, 1);
            list.splice(target, 0, moved);
            this.selectField(target, parentIndex);
            this.syncJson();
        },

        // ── Drag & Drop Handlers ────────────────────────────────────────────
        onPaletteDragStart(event, type) {
            this.dragPayload = { source: 'palette', type };
            event.dataTransfer.effectAllowed = 'copy';
            event.dataTransfer.setData('text/plain', JSON.stringify(this.dragPayload));
        },

        onFieldDragStart(event, index, parentIndex = null) {
            this.dragPayload = { source: 'canvas', index, parentIndex };
            event.dataTransfer.effectAllowed = 'move';
            event.dataTransfer.setData('text/plain', JSON.stringify(this.dragPayload));
        },

        onCanvasDrop(event) {
            event.preventDefault();
            this.isCanvasOver = false;
            if (!this.dragPayload) return;
            if (this.dragPayload.source === 'palette') {
                this.addField(this.dragPayload.type, null);
            }
            this.dragPayload = null;
        },

        onFieldDrop(event, targetIndex, targetParentIndex = null) {
            event.preventDefault();
            event.stopPropagation();
            this.isCanvasOver = false;
            this.overGroupIndex = null;
            if (!this.dragPayload) return;

            if (this.dragPayload.source === 'palette') {
                if (targetParentIndex !== null && this.dragPayload.type === 'repeatable') {
                    alert('No se pueden anidar grupos repetibles.');
                    this.dragPayload = null;
                    return;
                }
                const list = targetParentIndex !== null ? this.fields[targetParentIndex].fields : this.fields;
                const newField = createFieldOfType(this.dragPayload.type, list);
                list.splice(targetIndex, 0, newField);
                this.selectField(targetIndex, targetParentIndex);
                this.syncJson();
            } else if (this.dragPayload.source === 'canvas' && this.dragPayload.parentIndex === targetParentIndex) {
                const list = targetParentIndex !== null ? this.fields[targetParentIndex].fields : this.fields;
                const fromIndex = this.dragPayload.index;
                if (fromIndex !== targetIndex) {
                    const [moved] = list.splice(fromIndex, 1);
                    list.splice(targetIndex, 0, moved);
                    this.selectField(targetIndex, targetParentIndex);
                    this.syncJson();
                }
            }
            this.dragPayload = null;
        },

        onGroupDrop(event, groupIndex) {
            event.preventDefault();
            event.stopPropagation();
            this.overGroupIndex = null;
            this.isCanvasOver = false;
            if (!this.dragPayload) return;

            if (this.dragPayload.source === 'palette') {
                this.addField(this.dragPayload.type, groupIndex);
            }
            this.dragPayload = null;
        },

        // ── Inspector Handlers ──────────────────────────────────────────────
        onLabelInput() {
            const f = this.selectedField;
            if (!f) return;
            if (!f._customName) {
                const list = this.selectedPath.parentIndex !== null
                    ? this.fields[this.selectedPath.parentIndex].fields.filter((_, i) => i !== this.selectedPath.index)
                    : this.fields.filter((_, i) => i !== this.selectedPath.index);
                f.name = uniqueName(slugifyFieldName(f.label), list);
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

        variableSnippet(field) {
            if (!field || !field.name) return '';
            if (field.type === 'richtext') return '{{{' + field.name + '}}}';
            if (field.type === 'boolean') return '{{#if ' + field.name + '}}...{{/if}}';
            if (field.type === 'repeatable') return '{{#each ' + field.name + '}}...{{/each}}';
            return '{{' + field.name + '}}';
        },

        // ── JSON Sync ───────────────────────────────────────────────────────
        syncJson() {
            const cleaned = cleanForJson(this.fields);
            this.rawJsonText = JSON.stringify(cleaned, null, 2);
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
                this.selectedPath = null;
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
                alert('Agrega al menos un campo a la estructura antes de guardar.');
                return false;
            }
            return true;
        }
    };
};
