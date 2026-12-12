# Cumplimiento de Twelve-Factor App — AulaReserv

Este documento detalla cómo **AulaReserv** implementa cada uno de los **12 factores** de la metodología [Twelve-Factor App](https://12factor.net/) sobre el stack **JHipster (Spring Boot + Angular PWA), PostgreSQL, ELK y GitHub Actions**.

---

## 1. Mapeo Detallado de los 12 Factores

### Factor I — Codebase (Código Base)

> _Un único código base bajo control de versiones, múltiples despliegues._

- **Aplicación en AulaReserv**: Todo el proyecto (backend Spring Boot, frontend Angular PWA, definiciones Liquibase, configuración de Playwright y workflows de GitHub Actions) reside en un único repositorio Git.
- **Regla**: Los distintos ambientes (`dev`, `ci`, `staging`, `prod`) se despliegan desde el mismo código base cambiando únicamente configuración externa, nunca manteniendo ramas divergentes por ambiente.

### Factor II — Dependencies (Dependencias)

> _Declarar y aislar explícitamente las dependencias._

- **Aplicación en AulaReserv**:
  - Backend: Declaradas explícitamente en `pom.xml` (**Maven**, `ADR-08` aprobado) con wrapper versionado (`./mvnw`) y verificación de versiones (`maven-enforcer-plugin`) sobre Java 21 LTS.
  - Frontend y Playwright: Declaradas en `package.json` con lockfile estricto (`package-lock.json`), restricción `engines.node >= 22.15.0` e instalación reproducible mediante `npm ci`.
  - Empaquetado OCI reproducible soportado mediante `jib-maven-plugin` (`npm run java:docker:prod`) y JAR ejecutable autocontenido (`./mvnw package -Pprod`).

### Factor III — Config (Configuración)

> _Almacenar la configuración en el entorno._

- **Aplicación en AulaReserv**:
  - Todo valor que varía entre despliegues (URL y credenciales de PostgreSQL, secreto JWT, orígenes CORS, parámetros de reglas de negocio, zona horaria institucional, URL de collector ELK) se inyecta mediante **variables de entorno** que Spring Boot enlaza automáticamente (`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET`, `AULARESERV_TIMEZONE`, etc.).
  - Los archivos `application.yml` y `application-prod.yml` contienen únicamente valores por defecto seguros no sensibles y referencias `${ENV_VAR:...}`.
  - **Consideración Frontend Angular**: Al servirse como monolito integrado en Spring Boot o mediante contenedor Nginx, el frontend consume la API en el mismo origen relativo (`/api`), evitando acoplar URLs de entorno en tiempo de compilación; cualquier configuración pública de UI que varíe por ambiente puede servirse vía endpoint público o archivo de configuración inyectado en arranque del contenedor.

### Factor IV — Backing Services (Servicios de Respaldo)

> _Tratar los servicios de respaldo como recursos adjuntos._

- **Aplicación en AulaReserv**:
  - **PostgreSQL** (persistencia transaccional) y el stack **ELK** (ingesta/almacenamiento de logs) son tratados como servicios adjuntos intercambiables mediante configuración externa (URL/host/puerto/credenciales).
  - Cambiar una instancia local de PostgreSQL en Docker por un PostgreSQL administrado en la nube no requiere ningún cambio en el código de AulaReserv.

### Factor V — Build, Release, Run (Construir, Liberar, Ejecutar)

> _Separar estrictamente las etapas de build y ejecución._

- **Aplicación en AulaReserv**:
  1. **Build**: En `.github/workflows/ci.yml` (`build-prod`), `npm run webapp:prod` y `./mvnw package -Pprod` generan un artefacto inmutable (`target/aula-reserv-0.0.1-SNAPSHOT.jar`) con el bundle Angular PWA embebido.
  2. **Release**: El job `e2e-tests` (y cualquier despliegue futuro) descarga ese mismo JAR inmutable y le inyecta únicamente variables de entorno (`SPRING_PROFILES_ACTIVE`, `E2E_DATASOURCE_*`, `JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET`).
  3. **Run**: `e2e/start-e2e-server.sh` ejecuta directamente `java -jar "${E2E_JAR_PATH}"` sin recompilar código ni activos en tiempo de ejecución.

### Factor VI — Processes (Procesos)

> _Ejecutar la aplicación como uno o más procesos sin estado (stateless)._

- **Aplicación en AulaReserv**:
  - El backend Spring Boot es completamente **stateless** (sesión basada en JWT según `ADR-01` y cero almacenamiento de estado de usuario o archivos temporales persistentes en el filesystem local del contenedor).
  - Todo estado persistente (`User`, `Space`, `Reservation`) reside exclusivamente en PostgreSQL.
  - No se requieren _sticky sessions_ en balanceadores de carga.

### Factor VII — Port Binding (Asignación de Puertos)

> _Exportar servicios mediante asignación de puertos._

- **Aplicación en AulaReserv**:
  - Spring Boot se ejecuta de forma autocontenida con servidor embebido (Tomcat/Undertow), escuchando en el puerto configurado por la variable de entorno `SERVER_PORT` (por defecto `8080`), sin depender de un servidor de aplicaciones externo preinstalado.

### Factor VIII — Concurrency (Concurrencia)

> _Escalar mediante el modelo de procesos._

- **Aplicación en AulaReserv**:
  - Al ser un proceso stateless autocontenido, AulaReserv puede escalar horizontalmente añadiendo réplicas del contenedor detrás de un balanceador de carga.
  - La concurrencia crítica de reservas sobre un mismo espacio está protegida a nivel de base de datos PostgreSQL (bloqueo pesimista + restricción `EXCLUDE USING gist`, `ADR-04`), garantizando consistencia incluso con múltiples réplicas simultáneas.

### Factor IX — Disposability (Descartabilidad)

> _Maximizar la robustez con inicio rápido y apagado elegante._

- **Aplicación en AulaReserv**:
  - **Graceful Shutdown**: Configurado en Spring Boot (`server.shutdown=graceful` y `spring.lifecycle.timeout-per-shutdown-phase`) para completar peticiones HTTP y transacciones activas en curso al recibir `SIGTERM` antes de cerrar el pool HikariCP.
  - **Health Probes**: Exposición de endpoints de Spring Boot Actuator (`/management/health/liveness` y `/management/health/readiness`) para orquestadores de contenedores.
  - Arranque optimizado y tolerancia a reinicios limpios sin dejar reservas a medio crear (atomicidad transaccional ACID).

### Factor X — Dev/Prod Parity (Paridad entre Desarrollo y Producción)

> _Mantener desarrollo, staging y producción lo más parecidos posible._

- **Aplicación en AulaReserv**:
  - **Mismo motor de base de datos en todos los ambientes**: PostgreSQL en desarrollo local (Docker Compose), en CI/tests de integración (Testcontainers PostgreSQL) y en producción. **Prohibido** usar H2 en memoria para validar lógica de persistencia o restricciones de PostgreSQL.
  - **Mismas migraciones**: Liquibase ejecuta exactamente los mismos changesets en todos los ambientes.
  - **Stack ELK reproducible**: Levantable localmente vía Docker Compose con configuración equivalente a entornos superiores.

### Factor XI — Logs (Registros)

> _Tratar los logs como flujos de eventos._

- **Aplicación en AulaReserv**:
  - Spring Boot escribe logs estructurados en formato **JSON** exclusivamente hacia `stdout` (salida estándar).
  - La aplicación **no gestiona** rotación de archivos en disco ni acopla lógica de almacenamiento local de logs.
  - El entorno de ejecución (Docker logging driver / Filebeat / Logstash) recolecta ese flujo de eventos y lo envía a Elasticsearch para análisis en Kibana (`ADR-07`).

### Factor XII — Admin Processes (Procesos de Administración)

> _Ejecutar tareas de administración/gestión como procesos puntuales (one-off)._

- **Aplicación en AulaReserv**:
  - Las migraciones de esquema se ejecutan de forma versionada y controlada mediante **Liquibase** usando el mismo código base y configuración del release.
  - Cargas iniciales de datos (roles en `jhi_authority`, usuario administrador inicial o catálogo base de espacios de prueba) se gestionan mediante changesets controlados por contexto Liquibase (`dev`, `prod`) o comandos puntuales reproducibles, nunca mediante scripts manuales ad-hoc sobre la base de producción.

---

## 2. Checklist de Verificación Twelve-Factor (Evidencia Real en Código)

|  #   | Factor              | Evidencia Verificada en el Repositorio                                                                                                                                             | Estado Real |
| :--: | ------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------- |
|  I   | Codebase            | Repositorio Git único con backend, frontend PWA, Liquibase, E2E, ELK y `.github/workflows/ci.yml`                                                                                  | Cumplido    |
|  II  | Dependencies        | `pom.xml`, `./mvnw`, `maven-enforcer-plugin`, `package.json`, `package-lock.json`, `npm ci`                                                                                        | Cumplido    |
| III  | Config              | `.env.example`, `.gitignore` (`.env`), `${ENV_VAR}` en `application.yml`, `application-prod.yml`, `application-e2e.yml`, `postgresql.yml` y `elk.yml`                              | Cumplido    |
|  IV  | Backing Services    | PostgreSQL (`SPRING_DATASOURCE_URL`) y ELK (`src/main/docker/elk.yml` totalmente desacoplado) intercambiables sin cambios de código                                                | Cumplido    |
|  V   | Build, Release, Run | Job `build-prod` genera `target/aula-reserv-0.0.1-SNAPSHOT.jar` inmutable; job `e2e-tests` lo ejecuta vía `E2E_JAR_PATH` sin recompilar                                            | Cumplido    |
|  VI  | Processes           | `SessionCreationPolicy.STATELESS` con JWT (`SecurityConfiguration.java`), cero estado de sesión en disco                                                                           | Cumplido    |
| VII  | Port Binding        | Undertow embebido escuchando en `${SERVER_PORT:8080}` (`application-prod.yml`) / `${E2E_SERVER_PORT:8081}` (`application-e2e.yml`)                                                 | Cumplido    |
| VIII | Concurrency         | `@Lock(PESSIMISTIC_WRITE)` sobre `Space` + `ex_reservation_no_overlap` (`EXCLUDE USING gist`) verificado con 10 hilos concurrentes en `ReservationResourceIT`                      | Cumplido    |
|  IX  | Disposability       | `server.shutdown: graceful` (`application-prod.yml`), `spring.lifecycle.timeout-per-shutdown-phase: 30s` y probes `/management/health/liveness` + `/readiness` (`application.yml`) | Cumplido    |
|  X   | Dev/Prod Parity     | PostgreSQL `17.4` en `postgresql.yml`, `postgresql-e2e.yml`, Testcontainers (`AbstractPostgreSqlContainer`) y CI `services.postgres`; cero H2                                      | Cumplido    |
|  XI  | Logs                | `LoggingConfiguration.java` (`logstash-logback-encoder:8.1`) emite JSON a `stdout`; `elk.yml` recolecta vía Filebeat → Logstash → Elasticsearch → Kibana                           | Cumplido    |
| XII  | Admin Processes     | Migraciones y seeds versionados en Liquibase (`src/main/resources/config/liquibase/master.xml` con contextos `prod`, `dev`, `test`)                                                | Cumplido    |
