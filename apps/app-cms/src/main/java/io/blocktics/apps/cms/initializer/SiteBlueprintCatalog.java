package io.blocktics.apps.cms.initializer;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Catálogo curado de las 12 estructuras modernas de sitio (Top 3 × 4 verticales):
 *   - Clínicas y Salud (3)
 *   - Marketplaces y Catálogo (3)
 *   - Académicos y Educación (3)
 *   - Empresariales y Corporativos (3)
 *
 * Cada estructura define su arquitectura de zonas, widgets y contenidos semilla,
 * desacoplada de la paleta de colores para que el usuario final elija su tema libremente.
 */
@Component
public class SiteBlueprintCatalog {

    public record FeatureItem(String stat, String title, String description) {}

    public record ContentSeed(String slug, String title, String category, String excerpt, String body, String imageUrl) {}

    public record BlueprintDefinition(
            String id,
            String vertical,
            String verticalLabel,
            int rank,
            String name,
            String tagline,
            String layoutArchetype,      // "bento-editorial", "sidebar-directory", "minimal-focus", "flagship-saas"
            String defaultThemePreset,
            String defaultSiteCode,
            String heroBadge,
            String heroTitle,
            String heroSubtitle,
            String heroImageUrl,
            String primaryCtaLabel,
            String primaryCtaSlug,
            String secondaryCtaLabel,
            String secondaryCtaSlug,
            String contactTitle,
            String contactSubtitle,
            String contactHours,
            List<String> pageTitles,
            List<FeatureItem> features,
            List<ContentSeed> contents
    ) {}

    private final Map<String, BlueprintDefinition> blueprints = new LinkedHashMap<>();

    public SiteBlueprintCatalog() {
        // ── CLÍNICAS Y SALUD (Top 3) ─────────────────────────────────────────
        register(new BlueprintDefinition(
                "clinic-boutique", "CLINICA", "Clínicas y Salud", 1,
                "Clínica Boutique & Estética",
                "Hero editorial luminoso, Bento de confianza, catálogo de tratamientos y agendamiento directo.",
                "bento-editorial", "clinical-teal", "clinica-boutique",
                "Atención Especializada · Certificación Clínica",
                "Cuidamos tu salud y tu sonrisa con precisión y calidez",
                "Diagnóstico digital, especialistas certificados y un espacio diseñado para que cada visita sea tranquila y transparente.",
                "/cms/demo-site/feature-solutions.png",
                "Agendar valoración", "contacto", "Ver tratamientos", "servicios",
                "Agenda tu cita hoy", "Valoración personalizada y seguimiento cercano.", "Lun – Sáb: 8:00 a.m. – 6:30 p.m.",
                List.of("Inicio", "Servicios", "Especialistas", "Contacto"),
                List.of(
                        new FeatureItem("15+", "Años de experiencia", "Equipo especialista con formación continua y protocolos seguros."),
                        new FeatureItem("100%", "Diagnóstico digital", "Imágenes de alta precisión para planes de tratamiento claros."),
                        new FeatureItem("4.9★", "Pacientes satisfechos", "Acompañamiento humano antes, durante y después de cada cita.")
                ),
                List.of(
                        new ContentSeed("estetica-rehabilitacion", "Estética y Rehabilitación", "tratamientos",
                                "Diseño de sonrisa natural, carillas y rehabilitación integral con materiales biocompatibles.",
                                "<p>Combinamos planificación digital 3D con técnicas mínimamente invasivas para lograr resultados armónicos y duraderos.</p>",
                                "/cms/demo-site/feature-solutions.png"),
                        new ContentSeed("ortodoncia-avanzada", "Ortodoncia Invisible y Funcional", "tratamientos",
                                "Alineadores transparentes y ortodoncia de precisión adaptada a cada etapa.",
                                "<p>Seguimiento periódico con escáner intraoral sin moldes incómodos y tiempos optimizados.</p>",
                                "/cms/demo-site/feature-design.png"),
                        new ContentSeed("prevencion-integral", "Prevención y Salud Integral", "bienestar",
                                "Controles periódicos, profilaxis avanzada y educación personalizada.",
                                "<p>La prevención temprana evita procedimientos complejos y mantiene tu bienestar a largo plazo.</p>",
                                "/cms/demo-site/feature-architecture.png")
                )
        ));

        register(new BlueprintDefinition(
                "clinic-medical", "CLINICA", "Clínicas y Salud", 2,
                "Centro Médico Multiespecialidad",
                "Directorio lateral de especialidades, horarios por sede, cuerpo médico y portal de pacientes.",
                "sidebar-directory", "emerald-fresh", "centro-medico",
                "Centro Médico Integral · Varias Especialidades",
                "Todas tus especialidades médicas en un solo lugar",
                "Consulta externa, ayudas diagnósticas y seguimiento clínico coordinado con historial centralizado.",
                "/cms/demo-site/feature-architecture.png",
                "Solicitar cita", "contacto", "Especialidades", "servicios",
                "Línea de citas y sedes", "Atención presencial y teleconsulta programada.", "Lun – Vie: 7:00 a.m. – 7:00 p.m.",
                List.of("Inicio", "Servicios", "Especialistas", "Contacto"),
                List.of(
                        new FeatureItem("12", "Especialidades", "Medicina general, odontología, pediatría y diagnóstico."),
                        new FeatureItem("24h", "Resultados en línea", "Acceso ágil a recomendaciones y control de citas."),
                        new FeatureItem("3", "Sedes conectadas", "Cobertura en puntos estratégicos con fácil acceso.")
                ),
                List.of(
                        new ContentSeed("consulta-especializada", "Consulta Externa Especializada", "especialidades",
                                "Evaluación clínica completa con especialistas de primer nivel.",
                                "<p>Citas puntuales, historia clínica integrada y plan de seguimiento claro para el paciente y su familia.</p>",
                                "/cms/demo-site/feature-solutions.png"),
                        new ContentSeed("laboratorio-diagnostico", "Laboratorio e Imágenes", "diagnostico",
                                "Exámenes de rutina y apoyo diagnóstico con entrega oportuna.",
                                "<p>Equipos calibrados bajo estándares de calidad clínica para decisiones médicas precisas.</p>",
                                "/cms/demo-site/feature-architecture.png"),
                        new ContentSeed("telemedicina", "Teleconsulta y Seguimiento", "servicios",
                                "Orientación médica remota para controles y lectura de exámenes.",
                                "<p>Conéctate desde casa con tu profesional tratante de forma segura.</p>",
                                "/cms/demo-site/feature-design.png")
                )
        ));

        register(new BlueprintDefinition(
                "clinic-minimal", "CLINICA", "Clínicas y Salud", 3,
                "Consultorio Moderno Minimal",
                "Estética ultra limpia tipo One Medical: foco total en claridad, confianza y reserva en 1 clic.",
                "minimal-focus", "rose-boutique", "consultorio-minimal",
                "Salud Moderna · Sin Filas ni Trámites",
                "Atención clínica simple, humana y sin esperas",
                "Reserva en minutos, recibe recordatorios claros y disfruta de un consultorio pensado alrededor de tu tiempo.",
                "/cms/demo-site/feature-design.png",
                "Reservar ahora", "contacto", "Cómo funciona", "servicios",
                "Reserva directa", "Escríbenos y confirmamos tu horario en minutos.", "Lun – Sáb: 8:30 a.m. – 6:00 p.m.",
                List.of("Inicio", "Servicios", "Preguntas", "Contacto"),
                List.of(
                        new FeatureItem("3 min", "Reserva rápida", "Elige tu servicio y confirma disponibilidad al instante."),
                        new FeatureItem("0", "Esperas innecesarias", "Agenda organizada para atenderte a la hora exacta."),
                        new FeatureItem("1:1", "Trato cercano", "Tiempo real de escucha y explicación clara de opciones.")
                ),
                List.of(
                        new ContentSeed("primera-visita", "Tu primera valoración paso a paso", "guia",
                                "Qué esperar en tu consulta inicial y cómo preparamos tu plan.",
                                "<p>Evaluamos tus objetivos, resolvemos todas tus dudas y te entregamos un presupuesto transparente.</p>",
                                "/cms/demo-site/feature-design.png"),
                        new ContentSeed("planes-bienestar", "Planes de cuidado continuo", "servicios",
                                "Seguimiento semestral y beneficios preferenciales para pacientes.",
                                "<p>Mantén tu salud al día con recordatorios automáticos y controles preventivos.</p>",
                                "/cms/demo-site/feature-solutions.png")
                )
        ));

        // ── MARKETPLACES Y CATÁLOGO (Top 3) ──────────────────────────────────
        register(new BlueprintDefinition(
                "marketplace-editorial", "MARKETPLACE", "Marketplaces y Catálogo", 1,
                "Storefront Editorial",
                "Hero de colección de alto impacto, Bento de beneficios y vitrina visual de productos.",
                "bento-editorial", "warm-terracotta", "storefront-editorial",
                "Nueva Colección · Envío Nacional",
                "Productos seleccionados con diseño y calidad garantizada",
                "Explora nuestro catálogo curado con disponibilidad en tiempo real, reseñas verificadas y compra segura.",
                "/cms/demo-site/feature-design.png",
                "Explorar catálogo", "catalogo", "Ofertas destacadas", "destacados",
                "Atención al comprador", "Asesoría personalizada antes y después de tu compra.", "Lun – Sáb: 9:00 a.m. – 8:00 p.m.",
                List.of("Inicio", "Catálogo", "Destacados", "Contacto"),
                List.of(
                        new FeatureItem("24-48h", "Envío rápido", "Despachos rastreables a todo el país con empaque protegido."),
                        new FeatureItem("100%", "Pago protegido", "Transacciones cifradas y garantía directa de satisfacción."),
                        new FeatureItem("+200", "Referencias activas", "Catálogo actualizado con fichas detalladas y stock real.")
                ),
                List.of(
                        new ContentSeed("coleccion-esencial", "Línea Esencial", "coleccion",
                                "Los productos más buscados con disponibilidad inmediata.",
                                "<p>Selección pensada para durar, con garantía directa y soporte local.</p>",
                                "/cms/demo-site/feature-design.png"),
                        new ContentSeed("edicion-profesional", "Edición Profesional", "destacados",
                                "Equipamiento y soluciones de alto desempeño para equipos exigentes.",
                                "<p>Calidad comprobada y precios preferenciales por volumen.</p>",
                                "/cms/demo-site/feature-architecture.png"),
                        new ContentSeed("kits-ahorro", "Paquetes y Combos", "ofertas",
                                "Combina productos complementarios con descuento especial.",
                                "<p>Ahorra hasta un 20% armando tu kit completo desde el catálogo.</p>",
                                "/cms/demo-site/feature-solutions.png")
                )
        ));

        register(new BlueprintDefinition(
                "marketplace-hub", "MARKETPLACE", "Marketplaces y Catálogo", 2,
                "Catálogo Multi-Vendedor / Hub",
                "Navegación lateral por categorías, vitrina central densa y módulo de aliados/vendedores.",
                "sidebar-directory", "modern-indigo", "marketplace-hub",
                "Marketplace Verificado · Multi-Categoría",
                "Conecta con los mejores proveedores y productos en un solo hub",
                "Compara opciones por categoría, descubre vendedores verificados y centraliza tus pedidos.",
                "/cms/demo-site/feature-architecture.png",
                "Ver categorías", "catalogo", "Ser aliado", "contacto",
                "¿Quieres vender aquí?", "Súmate como comercio aliado y publica tu catálogo.", "Soporte aliados: Lun – Vie 8am – 6pm",
                List.of("Inicio", "Catálogo", "Aliados", "Contacto"),
                List.of(
                        new FeatureItem("+50", "Comercios aliados", "Proveedores verificados con estándares de entrega."),
                        new FeatureItem("8", "Categorías clave", "Navegación estructurada para encontrar todo más rápido."),
                        new FeatureItem("100%", "Trazabilidad", "Soporte centralizado y políticas claras de devolución.")
                ),
                List.of(
                        new ContentSeed("tecnologia-oficina", "Tecnología y Productividad", "tecnologia",
                                "Dispositivos, accesorios y herramientas listas para despacho.",
                                "<p>Productos verificados con garantía oficial del fabricante.</p>",
                                "/cms/demo-site/feature-architecture.png"),
                        new ContentSeed("hogar-diseno", "Hogar y Diseño", "hogar",
                                "Piezas funcionales y estética contemporánea para cada espacio.",
                                "<p>Curaduría de marcas locales e internacionales.</p>",
                                "/cms/demo-site/feature-design.png")
                )
        ));

        register(new BlueprintDefinition(
                "marketplace-premium", "MARKETPLACE", "Marketplaces y Catálogo", 3,
                "Vitrina Premium / Servicios",
                "Look oscuro minimalista de alto contraste, ideal para productos estrella o servicios B2B.",
                "flagship-saas", "midnight-violet", "vitrina-premium",
                "Edición Premium · Cotización Directa",
                "Soluciones de alto valor presentadas con claridad",
                "Destaca tu oferta insignia con narrativa visual limpia, especificaciones técnicas y contacto comercial directo.",
                "/cms/demo-site/hero-demo.png",
                "Solicitar cotización", "contacto", "Ver portafolio", "catalogo",
                "Asesoría comercial", "Recibe una propuesta a la medida en menos de 24 horas.", "Lun – Vie: 8:00 a.m. – 6:00 p.m.",
                List.of("Inicio", "Catálogo", "Casos", "Contacto"),
                List.of(
                        new FeatureItem("A medida", "Planes flexibles", "Configuramos cada paquete según el tamaño de tu operación."),
                        new FeatureItem("<24h", "Respuesta comercial", "Equipo dedicado para acompañarte desde la cotización."),
                        new FeatureItem("SLA", "Respaldo garantizado", "Soporte prioritario y cumplimiento verificable.")
                ),
                List.of(
                        new ContentSeed("paquete-flagship", "Solución Flagship", "premium",
                                "Nuestro producto estrella con implementación asistida y soporte.",
                                "<p>Incluye puesta en marcha, capacitación y acompañamiento continuo.</p>",
                                "/cms/demo-site/hero-demo.png"),
                        new ContentSeed("paquete-escala", "Solución Enterprise", "premium",
                                "Arquitectura dedicada para organizaciones en expansión.",
                                "<p>Integraciones personalizadas, reportes avanzados y soporte 24/7.</p>",
                                "/cms/demo-site/feature-architecture.png")
                )
        ));

        // ── ACADÉMICOS Y EDUCACIÓN (Top 3) ───────────────────────────────────
        register(new BlueprintDefinition(
                "academic-campus", "ACADEMICO", "Académicos y Educación", 1,
                "Campus Digital / EdTech",
                "Hero aspiracional, métricas de impacto, catálogo de programas y acceso directo a inscripción.",
                "bento-editorial", "academic-royal", "academic-campus",
                "Inscripciones Abiertas · Modalidad Híbrida y Online",
                "Impulsa tu futuro con formación práctica y certificada",
                "Programas actualizados, mentores activos en la industria y una comunidad académica diseñada para aprender haciendo.",
                "/cms/demo-site/feature-solutions.png",
                "Inscribirme ahora", "contacto", "Ver programas", "programas",
                "Admisiones e informes", "Te orientamos para elegir el programa ideal para tu perfil.", "Lun – Sáb: 8:00 a.m. – 7:00 p.m.",
                List.of("Inicio", "Programas", "Comunidad", "Contacto"),
                List.of(
                        new FeatureItem("94%", "Empleabilidad", "Egresados aplicando lo aprendido en proyectos reales."),
                        new FeatureItem("+30", "Programas activos", "Rutas desde fundamentos hasta especialización avanzada."),
                        new FeatureItem("100%", "Certificación", "Credenciales verificables al completar cada ruta.")
                ),
                List.of(
                        new ContentSeed("diplomado-tecnologia", "Diplomado en Tecnología Aplicada", "programas",
                                "Aprende arquitectura, datos y desarrollo con proyectos guiados.",
                                "<p>12 semanas de práctica intensiva con mentorías en vivo y proyecto final de portafolio.</p>",
                                "/cms/demo-site/feature-architecture.png"),
                        new ContentSeed("ruta-liderazgo", "Programa de Liderazgo y Gestión", "programas",
                                "Herramientas modernas para dirigir equipos y proyectos de impacto.",
                                "<p>Casos reales, talleres aplicados y acompañamiento de directivos invitados.</p>",
                                "/cms/demo-site/feature-solutions.png"),
                        new ContentSeed("taller-practico", "Laboratorios y Bootcamps", "talleres",
                                "Inmersiones cortas enfocadas en habilidades de alta demanda.",
                                "<p>Aprende en grupos reducidos con retroalimentación directa.</p>",
                                "/cms/demo-site/feature-design.png")
                )
        ));

        register(new BlueprintDefinition(
                "academic-cohorts", "ACADEMICO", "Académicos y Educación", 2,
                "Academia de Cursos & Cohortes",
                "Enfoque en próxima cohorte, temario paso a paso y barra lateral con fechas de admisión.",
                "sidebar-directory", "midnight-violet", "academia-cohortes",
                "Próxima Cohorte · Cupos Limitados",
                "Aprende en vivo con cohortes guiadas y proyectos reales",
                "Combina sesiones en directo, comunidad privada y feedback personalizado de instructores.",
                "/cms/demo-site/feature-design.png",
                "Separar mi cupo", "contacto", "Ver temario", "programas",
                "Calendario de cohortes", "Inicios cada mes con grupos reducidos de 25 estudiantes.", "Sesiones en vivo: Mar y Jue 7pm",
                List.of("Inicio", "Programas", "Fechas", "Contacto"),
                List.of(
                        new FeatureItem("25", "Cupos por cohorte", "Acompañamiento cercano y revisión individual de entregas."),
                        new FeatureItem("8 sem", "Duración enfocada", "Ritmo práctico compatible con tu jornada laboral."),
                        new FeatureItem("Live", "Clases en directo", "Grabaciones disponibles y comunidad activa.")
                ),
                List.of(
                        new ContentSeed("cohorte-fundamentos", "Cohorte Fundamentos", "cohortes",
                                "Domina las bases con ejercicios semanales y mentoría.",
                                "<p>Ideal para dar el salto práctico con acompañamiento estructurado.</p>",
                                "/cms/demo-site/feature-design.png"),
                        new ContentSeed("cohorte-avanzada", "Cohorte Especialización", "cohortes",
                                "Resuelve retos reales de industria junto a mentores senior.",
                                "<p>Cierra con demo day y certificación avalada.</p>",
                                "/cms/demo-site/hero-demo.png")
                )
        ));

        register(new BlueprintDefinition(
                "academic-portal", "ACADEMICO", "Académicos y Educación", 3,
                "Portal Universitario / Institucional",
                "Estructura sobria institucional para facultades, investigación, noticias y acceso a estudiantes.",
                "minimal-focus", "corporate-gold", "portal-academico",
                "Institución Académica · Excelencia Formativa",
                "Conocimiento, investigación y formación al servicio de la sociedad",
                "Accede a nuestra oferta académica, publicaciones institucionales, calendario y servicios para estudiantes y docentes.",
                "/cms/demo-site/feature-solutions.png",
                "Admisiones", "contacto", "Oferta académica", "programas",
                "Secretaría Académica", "Atención a aspirantes, estudiantes y egresados.", "Lun – Vie: 8:00 a.m. – 5:30 p.m.",
                List.of("Inicio", "Programas", "Noticias", "Contacto"),
                List.of(
                        new FeatureItem("A+", "Calidad académica", "Programas respaldados por rigor metodológico y docentes investigadores."),
                        new FeatureItem("+2k", "Estudiantes activos", "Comunidad diversa en programas presenciales y virtuales."),
                        new FeatureItem("Red", "Convenios activos", "Alianzas con organizaciones y centros de práctica.")
                ),
                List.of(
                        new ContentSeed("calendario-academico", "Calendario Académico Vigente", "institucional",
                                "Fechas de matrícula, inicio de clases y periodos de evaluación.",
                                "<p>Consulta el cronograma oficial actualizado para el periodo actual.</p>",
                                "/cms/demo-site/feature-solutions.png"),
                        new ContentSeed("investigacion-innovacion", "Centros de Investigación", "investigacion",
                                "Proyectos aplicados, publicaciones y semilleros estudiantiles.",
                                "<p>Fomentamos el pensamiento crítico y la transferencia de conocimiento.</p>",
                                "/cms/demo-site/feature-architecture.png")
                )
        ));

        // ── EMPRESARIALES Y CORPORATIVOS (Top 3) ─────────────────────────────
        register(new BlueprintDefinition(
                "enterprise-saas", "EMPRESARIAL", "Empresariales y Corporativos", 1,
                "SaaS / Tech Flagship",
                "Hero cinematográfico oscuro, Bento de capacidades, arquitectura y CTA de demostración.",
                "flagship-saas", "modern-indigo", "enterprise-saas",
                "Plataforma Digital · Escalable y Modular",
                "Construye productos y portales modernos sin empezar desde cero",
                "Reúne gestión de contenidos, personalización visual, seguridad multi-tenant y flujos operativos sobre una arquitectura moderna.",
                "/cms/demo-site/hero-demo.png",
                "Explorar Plataforma", "plataforma", "Ver Soluciones", "soluciones",
                "¿Listo para comenzar?", "Solicita una demostración y lanza tu portal empresarial en minutos.", "Lun – Vie: 8:00 a.m. – 6:00 p.m.",
                List.of("Inicio", "Plataforma", "Soluciones", "Contacto"),
                List.of(
                        new FeatureItem("10x", "Velocidad de entrega", "Lanza nuevos sitios y experiencias digitales en una fracción del tiempo."),
                        new FeatureItem("100%", "Diseño personalizable", "Edita secciones, plantillas y paletas de colores directamente desde el panel."),
                        new FeatureItem("24/7", "Seguridad empresarial", "Control granular de roles, autenticación reforzada y aislamiento por instancia.")
                ),
                List.of(
                        new ContentSeed("arquitectura-modular", "Arquitectura Modular", "plataforma",
                                "Separación limpia entre la base tecnológica y las extensiones de cada negocio.",
                                "<p>Diseña y despliega módulos independientes manteniendo una plataforma estable y fácil de evolucionar.</p>",
                                "/cms/demo-site/feature-architecture.png"),
                        new ContentSeed("constructor-visual", "Constructor Visual y Plantillas", "cms",
                                "Componentes arrastrables en vivo con temas configurables.",
                                "<p>Cambia la paleta de colores o el diseño de cada sección sin necesidad de nuevos despliegues.</p>",
                                "/cms/demo-site/feature-design.png"),
                        new ContentSeed("verticales-negocio", "Soluciones por Industria", "soluciones",
                                "Clínicas, marketplaces, academias y grupos corporativos sobre una base flexible.",
                                "<p>Reutiliza seguridad, usuarios y gestión de contenidos mientras te enfocas en la propuesta única de tu negocio.</p>",
                                "/cms/demo-site/feature-solutions.png")
                )
        ));

        register(new BlueprintDefinition(
                "enterprise-corporate", "EMPRESARIAL", "Empresariales y Corporativos", 2,
                "Firma / Grupo Corporativo",
                "Estética ejecutiva sobria con acentos dorados, líneas de negocio y contacto institucional.",
                "bento-editorial", "corporate-gold", "grupo-corporativo",
                "Grupo Empresarial · Solidez y Visión",
                "Impulsamos proyectos estratégicos con excelencia operativa",
                "Acompañamos a organizaciones e inversionistas con gestión transparente, unidades de negocio especializadas y visión de largo plazo.",
                "/cms/demo-site/feature-solutions.png",
                "Contactar al grupo", "contacto", "Líneas de negocio", "soluciones",
                "Relación institucional", "Conversemos sobre alianzas, proyectos y oportunidades.", "Lun – Vie: 8:00 a.m. – 6:00 p.m.",
                List.of("Inicio", "Nosotros", "Soluciones", "Contacto"),
                List.of(
                        new FeatureItem("+10", "Años de trayectoria", "Experiencia consolidada gestionando operaciones y activos."),
                        new FeatureItem("4", "Unidades estratégicas", "Portafolio diversificado con gobierno corporativo claro."),
                        new FeatureItem("360°", "Gestión integral", "Acompañamiento financiero, legal y operativo.")
                ),
                List.of(
                        new ContentSeed("gestion-estrategica", "Gestión Estratégica y Operaciones", "soluciones",
                                "Estructuración y dirección de iniciativas empresariales sostenibles.",
                                "<p>Aplicamos indicadores claros y control operativo para maximizar el valor de cada proyecto.</p>",
                                "/cms/demo-site/feature-solutions.png"),
                        new ContentSeed("alianzas-inversion", "Alianzas e Inversión", "corporativo",
                                "Conectamos capital, talento y oportunidades de crecimiento.",
                                "<p>Evaluación rigurosa y relaciones comerciales basadas en confianza.</p>",
                                "/cms/demo-site/feature-architecture.png")
                )
        ));

        register(new BlueprintDefinition(
                "enterprise-agency", "EMPRESARIAL", "Empresariales y Corporativos", 3,
                "Agencia / Consultora Moderna",
                "Tipografía bold, metodología clara, portafolio de casos de éxito y diagnóstico inicial.",
                "minimal-focus", "emerald-fresh", "agencia-consultora",
                "Consultoría & Transformación Digital",
                "Convertimos estrategia en productos y crecimiento medible",
                "Diseñamos experiencias digitales, procesos ágiles y plataformas tecnológicas alineadas con tus metas comerciales.",
                "/cms/demo-site/feature-design.png",
                "Agendar diagnóstico", "contacto", "Ver casos", "soluciones",
                "Hablemos de tu reto", "Sesión inicial de diagnóstico sin costo para mapear oportunidades.", "Lun – Vie: 8:30 a.m. – 6:00 p.m.",
                List.of("Inicio", "Metodología", "Soluciones", "Contacto"),
                List.of(
                        new FeatureItem("3x", "Velocidad de entrega", "Sprints enfocados en resultados visibles desde la primera semana."),
                        new FeatureItem("+40", "Proyectos lanzados", "Experiencia real en sectores de servicios, salud y tecnología."),
                        new FeatureItem("ROI", "Foco en impacto", "Cada decisión respaldada por métricas claras de negocio.")
                ),
                List.of(
                        new ContentSeed("diagnostico-digital", "Diagnóstico y Hoja de Ruta", "metodologia",
                                "Identificamos cuellos de botella y priorizamos iniciativas de alto retorno.",
                                "<p>En dos semanas entregamos un plan accionable con arquitectura, tiempos y presupuesto.</p>",
                                "/cms/demo-site/feature-design.png"),
                        new ContentSeed("implementacion-agil", "Implementación y Escalamiento", "soluciones",
                                "Construimos junto a tu equipo para dejar capacidad instalada.",
                                "<p>Transferencia de conocimiento, documentación y soporte post-lanzamiento.</p>",
                                "/cms/demo-site/hero-demo.png")
                )
        ));
    }

    private void register(BlueprintDefinition def) {
        blueprints.put(def.id(), def);
    }

    public List<BlueprintDefinition> findAll() {
        return List.copyOf(blueprints.values());
    }

    public List<BlueprintDefinition> findByVertical(String vertical) {
        if (vertical == null || vertical.isBlank() || "ALL".equalsIgnoreCase(vertical)) {
            return findAll();
        }
        return blueprints.values().stream()
                .filter(b -> b.vertical().equalsIgnoreCase(vertical.trim()))
                .toList();
    }

    public Optional<BlueprintDefinition> findById(String id) {
        if (id == null) return Optional.empty();
        return Optional.ofNullable(blueprints.get(id.trim().toLowerCase()));
    }
}
