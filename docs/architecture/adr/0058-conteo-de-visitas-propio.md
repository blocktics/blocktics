# ADR-0058 — Conteo propio de visitas a las páginas públicas, sin cookies ni datos personales

**Estado:** Aceptado
**Fecha:** 2026-12-15

## Contexto

Los tableros (capa 3 de ADR-0056) muestran pedidos, productos y ejecuciones de flujos, pero no cuántas personas visitan los sitios. BlockTics no cuenta visitas y los sitios publicados con él no usan analítica externa.

Un grupo con varias marcas quiere ver en sus tableros cuántas visitas recibe cada marca, de dónde llegan (Google, WhatsApp, Instagram…) y cuántas terminan en pedido. Una herramienta externa (Google Analytics, Plausible) no resuelve eso:

- Sus datos viven fuera de BlockTics. No se pueden cruzar en un tablero con pedidos y carritos, ni repartir por sitio con los permisos de ADR-0057.
- Google Analytics usa cookies. En Colombia (Ley 1581 de 2012) eso pide aviso y autorización, y por lo tanto un banner de cookies en cada marca.
- Agrega un tercero que recibe la IP y el navegador de cada visitante.

## Decisión

### 1. BlockTics cuenta las vistas de páginas públicas en el servidor

`CmsPageViewController` registra una vista cada vez que sirve con éxito una página pública. No hay script en el navegador ni cookies.

**No se cuenta:**

- usuarios con sesión (el propio negocio y los administradores);
- páginas privadas, borradores y el modo edición;
- robots y vistas previas de enlaces: Googlebot, `facebookexternalhit`, el agente de WhatsApp que arma la miniatura del enlace, `curl`, navegadores sin interfaz…;
- peticiones HTMX, de precarga (`Purpose: prefetch`) y `HEAD`.

### 2. Solo se guarda el resumen diario

La tabla `site_visits_daily` tiene una fila por **instancia, sitio, día, página, origen y dispositivo**, con dos números: `views` (vistas) y `visitors` (visitantes).

- **Origen:** sale del parámetro `utm_source` o, si no hay, del `Referer`. Valores posibles: `directo`, `google` (y otros buscadores), `whatsapp`, `instagram`, `facebook`, `tiktok`, `interno` (navegación dentro del mismo sitio) y `otro`.
- **Dispositivo:** sale del `User-Agent`. Valores posibles: `movil`, `tableta` y `escritorio`.
- **Página:** el slug. La portada del sitio cuenta como su página de inicio.
- **Día:** según la zona horaria `America/Bogota`.

### 3. Visitante distinto sin identificar a nadie

Para saber si una vista es de alguien nuevo en el día, se calcula `SHA-256(sal del día + sitio + IP + User-Agent)` y se guardan los primeros 16 bytes **solo en memoria**, en un conjunto por sitio y día.

- La sal se genera al azar en memoria y cambia cada día. Ni la sal ni las huellas se escriben en disco, así que no se puede volver a la IP.
- Al cambiar el día, se descartan la sal y las huellas.
- Un reinicio del servidor las pierde. Ese día, alguien que vuelva después del reinicio puede contarse dos veces. Se acepta.
- **Tope:** si un sitio pasa de 200 000 huellas en un día, las vistas siguen contando pero no se suman visitantes nuevos. Así una avalancha de tráfico no llena la memoria.

**Cómo se reparte el visitante:** se suma una sola vez por sitio y día, en la fila de su **primera** vista (su página de entrada, su origen, su dispositivo).

- Por eso `visitors` se puede sumar por cualquier agrupación sin contar a nadie dos veces dentro de un día.
- Sumado sobre varios días son **visitantes diarios**: quien vuelve otro día cuenta otra vez.
- Agrupado por página o por origen, `visitors` responde «por dónde entraron».

### 4. Se escribe en lote

Las vistas se acumulan en memoria y se escriben cada 30 segundos con un `INSERT … ON CONFLICT DO UPDATE` que suma. También se escriben al apagar la aplicación.

- Una caída abrupta pierde a lo sumo esos 30 segundos.
- La página nunca espera a la base de datos.
- El registro lleva su propio hilo programado. No depende de `@EnableScheduling`.

### 5. Fuente de tableros `visits:paginas`

`app-cms` publica la fuente «Visitas a las páginas» en el SPI `DashboardDataProvider` (tipo `visits`). Tiene registros por sitio, así que sirve para tableros globales y de sitio.

| Campo | Tipo | Uso |
|---|---|---|
| `day` | fecha | rango y agrupación por día, semana o mes |
| `page` | texto | página (las etiquetas son los títulos de las páginas) |
| `source` | opción | origen |
| `device` | opción | dispositivo |
| `views` | número | vistas |
| `visitors` | número | visitantes |

Métricas:

- `count` equivale a la suma de vistas.
- `sum` acepta `views` o `visitors`.
- `avg` no se admite.

El acceso al número lo da el permiso del tablero (`dashboards:{código}:view`, ADR-0057). La fuente no agrega permisos propios.

## Consecuencias

- Los tableros pueden mostrar visitas por sitio, página, origen y dispositivo, y compararlas con pedidos y carritos del mismo periodo.
- No se guardan IPs, cookies ni identificadores, así que no hace falta banner de cookies para este conteo. Las huellas viven solo en memoria, duran un día y no se pueden revertir.
- **Sin historia:** el conteo empieza el día del despliegue.
- **No es analítica completa:** no hay duración de la visita, recorrido entre páginas ni rebote. Si un negocio lo necesita, puede sumar una herramienta externa aparte.
- **Supone una sola réplica:** con varias réplicas, cada una tendría su propia sal y se contaría de más. Si BlockTics corre en varias réplicas, la sal tendrá que compartirse (por ejemplo, en la base de datos con rotación diaria).
- **Un proxy delante** debe enviar `X-Forwarded-For`. Si no, todas las visitas parecen venir de la misma IP y el conteo de visitantes queda bajo. Las vistas no se ven afectadas.
