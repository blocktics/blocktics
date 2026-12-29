/*
 * BtThemeColor — selector de "colores del tema" para los fondos de sección (ADR-0056, fase 2).
 *
 * Mejora un <input type="color"> agregando una fila de muestras con los colores del sitio
 * (Blanco, Fondo, Suave de marca, Primario, Primario oscuro, Acento, Texto, Profundo).
 * Si el editor elige una muestra, el valor guardado es el NOMBRE del color ("primary"), no el hex,
 * y la sección sigue a la paleta cuando cambia la Apariencia. El selector nativo sigue disponible
 * como "Otro color" (hex libre).
 *
 * Uso:
 *   BtThemeColor.enhance(input)          // una vez
 *   BtThemeColor.get(input)              // "primary" o "#aabbcc"
 *   BtThemeColor.set(input, value)       // acepta nombre o hex
 *   BtThemeColor.toCss(value)            // "var(--bt-primary)" o el hex
 */
(function () {
    'use strict';

    const TOKENS = [
        { key: 'white', label: 'Blanco', css: '#ffffff' },
        { key: 'surface', label: 'Fondo del sitio', css: 'var(--bt-surface)' },
        { key: 'primary-soft', label: 'Suave de marca', css: 'var(--bt-primary-soft)' },
        { key: 'primary', label: 'Primario', css: 'var(--bt-primary)' },
        { key: 'primary-dark', label: 'Primario oscuro', css: 'var(--bt-primary-dark)' },
        { key: 'accent', label: 'Acento', css: 'var(--bt-accent)' },
        { key: 'text', label: 'Texto', css: 'var(--bt-text)' },
        { key: 'deep', label: 'Profundo', css: 'var(--bt-deep)' }
    ];
    const BY_KEY = Object.fromEntries(TOKENS.map(t => [t.key, t]));
    const HEX = /^#[0-9a-fA-F]{6}$/;

    function isToken(v) {
        return typeof v === 'string' && Object.prototype.hasOwnProperty.call(BY_KEY, v.trim().toLowerCase());
    }

    function toCss(v) {
        if (isToken(v)) return BY_KEY[v.trim().toLowerCase()].css;
        return v;
    }

    function label(v) {
        return isToken(v) ? BY_KEY[v.trim().toLowerCase()].label : (v || '');
    }

    /** Hex calculado de un color del tema en esta página (para que el selector nativo muestre algo coherente). */
    function resolvedHex(token) {
        const probe = document.createElement('span');
        probe.style.color = BY_KEY[token].css;
        probe.style.display = 'none';
        document.body.appendChild(probe);
        const rgb = getComputedStyle(probe).color;
        probe.remove();
        const m = rgb.match(/\d+(\.\d+)?/g);
        if (!m || m.length < 3) return '#ffffff';
        return '#' + m.slice(0, 3).map(n => Math.round(Number(n)).toString(16).padStart(2, '0')).join('');
    }

    function paint(input) {
        const row = input._btRow;
        if (!row) return;
        const current = input.dataset.btToken || '';
        row.querySelectorAll('[data-bt-token]').forEach(btn => {
            const on = btn.dataset.btToken === current;
            btn.classList.toggle('ring-2', on);
            btn.classList.toggle('ring-indigo-500', on);
            btn.classList.toggle('ring-offset-1', on);
            btn.setAttribute('aria-pressed', on ? 'true' : 'false');
        });
        if (input._btCaption) input._btCaption.textContent = current ? label(current) : ('Otro color · ' + input.value);
    }

    function set(input, value) {
        if (isToken(value)) {
            const key = value.trim().toLowerCase();
            input.dataset.btToken = key;
            input.value = resolvedHex(key);
        } else {
            delete input.dataset.btToken;
            if (HEX.test(value || '')) input.value = value;
        }
        paint(input);
    }

    function get(input) {
        return input.dataset.btToken || input.value;
    }

    function enhance(input) {
        if (!input || input._btRow) return;
        const wrap = document.createElement('div');
        wrap.className = 'space-y-1.5';
        const row = document.createElement('div');
        row.className = 'flex flex-wrap items-center gap-1.5';
        row.setAttribute('role', 'group');
        row.setAttribute('aria-label', 'Colores del tema');
        TOKENS.forEach(t => {
            const b = document.createElement('button');
            b.type = 'button';
            b.dataset.btToken = t.key;
            b.title = t.label;
            b.setAttribute('aria-label', t.label);
            b.className = 'w-6 h-6 rounded-full border border-black/15 shadow-sm hover:scale-110 transition-transform';
            b.style.background = t.css;
            b.addEventListener('click', () => {
                set(input, t.key);
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.dispatchEvent(new Event('change', { bubbles: true }));
            });
            row.appendChild(b);
        });
        const caption = document.createElement('p');
        caption.className = 'text-[11px] text-slate-500';

        input.parentNode.insertBefore(wrap, input);
        wrap.appendChild(row);
        wrap.appendChild(input);
        wrap.appendChild(caption);
        input.title = 'Otro color';
        input._btRow = row;
        input._btCaption = caption;

        // Elegir con el selector nativo = color libre (deja de seguir al tema)
        input.addEventListener('input', (e) => {
            if (e.isTrusted) { delete input.dataset.btToken; }
            paint(input);
        });
        paint(input);
    }

    window.BtThemeColor = { TOKENS, isToken, toCss, label, enhance, get, set };
})();
