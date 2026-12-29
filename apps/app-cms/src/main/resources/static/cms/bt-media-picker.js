/*
 * BtMediaPicker — selector de imágenes de la biblioteca de medios (ADR-0056, fase 3).
 *
 * Cualquier <input> de texto con el atributo data-bt-media recibe un botón "Elegir imagen" que abre la
 * biblioteca: se puede elegir una imagen existente o subir una nueva (arrastrando o con el explorador).
 * Al elegir, el input recibe la URL (/cms/media/...) y dispara 'input' y 'change', así funciona con
 * Alpine (x-model) y con los editores que escuchan esos eventos. El input sigue aceptando una URL escrita.
 *
 * Los inputs que se agregan después (formularios dinámicos) se detectan solos.
 * Uso manual: BtMediaPicker.attach(input) · BtMediaPicker.open(callback)
 */
(function () {
    'use strict';
    if (window.BtMediaPicker) return;

    const API = '/admin/cms/media';

    function csrf() {
        if (window.BT_CSRF && window.BT_CSRF.token) return window.BT_CSRF;
        const meta = document.querySelector('meta[name="_csrf"]');
        const metaHeader = document.querySelector('meta[name="_csrf_header"]');
        if (meta) return { token: meta.content, header: metaHeader ? metaHeader.content : 'X-CSRF-TOKEN', param: '_csrf' };
        const input = document.querySelector('input[name="_csrf"]');
        if (input) return { token: input.value, header: 'X-CSRF-TOKEN', param: '_csrf' };
        return { token: '', header: 'X-CSRF-TOKEN', param: '_csrf' };
    }

    function el(tag, cls, text) {
        const e = document.createElement(tag);
        if (cls) e.className = cls;
        if (text != null) e.textContent = text;
        return e;
    }

    function kb(n) {
        if (!n && n !== 0) return '';
        return n > 1048576 ? (n / 1048576).toFixed(1) + ' MB' : Math.max(1, Math.round(n / 1024)) + ' KB';
    }

    let modal = null;
    let onPick = null;

    function build() {
        modal = el('div', 'fixed inset-0 z-[9999] bg-slate-900/60 hidden items-center justify-center p-4');
        modal.setAttribute('role', 'dialog');
        modal.setAttribute('aria-modal', 'true');
        modal.setAttribute('aria-label', 'Biblioteca de medios');
        const box = el('div', 'bg-white rounded-2xl shadow-2xl w-full max-w-4xl max-h-[85vh] flex flex-col overflow-hidden text-slate-800');
        const head = el('div', 'flex items-center justify-between gap-3 px-5 py-3 border-b border-slate-200');
        head.appendChild(el('h2', 'text-sm font-bold', 'Elegir imagen'));
        const close = el('button', 'px-2 py-1 text-slate-500 hover:text-slate-900 text-lg leading-none', '×');
        close.type = 'button';
        close.setAttribute('aria-label', 'Cerrar');
        close.addEventListener('click', hide);
        head.appendChild(close);

        const drop = el('label', 'mx-5 mt-4 flex flex-col items-center justify-center gap-1 px-4 py-5 rounded-xl border-2 border-dashed border-slate-300 hover:border-indigo-400 bg-slate-50 cursor-pointer text-center');
        drop.appendChild(el('span', 'text-sm font-semibold text-slate-700', 'Subir imágenes'));
        drop.appendChild(el('span', 'text-xs text-slate-500', 'Arrastra aquí o haz clic · JPG, PNG, GIF o WebP · hasta 10 MB'));
        const file = el('input', 'sr-only');
        file.type = 'file';
        file.multiple = true;
        file.accept = 'image/jpeg,image/png,image/gif,image/webp';
        file.addEventListener('change', () => upload(file.files).then(() => { file.value = ''; }));
        drop.appendChild(file);
        drop.addEventListener('dragover', e => { e.preventDefault(); drop.classList.add('border-indigo-500', 'bg-indigo-50'); });
        drop.addEventListener('dragleave', () => drop.classList.remove('border-indigo-500', 'bg-indigo-50'));
        drop.addEventListener('drop', e => {
            e.preventDefault();
            drop.classList.remove('border-indigo-500', 'bg-indigo-50');
            upload(e.dataTransfer.files);
        });

        const status = el('p', 'px-5 pt-2 text-xs min-h-[1.25rem]');
        status.id = 'bt-media-status';
        status.setAttribute('aria-live', 'polite');
        const grid = el('div', 'flex-1 overflow-y-auto px-5 pb-5 pt-2 grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-5 gap-3 content-start');
        grid.id = 'bt-media-grid';

        box.append(head, drop, status, grid);
        modal.appendChild(box);
        modal.addEventListener('click', e => { if (e.target === modal) hide(); });
        document.addEventListener('keydown', e => { if (e.key === 'Escape' && modal && !modal.classList.contains('hidden')) hide(); });
        document.body.appendChild(modal);
    }

    function setStatus(msg, ok) {
        const s = document.getElementById('bt-media-status');
        if (!s) return;
        s.textContent = msg || '';
        s.className = 'px-5 pt-2 text-xs min-h-[1.25rem] ' + (ok ? 'text-green-700' : 'text-red-600');
    }

    function render(items) {
        const grid = document.getElementById('bt-media-grid');
        grid.innerHTML = '';
        if (!items.length) {
            grid.appendChild(el('p', 'col-span-full text-center text-sm text-slate-500 py-10', 'Todavía no hay imágenes. Sube la primera.'));
            return;
        }
        items.forEach(item => {
            const card = el('button', 'group text-left rounded-xl border border-slate-200 hover:border-indigo-500 hover:ring-2 hover:ring-indigo-200 overflow-hidden bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500');
            card.type = 'button';
            card.title = item.fileName;
            const thumb = el('div', 'aspect-square bg-slate-100 flex items-center justify-center overflow-hidden');
            const img = el('img', 'w-full h-full object-cover');
            img.src = item.url;
            img.alt = item.alt || '';
            img.loading = 'lazy';
            thumb.appendChild(img);
            const meta = el('div', 'px-2 py-1.5');
            meta.appendChild(el('p', 'text-[11px] font-medium truncate', item.fileName));
            meta.appendChild(el('p', 'text-[10px] text-slate-500', [item.width && item.height ? item.width + '×' + item.height : '', kb(item.sizeBytes)].filter(Boolean).join(' · ')));
            card.append(thumb, meta);
            card.addEventListener('click', () => { const cb = onPick; hide(); if (cb) cb(item); });
            grid.appendChild(card);
        });
    }

    async function load(type) {
        setStatus('Cargando…', true);
        try {
            const query = type ? ('?type=' + encodeURIComponent(type)) : '?type=IMAGE';
            const res = await fetch(API + '/api' + query, { headers: { Accept: 'application/json' } });
            if (!res.ok) throw new Error('HTTP ' + res.status);
            render(await res.json());
            setStatus('', true);
        } catch (e) {
            setStatus('No se pudo cargar la biblioteca (' + e.message + ').', false);
        }
    }

    async function upload(files) {
        if (!files || !files.length) return;
        const c = csrf();
        const fd = new FormData();
        [...files].forEach(f => fd.append('files', f));
        if (c.token) fd.append(c.param || '_csrf', c.token);
        setStatus('Subiendo ' + files.length + ' imagen(es)…', true);
        try {
            const res = await fetch(API + '/upload', { method: 'POST', body: fd, headers: c.token ? { [c.header]: c.token } : {} });
            const data = await res.json().catch(() => ({}));
            await load('IMAGE');
            if (data.errors && data.errors.length) setStatus('Algunas no se subieron: ' + data.errors.join(' · '), false);
            else setStatus((data.items || []).length + ' imagen(es) subida(s). Haz clic en una para usarla.', true);
        } catch (e) {
            setStatus('No se pudo subir: ' + e.message, false);
        }
    }

    function show(cb) {
        if (!modal) build();
        onPick = cb;
        modal.classList.remove('hidden');
        modal.classList.add('flex');
        load('IMAGE');
    }

    function hide() {
        if (!modal) return;
        modal.classList.add('hidden');
        modal.classList.remove('flex');
        onPick = null;
    }

    function attach(input) {
        if (!input || input.dataset.btMediaReady) return;
        input.dataset.btMediaReady = '1';
        const btn = el('button', 'mt-1.5 inline-flex items-center gap-1.5 px-2.5 py-1 text-xs font-semibold rounded-lg border border-slate-300 bg-white text-slate-700 hover:border-indigo-400 hover:text-indigo-700', 'Elegir imagen…');
        btn.type = 'button';
        btn.addEventListener('click', () => show(item => {
            input.value = item.url;
            input.dispatchEvent(new Event('input', { bubbles: true }));
            input.dispatchEvent(new Event('change', { bubbles: true }));
        }));
        input.insertAdjacentElement('afterend', btn);
    }

    function scan(root) {
        (root || document).querySelectorAll('input[data-bt-media]').forEach(attach);
    }

    window.BtMediaPicker = { open: show, close: hide, attach, scan };

    const start = () => {
        scan(document);
        new MutationObserver(muts => muts.forEach(m => {
            if (m.type === 'attributes') {
                if (m.target.matches && m.target.matches('input[data-bt-media]')) attach(m.target);
                return;
            }
            m.addedNodes.forEach(n => {
                if (n.nodeType !== 1) return;
                if (n.matches && n.matches('input[data-bt-media]')) attach(n);
                else scan(n);
            });
        })).observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ['data-bt-media'] });
    };
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
    else start();
})();
