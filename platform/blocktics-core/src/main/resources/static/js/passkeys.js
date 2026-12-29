/* Passkeys del panel (ADR-0062): entrada en /login y alta en el perfil. */
(function () {
    'use strict';

    if (!window.PublicKeyCredential || !navigator.credentials) return;

    const toBytes = value => Uint8Array.from(
        atob(value.replace(/-/g, '+').replace(/_/g, '/')), char => char.charCodeAt(0));
    const toBase64Url = buffer => btoa(String.fromCharCode(...new Uint8Array(buffer)))
        .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    const descriptors = list => (list || []).map(item => ({ ...item, id: toBytes(item.id) }));

    async function post(root, url, body) {
        const response = await fetch(url, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', [root.dataset.csrfHeader]: root.dataset.csrfToken },
            body: body ? JSON.stringify(body) : null
        });
        const json = (response.headers.get('Content-Type') || '').includes('json') ? await response.json() : null;
        if (!response.ok || !json) {
            const error = new Error(json && json.message ? json.message : '');
            error.status = response.status;
            throw error;
        }
        return json;
    }

    function envelope(credential, response) {
        return {
            id: credential.id,
            rawId: toBase64Url(credential.rawId),
            type: credential.type,
            response: response,
            clientExtensionResults: credential.getClientExtensionResults(),
            authenticatorAttachment: credential.authenticatorAttachment
        };
    }

    async function login(root) {
        const options = await post(root, root.dataset.optionsUrl);
        const credential = await navigator.credentials.get({ publicKey: {
            ...options,
            challenge: toBytes(options.challenge),
            allowCredentials: descriptors(options.allowCredentials)
        } });
        const response = credential.response;
        await post(root, root.dataset.loginUrl, envelope(credential, {
            authenticatorData: toBase64Url(response.authenticatorData),
            clientDataJSON: toBase64Url(response.clientDataJSON),
            signature: toBase64Url(response.signature),
            userHandle: response.userHandle ? toBase64Url(response.userHandle) : undefined
        }));
        window.location.assign(root.dataset.successUrl);
    }

    async function register(root, form) {
        const options = await post(root, root.dataset.optionsUrl, {
            label: form.elements.label.value,
            password: form.elements.password ? form.elements.password.value : null
        });
        const credential = await navigator.credentials.create({ publicKey: {
            ...options,
            challenge: toBytes(options.challenge),
            user: { ...options.user, id: toBytes(options.user.id) },
            excludeCredentials: descriptors(options.excludeCredentials)
        } });
        const response = credential.response;
        await post(root, root.dataset.registerUrl, envelope(credential, {
            attestationObject: toBase64Url(response.attestationObject),
            clientDataJSON: toBase64Url(response.clientDataJSON),
            transports: response.getTransports ? response.getTransports() : []
        }));
        window.location.reload();
    }

    function messageFor(error, fallback) {
        if (error.name === 'NotAllowedError' || error.name === 'AbortError') return 'Se canceló o se agotó el tiempo. Inténtalo de nuevo.';
        if (error.name === 'InvalidStateError') return 'Este dispositivo ya tiene una passkey de tu cuenta.';
        if (error.status === 429) return 'Demasiados intentos. Espera 15 minutos o entra con tu contraseña.';
        if (error.status === 403) return 'La página caducó. Recárgala e inténtalo de nuevo.';
        return error.status && error.message ? error.message : fallback;
    }

    async function run(root, button, action, fallback) {
        const message = root.querySelector('[data-passkey-message]');
        message.hidden = true;
        button.disabled = true;
        try {
            await action();
        } catch (error) {
            message.textContent = messageFor(error, fallback);
            message.hidden = false;
        } finally {
            button.disabled = false;
        }
    }

    const loginRoot = document.querySelector('[data-passkey-login]');
    if (loginRoot) {
        const button = loginRoot.querySelector('button');
        button.addEventListener('click', () => run(loginRoot, button, () => login(loginRoot),
            'No se pudo entrar con la passkey. Entra con tu contraseña.'));
        loginRoot.hidden = false;
    }

    const registerRoot = document.querySelector('[data-passkey-register]');
    if (registerRoot) {
        const form = registerRoot.querySelector('form');
        form.addEventListener('submit', event => {
            event.preventDefault();
            run(registerRoot, form.querySelector('button'), () => register(registerRoot, form),
                'No se pudo añadir la passkey. Inténtalo de nuevo.');
        });
        registerRoot.hidden = false;
    }
})();
