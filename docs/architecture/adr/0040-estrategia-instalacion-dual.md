# ADR-0040: Estrategia de Instalación Dual - Contenedores vs Paquete Único

## Estado

Aceptado

## Fecha

2024

## Contexto

BlockTics debe adaptarse tanto a proyectos pequeños como empresariales. Necesitamos ofrecer dos opciones de instalación:

1. **Instalación con Contenedores**: Docker/Docker Compose (para proyectos empresariales o cuando se requiera separación de servicios)
2. **Instalación con Paquete Único**: Un solo ejecutable (JAR) que incluye todo (para proyectos pequeños o cuando se requiera simplicidad)

Requisitos:
- Dos opciones de instalación claras
- Panel de instalación que permita elegir entre ambas opciones
- Simplificación para proyectos pequeños
- Flexibilidad para proyectos empresariales
- Configuración automática en ambos casos

## Decisión

Implementar **estrategia de instalación dual** que permite elegir entre instalación con contenedores (Docker Compose) o instalación con paquete único (Spring Boot ejecutable JAR), con panel de instalación que guía al usuario en la elección.

### Opciones de Instalación

#### 1. Instalación con Contenedores (Docker Compose)

**Características:**
- Múltiples contenedores Docker (separación de servicios)
- Core Service en contenedor separado
- Base de datos en contenedor separado
- Redis en contenedor separado
- OpenSearch en contenedor separado
- Keycloak en contenedor separado
- API Gateway en contenedor separado
- Frontend en contenedor separado

**Ventajas:**
- Separación de servicios
- Escalabilidad independiente
- Aislamiento de fallos
- Fácil despliegue en producción
- Compatible con orquestación (Kubernetes)

**Desventajas:**
- Más recursos (múltiples contenedores)
- Más complejo de gestionar
- Requiere Docker instalado

**Casos de Uso:**
- Proyectos empresariales
- Producción con alta carga
- Cuando se requiere escalabilidad
- Cuando se requiere separación de servicios

#### 2. Instalación con Paquete Único (Spring Boot Executable JAR)

**Características:**
- Un solo archivo JAR ejecutable
- Incluye todo: Backend + Base de datos embebida (H2/HSQLDB) + Redis embebido
- Frontend embebido (servido desde el JAR)
- Keycloak embebido (modo embedded)
- Configuración simplificada

**Ventajas:**
- Simplicidad máxima
- Un solo archivo
- Instalación rápida
- Requiere menos recursos
- No requiere Docker

**Desventajas:**
- Menos escalable
- Servicios embebidos (no separados)
- Base de datos embebida (no para producción grande)

**Casos de Uso:**
- Proyectos pequeños
- Desarrollo local
- Demos y pruebas
- Instalaciones rápidas
- Cuando no se requiere alta escalabilidad

### Panel de Instalación

**Wizard de Instalación:**
```javascript
class InstallationWizard {
    constructor() {
        this.steps = [
            'welcome',
            'installation-type', // Elegir tipo de instalación
            'database', // Configuración de BD
            'keycloak', // Configuración de Keycloak
            'admin-user', // Usuario administrador
            'review', // Revisión
            'install' // Instalación
        ];
        this.currentStep = 0;
        this.config = {
            installationType: null, // 'containers' o 'package'
            database: {},
            keycloak: {},
            adminUser: {}
        };
    }
    
    async renderStep(step) {
        switch (step) {
            case 'installation-type':
                return this.renderInstallationTypeStep();
            case 'database':
                return this.renderDatabaseStep();
            // ... otros pasos
        }
    }
    
    renderInstallationTypeStep() {
        return `
            <div class="installation-type-selection">
                <h2>Selecciona el Tipo de Instalación</h2>
                
                <div class="installation-options">
                    <div class="option-card" data-type="containers">
                        <h3>Instalación con Contenedores</h3>
                        <p>Recomendado para proyectos empresariales</p>
                        <ul>
                            <li>✅ Múltiples contenedores Docker</li>
                            <li>✅ Separación de servicios</li>
                            <li>✅ Escalabilidad independiente</li>
                            <li>✅ Aislamiento de fallos</li>
                            <li>✅ Ideal para producción</li>
                        </ul>
                        <p class="requirement">Requiere: Docker instalado</p>
                    </div>
                    
                    <div class="option-card" data-type="package">
                        <h3>Instalación con Paquete Único</h3>
                        <p>Recomendado para proyectos pequeños</p>
                        <ul>
                            <li>✅ Un solo archivo JAR</li>
                            <li>✅ Instalación rápida</li>
                            <li>✅ Configuración simplificada</li>
                            <li>✅ Menos recursos</li>
                            <li>✅ Ideal para desarrollo y pequeños proyectos</li>
                        </ul>
                        <p class="requirement">Requiere: Java 25+ instalado</p>
                    </div>
                </div>
                
                <button onclick="selectInstallationType()">Continuar</button>
            </div>
        `;
    }
    
    selectInstallationType(type) {
        this.config.installationType = type;
        this.nextStep();
    }
}
```

### Configuración según Tipo de Instalación

#### 1. Instalación con Contenedores

**Docker Compose:**
```yaml
version: '3.8'

services:
  postgres:
    image: postgres:15
    environment:
      POSTGRES_DB: blocktics
      POSTGRES_USER: blocktics
      POSTGRES_PASSWORD: ${DB_PASSWORD}
    volumes:
      - postgres-data:/var/lib/postgresql/data
    ports:
      - "5432:5432"

  redis:
    image: redis:7-alpine
    volumes:
      - redis-data:/data
    ports:
      - "6379:6379"

  opensearch:
    image: opensearchproject/opensearch:latest
    environment:
      - discovery.type=single-node
      - "OPENSEARCH_JAVA_OPTS=-Xms512m -Xmx512m"
    volumes:
      - opensearch-data:/usr/share/opensearch/data
    ports:
      - "9200:9200"

  keycloak:
    image: quay.io/keycloak/keycloak:latest
    environment:
      KEYCLOAK_ADMIN: admin
      KEYCLOAK_ADMIN_PASSWORD: ${KEYCLOAK_ADMIN_PASSWORD}
      KC_DB: postgres
      KC_DB_URL: jdbc:postgresql://postgres:5432/keycloak
      KC_DB_USERNAME: keycloak
      KC_DB_PASSWORD: ${KEYCLOAK_DB_PASSWORD}
    depends_on:
      - postgres
    ports:
      - "8080:8080"
    command: start

  api-gateway:
    build: ./api-gateway
    environment:
      SPRING_PROFILES_ACTIVE: docker
      KEYCLOAK_SERVER_URL: http://keycloak:8080
      DATABASE_URL: jdbc:postgresql://postgres:5432/blocktics
      REDIS_HOST: redis
      OPENSEARCH_URL: http://opensearch:9200
    depends_on:
      - postgres
      - redis
      - opensearch
      - keycloak
    ports:
      - "8081:8081"

  core-service:
    build: ./core
    environment:
      SPRING_PROFILES_ACTIVE: docker
      DATABASE_URL: jdbc:postgresql://postgres:5432/blocktics
      REDIS_HOST: redis
      OPENSEARCH_URL: http://opensearch:9200
      KEYCLOAK_SERVER_URL: http://keycloak:8080
    depends_on:
      - postgres
      - redis
      - opensearch
      - keycloak
    ports:
      - "8082:8082"

  frontend:
    build: ./frontend
    ports:
      - "3000:3000"
    depends_on:
      - api-gateway

volumes:
  postgres-data:
  redis-data:
  opensearch-data:
```

**Script de Instalación:**
```bash
#!/bin/bash
# install-containers.sh

echo "Instalando BlockTics con contenedores..."

# Verificar Docker
if ! command -v docker &> /dev/null; then
    echo "Error: Docker no está instalado"
    exit 1
fi

# Crear .env desde configuración del wizard
cat > .env << EOF
DB_PASSWORD=${DB_PASSWORD}
KEYCLOAK_ADMIN_PASSWORD=${KEYCLOAK_ADMIN_PASSWORD}
KEYCLOAK_DB_PASSWORD=${KEYCLOAK_DB_PASSWORD}
EOF

# Iniciar contenedores
docker-compose up -d

# Esperar a que servicios estén listos
echo "Esperando a que servicios estén listos..."
sleep 30

# Configurar Keycloak automáticamente
curl -X POST http://localhost:8081/api/v1/install/setup-keycloak \
  -H "Content-Type: application/json" \
  -d '{
    "adminUsername": "'${ADMIN_USERNAME}'",
    "adminEmail": "'${ADMIN_EMAIL}'",
    "adminPassword": "'${ADMIN_PASSWORD}'"
  }'

echo "Instalación completada!"
echo "Accede a: http://localhost:3000"
```

#### 2. Instalación con Paquete Único

**Spring Boot Executable JAR:**
```java
@SpringBootApplication
public class BlockTicsApplication {
    
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(BlockTicsApplication.class);
        
        // Configuración para modo embebido
        app.setAdditionalProfiles("embedded");
        
        app.run(args);
    }
}
```

**Configuración Embebida:**
```yaml
# application-embedded.yml
spring:
  profiles:
    active: embedded
  
  # Base de datos embebida (H2 para desarrollo, puede cambiar a PostgreSQL externa)
  datasource:
    url: jdbc:h2:file:./data/blocktics
    driver-class-name: org.h2.Driver
    username: sa
    password: 
  
  # Redis embebido (usar Redis en memoria o externo)
  redis:
    host: localhost
    port: 6379
    # O usar Redis en memoria (no recomendado para producción)
    # embedded: true
  
  # Keycloak embebido
  keycloak:
    embedded:
      enabled: true
      realm: blocktics
      admin-user: admin
      admin-password: ${ADMIN_PASSWORD}
  
  # Frontend embebido
  web:
    resources:
      static-locations: classpath:/static/
  
  # Servidor embebido
server:
  port: 8080
  context-path: /
```

**Estructura del JAR:**
```
blocktics-standalone.jar
├── META-INF/
├── BOOT-INF/
│   ├── classes/
│   │   ├── application.yml (configuración)
│   │   ├── static/ (frontend embebido)
│   │   └── templates/
│   └── lib/ (dependencias)
└── Spring Boot Launcher
```

**Script de Instalación:**
```bash
#!/bin/bash
# install-package.sh

echo "Instalando BlockTics como paquete único..."

# Verificar Java
if ! command -v java &> /dev/null; then
    echo "Error: Java no está instalado"
    exit 1
fi

# Crear directorio de datos
mkdir -p ./data

# Crear archivo de configuración
cat > application.properties << EOF
spring.datasource.url=jdbc:h2:file:./data/blocktics
spring.datasource.username=sa
spring.datasource.password=
keycloak.embedded.enabled=true
keycloak.embedded.admin-user=${ADMIN_USERNAME}
keycloak.embedded.admin-password=${ADMIN_PASSWORD}
EOF

# Ejecutar JAR
java -jar blocktics-standalone.jar \
  --spring.config.location=./application.properties

echo "Instalación completada!"
echo "Accede a: http://localhost:8080"
```

### Panel de Instalación Unificado

**Flujo de Instalación:**
```javascript
class UnifiedInstallationWizard {
    async start() {
        // Paso 1: Bienvenida
        await this.showWelcome();
        
        // Paso 2: Seleccionar tipo de instalación
        const installationType = await this.selectInstallationType();
        
        if (installationType === 'containers') {
            await this.installWithContainers();
        } else {
            await this.installWithPackage();
        }
    }
    
    async installWithContainers() {
        // Paso 1: Verificar Docker
        if (!await this.checkDocker()) {
            this.showError('Docker no está instalado');
            return;
        }
        
        // Paso 2: Configurar base de datos
        const dbConfig = await this.configureDatabase();
        
        // Paso 3: Configurar Keycloak
        const keycloakConfig = await this.configureKeycloak();
        
        // Paso 4: Usuario administrador
        const adminUser = await this.configureAdminUser();
        
        // Paso 5: Revisión
        const review = await this.reviewConfiguration({
            installationType: 'containers',
            database: dbConfig,
            keycloak: keycloakConfig,
            adminUser: adminUser
        });
        
        // Paso 6: Instalación
        await this.executeContainerInstallation(review);
    }
    
    async installWithPackage() {
        // Paso 1: Verificar Java
        if (!await this.checkJava()) {
            this.showError('Java no está instalado');
            return;
        }
        
        // Paso 2: Configurar base de datos (embebida o externa)
        const dbConfig = await this.configureDatabase('embedded');
        
        // Paso 3: Configurar Keycloak (embebido)
        const keycloakConfig = await this.configureKeycloak('embedded');
        
        // Paso 4: Usuario administrador
        const adminUser = await this.configureAdminUser();
        
        // Paso 5: Revisión
        const review = await this.reviewConfiguration({
            installationType: 'package',
            database: dbConfig,
            keycloak: keycloakConfig,
            adminUser: adminUser
        });
        
        // Paso 6: Instalación
        await this.executePackageInstallation(review);
    }
    
    async executeContainerInstallation(config) {
        // Generar docker-compose.yml
        const dockerCompose = this.generateDockerCompose(config);
        await this.saveFile('docker-compose.yml', dockerCompose);
        
        // Generar .env
        const env = this.generateEnvFile(config);
        await this.saveFile('.env', env);
        
        // Ejecutar instalación
        await this.runCommand('docker-compose up -d');
        
        // Configurar Keycloak automáticamente
        await this.configureKeycloakAutomatically(config);
    }
    
    async executePackageInstallation(config) {
        // Generar application.properties
        const properties = this.generatePropertiesFile(config);
        await this.saveFile('application.properties', properties);
        
        // Descargar JAR si no existe
        if (!await this.checkJarExists()) {
            await this.downloadJar();
        }
        
        // Ejecutar instalación
        await this.runCommand('java -jar blocktics-standalone.jar');
    }
}
```

### Migración entre Tipos

**De Paquete Único a Contenedores:**
```java
@Service
public class InstallationMigrationService {
    
    /**
     * Migrar de instalación de paquete único a contenedores
     */
    public void migrateToContainers(UUID instanceId) {
        // 1. Exportar datos de base de datos embebida
        exportEmbeddedDatabase();
        
        // 2. Crear docker-compose.yml
        generateDockerCompose();
        
        // 3. Importar datos a PostgreSQL
        importToPostgreSQL();
        
        // 4. Migrar configuración de Keycloak
        migrateKeycloakConfig();
        
        // 5. Iniciar contenedores
        startContainers();
    }
}
```

### Configuración Híbrida

**Opción Intermedia:**
- Backend en contenedor
- Base de datos externa (PostgreSQL)
- Redis externo
- Frontend embebido en backend
- Keycloak embebido o externo

**Casos de Uso:**
- Desarrollo local con BD externa
- Producción pequeña con servicios externos
- Migración gradual a contenedores

## Consecuencias

### Positivas
- **Flexibilidad**: Dos opciones según necesidades
- **Simplicidad**: Paquete único para proyectos pequeños
- **Escalabilidad**: Contenedores para proyectos empresariales
- **Adaptabilidad**: Se adapta a diferentes tamaños de proyecto

### Negativas
- **Complejidad**: Mantener dos tipos de instalación
- **Testing**: Más casos de prueba
- **Documentación**: Documentar ambos tipos

### Mitigaciones
- Panel de instalación unificado que guía al usuario
- Scripts de instalación automatizados
- Documentación clara de cada opción
- Tests automatizados para ambos tipos

## Implementación

### Estructura de Proyecto

```
blocktics/
├── docker/
│   ├── docker-compose.yml
│   ├── docker-compose.prod.yml
│   └── Dockerfile.*
├── core/
│   └── src/main/java/
│       └── BlockTicsApplication.java
├── frontend/
│   └── dist/ (compilado para embebido)
├── installer/
│   ├── web/ (panel de instalación)
│   ├── scripts/
│   │   ├── install-containers.sh
│   │   └── install-package.sh
│   └── jar/ (generar JAR standalone)
└── docs/
    └── installation/
        ├── containers.md
        └── package.md
```

### Generación del JAR Standalone

**Maven:**
```xml
<build>
    <plugins>
        <plugin>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-maven-plugin</artifactId>
            <configuration>
                <executable>true</executable>
                <includeSystemScope>true</includeSystemScope>
            </configuration>
        </plugin>
    </plugins>
</build>
```

**Gradle:**
```gradle
bootJar {
    archiveBaseName = 'blocktics-standalone'
    archiveVersion = '1.0.0'
    executable = true
}
```

## Notas

- Panel de instalación unificado que detecta el tipo de instalación
- Scripts de instalación automatizados para ambos tipos
- Documentación clara de cuándo usar cada tipo
- Migración posible entre tipos de instalación
- Configuración híbrida opcional

