/**
 * BlockTics Workflow Studio (inspirado en FlowDeck).
 * Componente Alpine.js para /admin/workflows/new y /admin/workflows/{id}/edit.
 */
window.workflowStudio = function () {
    const STEP_CATALOG = [
        // Pantallas visibles para el usuario
        { id: 'SCREEN_FORM',            group: 'screens', stepType: 'SCREEN_FORM',            logicKind: null,           label: 'Pantalla Formulario',   short: 'Formulario',   badge: '✎',  color: 'bg-indigo-50 text-indigo-700 border-indigo-200',  desc: 'Captura y valida datos del usuario' },
        { id: 'SCREEN_OBJECT_CRUD',     group: 'screens', stepType: 'SCREEN_FORM',            logicKind: null,           label: 'CRUD de Objeto (BD)',   short: 'Objeto BD',    badge: 'DB', color: 'bg-teal-50 text-teal-700 border-teal-200',        desc: 'Crea, actualiza o valida un Objeto Dinámico' },
        { id: 'SCREEN_MESSAGE',         group: 'screens', stepType: 'SCREEN_MESSAGE',         logicKind: null,           label: 'Pantalla Información',  short: 'Información',  badge: 'ℹ',  color: 'bg-sky-50 text-sky-700 border-sky-200',           desc: 'Muestra instrucciones, avisos o confirmación' },
        { id: 'SCREEN_DOCUMENT_UPLOAD', group: 'screens', stepType: 'SCREEN_DOCUMENT_UPLOAD', logicKind: null,           label: 'Carga de Documentos',   short: 'Documentos',   badge: '📎', color: 'bg-amber-50 text-amber-700 border-amber-200',     desc: 'Solicita adjuntos y soportes documentales' },
        // Pasos lógicos y automatización
        { id: 'LOGIC_CONDITION',        group: 'logic',   stepType: 'ACTION_LOGIC',           logicKind: 'condition',    label: 'Bifurcación / Regla',   short: 'Condición',    badge: '⑂',  color: 'bg-violet-50 text-violet-700 border-violet-200',  desc: 'Evalúa condiciones y ramifica el flujo' },
        { id: 'GATE_APPROVAL',          group: 'logic',   stepType: 'GATE_APPROVAL',          logicKind: 'approval',     label: 'Compuerta Aprobación',  short: 'Aprobación',   badge: '✓',  color: 'bg-emerald-50 text-emerald-700 border-emerald-200', desc: 'Requiere decisión de aprobación o rechazo' },
        { id: 'LOGIC_WEBHOOK',          group: 'logic',   stepType: 'ACTION_LOGIC',           logicKind: 'webhook',      label: 'Llamada API / Webhook', short: 'API/Webhook',  badge: '⚡', color: 'bg-fuchsia-50 text-fuchsia-700 border-fuchsia-200', desc: 'Consulta o envía datos a un servicio externo' },
        { id: 'LOGIC_NOTIFICATION',     group: 'logic',   stepType: 'ACTION_LOGIC',           logicKind: 'notification', label: 'Notificación / Correo', short: 'Notificación', badge: '✉',  color: 'bg-cyan-50 text-cyan-700 border-cyan-200',        desc: 'Envía correo o alerta automática' },
        { id: 'LOGIC_SET_VARIABLE',     group: 'logic',   stepType: 'ACTION_LOGIC',           logicKind: 'set_variable', label: 'Asignar Variable',      short: 'Variable',     badge: 'x=', color: 'bg-orange-50 text-orange-700 border-orange-200',  desc: 'Calcula o guarda un valor en el contexto' },
        { id: 'LOGIC_SUBFLOW',          group: 'logic',   stepType: 'ACTION_LOGIC',           logicKind: 'subflow',      label: 'Invocar otro Flujo',    short: 'Subflujo',     badge: '↪',  color: 'bg-rose-50 text-rose-700 border-rose-200',        desc: 'Encadena y ejecuta otro workflow por slug' }
    ];

    const FIELD_TYPES = [
        { type: 'text',       label: 'Texto corto',       badge: 'Aa',  desc: 'Línea simple de texto',            color: 'bg-blue-50 text-blue-700 border-blue-200' },
        { type: 'email',      label: 'Correo electrónico',badge: '@',   desc: 'Dirección de correo validada',     color: 'bg-cyan-50 text-cyan-700 border-cyan-200' },
        { type: 'phone',      label: 'Teléfono',          badge: '☎',   desc: 'Número telefónico o celular',      color: 'bg-lime-50 text-lime-700 border-lime-200' },
        { type: 'textarea',   label: 'Área de texto',     badge: '¶',   desc: 'Párrafo multilínea sin formato',   color: 'bg-sky-50 text-sky-700 border-sky-200' },
        { type: 'richtext',   label: 'HTML / Enriquecido',badge: '</>', desc: 'Contenido HTML formateado',        color: 'bg-violet-50 text-violet-700 border-violet-200' },
        { type: 'number',     label: 'Número',            badge: '#',   desc: 'Valor numérico entero o decimal',  color: 'bg-amber-50 text-amber-700 border-amber-200' },
        { type: 'date',       label: 'Fecha',             badge: '📅',  desc: 'Selector de fecha (YYYY-MM-DD)',   color: 'bg-teal-50 text-teal-700 border-teal-200' },
        { type: 'boolean',    label: 'Booleano (Sí/No)',  badge: '✓/✗', desc: 'Casilla o interruptor sí / no',    color: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
        { type: 'select',     label: 'Selección',         badge: '▾',   desc: 'Lista desplegable de opciones',    color: 'bg-pink-50 text-pink-700 border-pink-200' },
        { type: 'image',      label: 'Imagen (URL)',      badge: '🖼',  desc: 'URL de imagen con vista previa',   color: 'bg-orange-50 text-orange-700 border-orange-200' },
        { type: 'file',       label: 'Archivo / Adjunto', badge: '📎',  desc: 'Documento o archivo adjunto',      color: 'bg-yellow-50 text-yellow-700 border-yellow-200' },
        { type: 'repeatable', label: 'Grupo repetible',   badge: '[ ]', desc: 'Lista repetible de elementos',     color: 'bg-indigo-50 text-indigo-700 border-indigo-200' }
    ];

    const OPERATORS = [
        { value: 'eq',       label: 'es igual a (=)' },
        { value: 'neq',      label: 'es diferente de (≠)' },
        { value: 'gt',       label: 'mayor que (>)' },
        { value: 'gte',      label: 'mayor o igual (≥)' },
        { value: 'lt',       label: 'menor que (<)' },
        { value: 'lte',      label: 'menor o igual (≤)' },
        { value: 'contains', label: 'contiene' },
        { value: 'exists',   label: 'tiene valor' },
        { value: 'empty',    label: 'está vacío' }
    ];

    const TERMINAL_TARGETS = [
        { value: 'TERMINAL',  label: 'Finalizar (Completado)' },
        { value: 'APPROVED',  label: 'Finalizar como Aprobado' },
        { value: 'REJECTED',  label: 'Finalizar como Rechazado' },
        { value: 'AMENDMENT', label: 'Solicitar Corrección (Subsanación)' }
    ];

    function slugifyKey(text, fallback) {
        if (!text) return fallback || 'paso';
        let clean = text
            .normalize('NFD').replace(/[\u0300-\u036f]/g, '')
            .toLowerCase()
            .replace(/[^a-z0-9]+/g, '_')
            .replace(/^_+|_+$/g, '');
        if (!clean || /^[0-9]/.test(clean)) clean = (fallback || 'k') + '_' + clean;
        return clean.slice(0, 48);
    }

    function uniqueKey(base, existingSet) {
        if (!existingSet.has(base)) return base;
        let i = 2;
        while (existingSet.has(base + '_' + i)) i++;
        return base + '_' + i;
    }

    function safeParseJson(raw, fallback) {
        if (!raw) return fallback;
        if (typeof raw === 'object') return raw;
        try {
            return JSON.parse(raw);
        } catch (e) {
            return fallback;
        }
    }

    function defaultLogicConfig(logicKind) {
        switch (logicKind) {
            case 'webhook':      return { method: 'POST', url: '', responseVar: 'api_response' };
            case 'notification': return { channel: 'EMAIL', to: '{{email}}', subject: '', body: '' };
            case 'set_variable': return { variable: 'resultado', expression: '' };
            case 'subflow':      return { targetSlug: '' };
            default:             return {};
        }
    }

    function hydrateStep(raw, idx) {
        const schema = safeParseJson(raw.schemaData, {});
        const transitions = safeParseJson(raw.transitionsJson, {});
        const stepType = raw.stepType || 'SCREEN_FORM';
        const logicKind = schema.logicKind || (stepType === 'ACTION_LOGIC' ? 'condition' : (stepType === 'GATE_APPROVAL' ? 'approval' : null));

        const fields = Array.isArray(schema.fields) ? schema.fields.map(f => ({
            _uid: 'fld_' + Math.random().toString(36).slice(2, 9),
            name: f.name || 'campo',
            label: f.label || f.name || 'Campo',
            type: f.type || 'text',
            required: Boolean(f.required),
            placeholder: f.placeholder || '',
            helpText: f.helpText || '',
            mode: f.mode || 'capture',
            options: Array.isArray(f.options) ? f.options.map(String) : []
        })) : [];

        const rules = Array.isArray(transitions.rules) ? transitions.rules.map(r => ({
            _uid: 'rul_' + Math.random().toString(36).slice(2, 9),
            field: r.field || '',
            operator: r.operator || 'eq',
            value: r.value != null ? String(r.value) : '',
            target: r.target || 'TERMINAL'
        })) : [];

        const rawBinding = schema.objectBinding && typeof schema.objectBinding === 'object' ? schema.objectBinding : {};
        return {
            _uid: 'stp_' + Math.random().toString(36).slice(2, 9),
            id: raw.id || null,
            stepKey: raw.stepKey || ('pantalla_' + (idx + 1)),
            title: raw.title || ('Pantalla ' + (idx + 1)),
            stepType,
            logicKind,
            logicConfig: Object.assign(defaultLogicConfig(logicKind), schema.logicConfig || {}),
            objectBinding: {
                objectCode: rawBinding.objectCode || '',
                operation: rawBinding.operation || 'CREATE',
                lookupField: rawBinding.lookupField || ''
            },
            subtitle: schema.subtitle || '',
            message: schema.message || '',
            buttonLabel: schema.buttonLabel || 'Continuar',
            fields,
            onSuccess: transitions.onSuccess || transitions.default || 'TERMINAL',
            rules
        };
    }

    function serializeStep(step, idx) {
        const schema = {
            subtitle: step.subtitle || '',
            buttonLabel: step.buttonLabel || 'Continuar',
            fields: (step.fields || []).map(f => {
                const out = {
                    name: (f.name || '').trim() || 'campo',
                    label: (f.label || '').trim() || 'Campo',
                    type: f.type || 'text',
                    required: Boolean(f.required)
                };
                if (f.placeholder && f.placeholder.trim()) out.placeholder = f.placeholder.trim();
                if (f.helpText && f.helpText.trim()) out.helpText = f.helpText.trim();
                if (f.mode && f.mode !== 'capture') out.mode = f.mode;
                if (f.type === 'select') out.options = (f.options || []).filter(Boolean);
                return out;
            })
        };
        if (step.stepType === 'SCREEN_MESSAGE' && step.message) {
            schema.message = step.message;
        }
        if (step.logicKind) {
            schema.logicKind = step.logicKind;
            if (step.logicConfig && Object.keys(step.logicConfig).length > 0) {
                schema.logicConfig = step.logicConfig;
            }
        }
        if (step.objectBinding && step.objectBinding.objectCode) {
            schema.objectBinding = {
                objectCode: step.objectBinding.objectCode,
                operation: step.objectBinding.operation || 'CREATE',
                lookupField: step.objectBinding.lookupField || ''
            };
        }

        const transitions = {
            onSuccess: step.onSuccess || 'TERMINAL'
        };
        const validRules = (step.rules || [])
            .filter(r => r.field && r.field.trim() && r.target)
            .map(r => ({
                field: r.field.trim(),
                operator: r.operator || 'eq',
                value: r.value != null ? String(r.value) : '',
                target: r.target
            }));
        if (validRules.length > 0) {
            transitions.rules = validRules;
        }

        return {
            id: step.id || null,
            stepKey: (step.stepKey || '').trim() || ('pantalla_' + (idx + 1)),
            title: (step.title || '').trim() || ('Pantalla ' + (idx + 1)),
            stepType: step.stepType || 'SCREEN_FORM',
            orderIndex: idx,
            schemaData: JSON.stringify(schema),
            transitionsJson: JSON.stringify(transitions)
        };
    }

    return {
        stepCatalog: STEP_CATALOG,
        fieldTypes: FIELD_TYPES,
        operators: OPERATORS,
        terminalTargets: TERMINAL_TARGETS,
        publishedObjects: [],

        // Studio state
        activeMode: 'design', // design | connections | diagram | simulate
        rightPanel: 'palette', // palette | field | screen
        steps: [],
        selectedStepIndex: 0,
        selectedFieldIndex: null,
        showAddMenu: false,
        showStepJson: false,
        optionsText: '',
        stepsJsonPayload: '[]',

        // Drag & drop state
        dragStepIndex: null,
        dragFieldPayload: null,
        isStageDragOver: false,

        // Simulator state
        simActiveKey: null,
        simData: {},
        simHistory: [],
        simOutcome: null,

        init() {
            const rawEl = document.getElementById('initial-steps-json');
            if (rawEl && rawEl.value) {
                const parsed = safeParseJson(rawEl.value, []);
                if (Array.isArray(parsed) && parsed.length > 0) {
                    this.steps = parsed.map((s, i) => hydrateStep(s, i));
                }
            }
            if (this.steps.length === 0) {
                this.addCatalogStep('SCREEN_FORM');
            }
            this.selectedStepIndex = 0;
            this.selectedFieldIndex = null;
            this.rightPanel = 'palette';
            this.syncPayload();
            this.loadPublishedObjects();
        },

        async loadPublishedObjects() {
            try {
                const res = await fetch('/admin/workflows/objects/catalog', { headers: { 'Accept': 'application/json' } });
                if (res.ok) {
                    const data = await res.json();
                    this.publishedObjects = Array.isArray(data) ? data : [];
                }
            } catch (e) {
                console.warn('No se pudo cargar el catálogo de Objetos Dinámicos:', e);
            }
        },

        getBoundObject(step) {
            if (!step || !step.objectBinding || !step.objectBinding.objectCode) return null;
            return this.publishedObjects.find(o => o.code === step.objectBinding.objectCode) || null;
        },

        importFieldsFromBoundObject() {
            const step = this.currentStep;
            const obj = this.getBoundObject(step);
            if (!step || !obj || !Array.isArray(obj.fields)) return;
            const existingNames = new Set((step.fields || []).map(f => f.name));
            for (const ofield of obj.fields) {
                if (!ofield.name || existingNames.has(ofield.name)) continue;
                step.fields.push({
                    _uid: 'fld_' + Math.random().toString(36).slice(2, 9),
                    name: ofield.name,
                    label: ofield.label || ofield.name,
                    type: ofield.type || 'text',
                    required: Boolean(ofield.required),
                    placeholder: ofield.placeholder || '',
                    helpText: ofield.helpText || '',
                    mode: step.objectBinding.operation === 'VALIDATE' ? 'validate' : 'capture',
                    options: Array.isArray(ofield.options) ? ofield.options.map(String) : []
                });
                existingNames.add(ofield.name);
            }
            this.syncPayload();
        },

        get screenCatalogItems() {
            return STEP_CATALOG.filter(s => s.group === 'screens');
        },

        get logicCatalogItems() {
            return STEP_CATALOG.filter(s => s.group === 'logic');
        },

        stepMeta(step) {
            if (!step) return STEP_CATALOG[0];
            if (typeof step === 'string') {
                return STEP_CATALOG.find(t => t.stepType === step) || STEP_CATALOG[0];
            }
            if (step.logicKind) {
                const byKind = STEP_CATALOG.find(t => t.logicKind === step.logicKind);
                if (byKind) return byKind;
            }
            return STEP_CATALOG.find(t => t.stepType === step.stepType) || STEP_CATALOG[0];
        },

        fieldMeta(type) {
            return FIELD_TYPES.find(f => f.type === type) || FIELD_TYPES[0];
        },

        get currentStep() {
            return this.steps[this.selectedStepIndex] || null;
        },

        get currentField() {
            if (!this.currentStep || this.selectedFieldIndex === null) return null;
            return this.currentStep.fields[this.selectedFieldIndex] || null;
        },

        get currentStepSupportsFields() {
            if (!this.currentStep) return false;
            return this.currentStep.stepType === 'SCREEN_FORM'
                || this.currentStep.stepType === 'SCREEN_DOCUMENT_UPLOAD'
                || this.currentStep.stepType === 'GATE_APPROVAL';
        },

        get allFieldNames() {
            const names = new Set(['_object_found']);
            for (const s of this.steps) {
                for (const f of (s.fields || [])) {
                    if (f.name) names.add(f.name);
                }
            }
            return Array.from(names);
        },

        selectStep(idx) {
            this.selectedStepIndex = idx;
            this.selectedFieldIndex = null;
            this.optionsText = '';
            this.rightPanel = this.currentStepSupportsFields ? 'palette' : 'screen';
        },

        openScreenSettings(idx = null) {
            if (idx !== null) {
                this.selectedStepIndex = idx;
            }
            this.selectedFieldIndex = null;
            this.rightPanel = 'screen';
        },

        selectField(fIdx) {
            this.selectedFieldIndex = fIdx;
            const f = this.currentField;
            this.optionsText = f && Array.isArray(f.options) ? f.options.join('\n') : '';
            this.rightPanel = 'field';
        },

        showPalette() {
            this.selectedFieldIndex = null;
            this.rightPanel = 'palette';
        },

        addCatalogStep(catalogId) {
            const item = STEP_CATALOG.find(s => s.id === catalogId) || STEP_CATALOG[0];
            const keys = new Set(this.steps.map(s => s.stepKey));
            const newKey = uniqueKey(slugifyKey(item.short, 'paso'), keys);
            const prevStep = this.steps.length > 0 ? this.steps[this.steps.length - 1] : null;

            const newStep = {
                _uid: 'stp_' + Math.random().toString(36).slice(2, 9),
                id: null,
                stepKey: newKey,
                title: item.label,
                stepType: item.stepType,
                logicKind: item.logicKind,
                logicConfig: defaultLogicConfig(item.logicKind),
                objectBinding: { objectCode: '', operation: 'CREATE', lookupField: '' },
                subtitle: item.desc,
                message: item.stepType === 'SCREEN_MESSAGE' ? 'Escribe aquí el contenido informativo o mensaje de confirmación.' : '',
                buttonLabel: item.stepType === 'GATE_APPROVAL' ? 'Enviar decisión' : 'Continuar',
                fields: catalogId === 'SCREEN_OBJECT_CRUD'
                    ? []
                    : (item.stepType === 'SCREEN_FORM'
                        ? [{ _uid: 'fld_' + Math.random().toString(36).slice(2, 9), name: 'campo_1', label: 'Nuevo campo', type: 'text', required: true, placeholder: '', helpText: '', mode: 'capture', options: [] }]
                        : (item.stepType === 'SCREEN_DOCUMENT_UPLOAD'
                            ? [{ _uid: 'fld_' + Math.random().toString(36).slice(2, 9), name: 'documento', label: 'Documento adjunto', type: 'file', required: true, placeholder: '', helpText: 'PDF o imagen', mode: 'capture', options: [] }]
                            : (item.stepType === 'GATE_APPROVAL'
                                ? [{ _uid: 'fld_' + Math.random().toString(36).slice(2, 9), name: 'decision', label: 'Decisión', type: 'select', required: true, placeholder: '', helpText: '', mode: 'capture', options: ['Aprobar', 'Rechazar', 'Solicitar ajuste'] }]
                                : []))),
                onSuccess: 'TERMINAL',
                rules: []
            };

            if (prevStep && prevStep.onSuccess === 'TERMINAL') {
                prevStep.onSuccess = newKey;
            }

            this.steps.push(newStep);
            this.selectStep(this.steps.length - 1);
            if (catalogId === 'SCREEN_OBJECT_CRUD') {
                this.rightPanel = 'screen';
            }
            this.showAddMenu = false;
            this.syncPayload();
        },

        duplicateStep(idx) {
            const orig = this.steps[idx];
            if (!orig) return;
            const keys = new Set(this.steps.map(s => s.stepKey));
            const clone = JSON.parse(JSON.stringify(orig));
            clone._uid = 'stp_' + Math.random().toString(36).slice(2, 9);
            clone.id = null;
            clone.stepKey = uniqueKey(orig.stepKey + '_copia', keys);
            clone.title = orig.title + ' (copia)';
            clone.fields = (clone.fields || []).map(f => ({ ...f, _uid: 'fld_' + Math.random().toString(36).slice(2, 9) }));
            clone.rules = (clone.rules || []).map(r => ({ ...r, _uid: 'rul_' + Math.random().toString(36).slice(2, 9) }));
            this.steps.splice(idx + 1, 0, clone);
            this.selectStep(idx + 1);
            this.syncPayload();
        },

        removeStep(idx) {
            if (this.steps.length <= 1) {
                alert('El flujo debe tener al menos una pantalla o nodo.');
                return;
            }
            const removedKey = this.steps[idx].stepKey;
            this.steps.splice(idx, 1);
            for (const s of this.steps) {
                if (s.onSuccess === removedKey) s.onSuccess = 'TERMINAL';
                for (const r of (s.rules || [])) {
                    if (r.target === removedKey) r.target = 'TERMINAL';
                }
            }
            this.selectStep(Math.max(0, idx - 1));
            this.syncPayload();
        },

        onStepDragStart(idx) {
            this.dragStepIndex = idx;
        },

        onStepDrop(targetIdx) {
            if (this.dragStepIndex === null || this.dragStepIndex === targetIdx) {
                this.dragStepIndex = null;
                return;
            }
            const [moved] = this.steps.splice(this.dragStepIndex, 1);
            this.steps.splice(targetIdx, 0, moved);
            this.selectStep(targetIdx);
            this.dragStepIndex = null;
            this.syncPayload();
        },

        // ── Fields Management ───────────────────────────────────────────────
        addField(fieldType, insertIndex = null) {
            const step = this.currentStep;
            if (!step || !this.currentStepSupportsFields) return;
            const meta = this.fieldMeta(fieldType);
            const names = new Set((step.fields || []).map(f => f.name));
            const newField = {
                _uid: 'fld_' + Math.random().toString(36).slice(2, 9),
                name: uniqueKey(slugifyKey(meta.label, 'campo'), names),
                label: meta.label,
                type: fieldType,
                required: false,
                placeholder: '',
                helpText: '',
                mode: 'capture',
                options: fieldType === 'select' ? ['Opción 1', 'Opción 2'] : []
            };
            if (insertIndex !== null && insertIndex >= 0 && insertIndex <= step.fields.length) {
                step.fields.splice(insertIndex, 0, newField);
                this.selectField(insertIndex);
            } else {
                step.fields.push(newField);
                this.selectField(step.fields.length - 1);
            }
            this.syncPayload();
        },

        removeField(fIdx) {
            const step = this.currentStep;
            if (!step) return;
            step.fields.splice(fIdx, 1);
            this.selectedFieldIndex = null;
            this.rightPanel = 'palette';
            this.syncPayload();
        },

        moveField(fIdx, delta) {
            const step = this.currentStep;
            if (!step) return;
            const target = fIdx + delta;
            if (target < 0 || target >= step.fields.length) return;
            const [moved] = step.fields.splice(fIdx, 1);
            step.fields.splice(target, 0, moved);
            this.selectField(target);
            this.syncPayload();
        },

        onPaletteFieldDragStart(event, fieldType) {
            this.dragFieldPayload = { source: 'palette', fieldType };
            event.dataTransfer.effectAllowed = 'copy';
        },

        onStageFieldDragStart(event, fIdx) {
            this.dragFieldPayload = { source: 'stage', fIdx };
            event.dataTransfer.effectAllowed = 'move';
        },

        onStageDrop(event, targetIdx = null) {
            event.preventDefault();
            this.isStageDragOver = false;
            if (!this.dragFieldPayload) return;
            if (this.dragFieldPayload.source === 'palette') {
                this.addField(this.dragFieldPayload.fieldType, targetIdx);
            } else if (this.dragFieldPayload.source === 'stage' && targetIdx !== null) {
                const from = this.dragFieldPayload.fIdx;
                if (from !== targetIdx && this.currentStep) {
                    const [moved] = this.currentStep.fields.splice(from, 1);
                    this.currentStep.fields.splice(targetIdx, 0, moved);
                    this.selectField(targetIdx);
                    this.syncPayload();
                }
            }
            this.dragFieldPayload = null;
        },

        onFieldOptionsInput() {
            const f = this.currentField;
            if (!f) return;
            f.options = this.optionsText.split('\n').map(s => s.trim()).filter(Boolean);
            this.syncPayload();
        },

        // ── Connections & Conditional Rules ─────────────────────────────────
        addRule(step) {
            if (!step) return;
            step.rules.push({
                _uid: 'rul_' + Math.random().toString(36).slice(2, 9),
                field: this.allFieldNames[0] || '',
                operator: 'eq',
                value: '',
                target: 'TERMINAL'
            });
            this.syncPayload();
        },

        removeRule(step, rIdx) {
            if (!step) return;
            step.rules.splice(rIdx, 1);
            this.syncPayload();
        },

        targetLabel(targetKey) {
            const term = TERMINAL_TARGETS.find(t => t.value === targetKey);
            if (term) return term.label;
            const found = this.steps.find(s => s.stepKey === targetKey);
            return found ? found.title : (targetKey || 'Finalizar');
        },

        isTerminal(targetKey) {
            return ['TERMINAL', 'COMPLETE', 'COMPLETED', 'END', 'APPROVED', 'REJECTED', 'AMENDMENT']
                .includes((targetKey || '').toUpperCase());
        },

        // ── Simulator (FlowWalk) ────────────────────────────────────────────
        startSimulation() {
            this.activeMode = 'simulate';
            this.simData = {};
            this.simHistory = [];
            this.simOutcome = null;
            this.simActiveKey = this.steps.length > 0 ? this.steps[0].stepKey : null;
        },

        get simCurrentStep() {
            return this.steps.find(s => s.stepKey === this.simActiveKey) || null;
        },

        advanceSimulation() {
            const step = this.simCurrentStep;
            if (!step) return;

            if (step.logicKind === 'set_variable' && step.logicConfig && step.logicConfig.variable) {
                this.simData[step.logicConfig.variable] = step.logicConfig.expression || '';
            }

            let nextTarget = step.onSuccess || 'TERMINAL';
            let matchedReason = step.stepType === 'ACTION_LOGIC'
                ? 'Paso lógico (' + this.stepMeta(step).short + ') → ruta por defecto'
                : 'Ruta por defecto';

            for (const rule of (step.rules || [])) {
                if (!rule.field) continue;
                if (this.evalRule(this.simData[rule.field], rule.operator, rule.value)) {
                    nextTarget = rule.target;
                    matchedReason = `Regla: ${rule.field} ${rule.operator} ${rule.value}`;
                    break;
                }
            }

            this.simHistory.push({
                stepTitle: step.title,
                stepKey: step.stepKey,
                reason: matchedReason,
                target: this.targetLabel(nextTarget)
            });

            if (this.isTerminal(nextTarget)) {
                this.simOutcome = nextTarget;
                this.simActiveKey = null;
            } else {
                const exists = this.steps.some(s => s.stepKey === nextTarget);
                if (exists) {
                    this.simActiveKey = nextTarget;
                } else {
                    this.simOutcome = 'TERMINAL';
                    this.simActiveKey = null;
                }
            }
        },

        evalRule(actual, op, target) {
            const strActual = actual == null ? '' : String(actual).trim();
            const strTarget = target == null ? '' : String(target).trim();
            switch (op) {
                case 'eq':       return strActual.toLowerCase() === strTarget.toLowerCase();
                case 'neq':      return strActual.toLowerCase() !== strTarget.toLowerCase();
                case 'gt':       return Number(strActual) > Number(strTarget);
                case 'gte':      return Number(strActual) >= Number(strTarget);
                case 'lt':       return Number(strActual) < Number(strTarget);
                case 'lte':      return Number(strActual) <= Number(strTarget);
                case 'contains': return strActual.toLowerCase().includes(strTarget.toLowerCase());
                case 'exists':   return strActual.length > 0;
                case 'empty':    return strActual.length === 0;
                default:         return false;
            }
        },

        // ── Export JSON ─────────────────────────────────────────────────────
        downloadStudioJson() {
            this.syncPayload();
            const nameInput = document.getElementById('wf-name');
            const slugInput = document.getElementById('wf-slug');
            const payload = {
                name: nameInput ? nameInput.value : 'Flujo',
                slug: slugInput ? slugInput.value : 'flujo',
                steps: this.steps.map((s, i) => serializeStep(s, i))
            };
            const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
            const url = URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.href = url;
            a.download = (payload.slug || 'flujo') + '.workflow.json';
            a.click();
            URL.revokeObjectURL(url);
        },

        syncPayload() {
            const serialized = this.steps.map((s, i) => serializeStep(s, i));
            this.stepsJsonPayload = JSON.stringify(serialized);
        },

        get currentStepDebugJson() {
            if (!this.currentStep) return '{}';
            return JSON.stringify(serializeStep(this.currentStep, this.selectedStepIndex), null, 2);
        },

        beforeSubmit(event) {
            this.syncPayload();
            if (this.steps.length === 0) {
                event.preventDefault();
                alert('El flujo debe tener al menos una pantalla o nodo.');
                return false;
            }
            return true;
        }
    };
};
