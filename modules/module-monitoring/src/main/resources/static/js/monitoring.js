/* Monitoreo: se actualiza solo mientras alguien lo mira. Se detiene a los 10 minutos sin actividad para no mantener
   abierta la sesión de una pantalla olvidada (RULE-SESSION-003). */
(function () {
    var INTERVAL_MS = 15000;
    var IDLE_MS = 10 * 60 * 1000;
    var button = document.getElementById('monitoring-refresh');
    var status = document.getElementById('monitoring-refresh-status');
    if (!button || !status) return;

    var lastActivity = Date.now();
    var failed = false;

    function show() {
        status.textContent = failed ? 'No se pudo actualizar'
            : Date.now() - lastActivity > IDLE_MS ? 'Actualización en pausa' : 'Se actualiza cada 15 segundos';
    }

    ['pointerdown', 'pointermove', 'keydown', 'wheel'].forEach(function (name) {
        document.addEventListener(name, function () {
            lastActivity = Date.now();
        }, { passive: true });
    });
    document.addEventListener('htmx:afterRequest', function (event) {
        if (event.target !== button) return;
        failed = !event.detail.successful;
        show();
    });
    setInterval(function () {
        show();
        if (document.visibilityState === 'visible' && Date.now() - lastActivity <= IDLE_MS) {
            window.htmx.trigger(button, 'auto-refresh');
        }
    }, INTERVAL_MS);
})();
