/* Inicio del panel: una tarjeta que no carga lo dice y se puede reintentar, en lugar de quedarse «cargando». */
(function () {
    function onError(event) {
        var card = event.target.closest ? event.target.closest('[data-dashboard-card]') : null;
        if (!card) return;
        // Sin permiso o app retirada: no hay nada que reintentar
        var status = event.detail && event.detail.xhr ? event.detail.xhr.status : 0;
        if (status === 403 || status === 404) {
            card.remove();
            return;
        }
        card.classList.remove('animate-pulse');
        card.replaceChildren();
        var text = document.createElement('p');
        text.className = 'text-sm text-gray-600';
        text.textContent = 'No se pudo cargar esta tarjeta.';
        var retry = document.createElement('button');
        retry.type = 'button';
        retry.className = 'mt-2 text-sm font-medium text-brand-700 hover:underline';
        retry.textContent = 'Reintentar';
        retry.addEventListener('click', function () {
            card.classList.add('animate-pulse');
            window.htmx.trigger(card, 'retry');
        });
        card.append(text, retry);
    }
    document.addEventListener('htmx:responseError', onError);
    document.addEventListener('htmx:sendError', onError);
})();
