# Arquitectura del Sistema — AulaReserv

## 1. Visión Arquitectónica

**AulaReserv** se diseña como un **monolito modular generado con JHipster** compuesto por un frontend **Angular PWA** y un backend **Spring Boot** respaldado por **PostgreSQL**, preparado para operación cloud-native bajo los principios de **Twelve-Factor App** y observabilidad centralizada con **ELK Stack**.

### Justificación del Estilo Arquitectónico

- **Monolito modular vs. Microservicios**: El dominio se concentra en tres entidades fuertemente relacionadas (`User`, `Space`, `Reservation`) que requieren consistencia transaccional ACID inmediata (prevención de solapamientos). Un monolito modular JHipster evita sobrecarga distribuida innecesaria, simplifica CI/CD y Playwright E2E, y permite escalar horizontalmente instancias stateless detrás de un balanceador de carga.
- **Reutilización de JHipster `User`**: Se aprovecha la infraestructura probada de JHipster para autenticación, hashing de contraseñas, administración de usuarios, Liquibase, OpenAPI/Swagger, RFC 7807 Problem Details y Actuator, reduciendo superficie de error.

---

## 2. Diagrama de Contexto y Contenedores

```mermaid
flowchart TB
    Users["Actores: Estudiante, Profesor, Administrador"]

    subgraph Client["Navegador / Dispositivo"]
        Angular["Angular SPA + PWA (Service Worker + Manifest)"]
    end

    subgraph App["Aplicación AulaReserv (JHipster / Spring Boot)"]
        API["REST API + Spring Security + Reglas de Negocio"]
        Actuator["Spring Boot Actuator (Health / Metrics)"]
    end

    subgraph Data["Persistencia"]
        PG[("PostgreSQL + Liquibase")]
    end

    subgraph Observability["Observabilidad (ELK Stack)"]
        Collector["Filebeat / Logstash"]
        ES[("Elasticsearch")]
        Kibana["Kibana Dashboards"]
    end

    subgraph CICD["Integración y Calidad Continua"]
        GHA["GitHub Actions (Unit, Integration, Playwright E2E, Security)"]
    end

    Users -->|"HTTPS"| Angular
    Angular -->|"REST JSON / HTTPS"| API
    API -->|"JDBC / JPA + Transacciones"| PG
    API -->|"Logs JSON a stdout"| Collector
    Collector -->|"Indexación"| ES
    ES -->|"Consultas"| Kibana
    GHA -.->|"Build, Test y Validación"| App
```

---

## 3. Arquitectura Interna por Capas

```mermaid
flowchart LR
    subgraph Frontend["Frontend Angular (PWA)"]
        UI["Vistas / Componentes por Rol"]
        Guards["Route Guards (UX)"]
        Http["Services + Auth/Error Interceptors"]
        SW["Angular Service Worker (App Shell y Caché Segura)"]
    end

    subgraph Backend["Backend Spring Boot"]
        SecFilter["Spring Security Filter Chain (JWT / RBAC)"]
        Web["REST Resources (Controllers + DTOs + Bean Validation)"]
        Svc["Service Layer (Reglas de Negocio RN-* + Auditoría)"]
        Repo["Spring Data JPA Repositories"]
    end

    DB[("PostgreSQL")]

    UI --> Guards
    UI --> Http
    UI -.-> SW
    Http -->|"HTTP + Bearer Token"| SecFilter
    SecFilter --> Web
    Web --> Svc
    Svc --> Repo
    Repo --> DB
```

### Responsabilidades por Capa

1. **Frontend Angular + PWA**:
   - Renderizado responsive de catálogo de espacios, disponibilidad y gestión de reservas.
   - `Route Guards` y directivas de rol para adaptar la navegación (control complementario; nunca reemplaza seguridad backend).
   - Interceptores HTTP para inyectar credenciales, propagar/leer encabezados de correlación y traducir errores RFC 7807 a mensajes claros.
   - Service Worker encargado del App Shell, detección de estado offline/online y actualización controlada de versiones.
2. **Capa Web (Spring MVC + DTOs)**:
   - Exposición de endpoints REST bajo `/api/**`.
   - Validación sintáctica de entrada (`@Valid`, Bean Validation).
   - Uso obligatorio de DTOs y MapStruct para prevenir exposición de entidades JPA y _mass assignment_.
   - Manejo uniforme de errores basado en **RFC 7807 (Problem Details)** provisto por JHipster.
3. **Capa de Servicio y Dominio**:
   - Única autoridad para ejecutar las reglas de negocio (`docs/BUSINESS_RULES.md`), verificación de ownership (`user_id` del contexto de seguridad), límites por rol y coordinación transaccional (`@Transactional`).
   - Emisión de eventos estructurados de auditoría (creación/cancelación de reservas, gestión de espacios, accesos denegados).
4. **Capa de Persistencia (Spring Data JPA + PostgreSQL + Liquibase)**:
   - Consultas optimizadas de disponibilidad e índices compuestos.
   - Restricciones de integridad a nivel relacional (claves únicas, foreign keys, check constraints y control anti-solapamiento).

---

## 4. Modelo de Datos y Reutilización de `User` de JHipster

Se reutilizan exactamente las tablas estándar de JHipster (`jhi_user`, `jhi_authority`, `jhi_user_authority`) y se agregan exclusivamente `space` y `reservation`.

```mermaid
erDiagram
    JHI_USER {
        bigint id PK
        varchar login UK
        varchar password_hash
        varchar first_name
        varchar last_name
        varchar email UK
        boolean activated
        varchar lang_key
        timestamp created_date
        timestamp last_modified_date
    }

    JHI_AUTHORITY {
        varchar name PK
    }

    JHI_USER_AUTHORITY {
        bigint user_id PK, FK
        varchar authority_name PK, FK
    }

    SPACE {
        bigint id PK
        varchar code UK
        varchar name
        varchar type
        varchar location
        integer capacity
        varchar status
        varchar description
        boolean professor_only
        boolean requires_approval
        timestamp created_date
        timestamp last_modified_date
    }

    RESERVATION {
        bigint id PK
        bigint space_id FK
        bigint user_id FK
        timestamptz start_time
        timestamptz end_time
        varchar status
        varchar purpose
        varchar review_reason
        varchar reviewed_by
        timestamptz reviewed_at
        varchar cancellation_reason
        varchar cancelled_by
        timestamptz cancelled_at
        timestamp created_date
        timestamp last_modified_date
    }

    JHI_USER ||--o{ JHI_USER_AUTHORITY : "posee"
    JHI_AUTHORITY ||--o{ JHI_USER_AUTHORITY : "asigna"
    JHI_USER ||--o{ RESERVATION : "realiza"
    SPACE ||--o{ RESERVATION : "recibe"
```

### Notas de Diseño del Modelo

- **`User` (JHipster)**: No se crean entidades paralelas (`Student`, `Professor` ni `AppUser`). La distinción entre Estudiante, Profesor y Administrador se gestiona exclusivamente mediante los roles de negocio `ROLE_STUDENT`, `ROLE_TEACHER` y `ROLE_ADMIN` en `jhi_authority` (`ADR-05` aprobado).
- **`Space`**:
  - `code`: identificador único institucional (ej. `AULA-101`, `LAB-SIS-02`).
  - `type`: enumerado de dominio (`CLASSROOM`, `LABORATORY`, `STUDY_ROOM`, `AUDITORIUM`).
  - `status`: enumerado operativo (`AVAILABLE`, `MAINTENANCE`, `INACTIVE`).
  - `professor_only`: booleano que restringe el espacio a `ROLE_TEACHER` y `ROLE_ADMIN` (`ADR-03` aprobado).
  - `requires_approval`: booleano (por defecto `false`) que determina si las reservas de no-administradores inician en estado `PENDING` para aprobación manual del Administrador (`ADR-02` aprobado).
- **`Reservation`**:
  - `start_time` y `end_time`: almacenados como `TIMESTAMP WITH TIME ZONE` (`Instant` en Java) en UTC, validados como bloques exactos de 1 hora dentro de `08:00–21:00` (`ADR-09` aprobado).
  - `status`: enumerado de ciclo de vida (`PENDING`, `CONFIRMED`, `REJECTED`, `CANCELLED`, `COMPLETED`).
  - `reviewed_by`, `reviewed_at`, `review_reason`: trazabilidad de aprobación o rechazo administrativo (`ADR-02`).
  - `cancelled_by`, `cancelled_at`, `cancellation_reason`: trazabilidad para cancelaciones propias y administrativas (`RN-16`).
- **Índices recomendados en PostgreSQL**:
  - `idx_reservation_space_time` sobre `(space_id, start_time, end_time)` para consultas de disponibilidad y detección de solapamiento.
  - `idx_reservation_user_status_time` sobre `(user_id, status, start_time)` para "Mis Reservas" y conteo de reservas activas simultáneas.
  - `uk_space_code` único sobre `space(code)`.

---

## 5. Flujo de Reservas y Control de Concurrencia (Implementado)

Para garantizar **cero double-booking** (`RNF-01`), AulaReserv implementa defensa en profundidad en `ReservationService`, `SpaceRepository` y PostgreSQL:

1. **Solicitud inicial (`POST /api/reservations` → `ReservationService.create`)**:
   - Resuelve el titular exclusivamente desde `SecurityContextHolder` (`SecurityUtils.getCurrentUserLogin()`), nunca desde el cliente (`RN-17`).
   - Valida en el backend con `Clock` inyectable (`TimeConfiguration`): espacio en estado `AVAILABLE`, política `professorOnly` (`403 Forbidden` para `ROLE_STUDENT`), franja semiabierta `[startTime, endTime)` en bloques exactos de 1 hora dentro de `08:00–21:00` en `America/Argentina/Buenos_Aires`, ventana de anticipación por rol, cuota de reservas activas y ausencia de solapamiento contra reservas `CONFIRMED` (`409 Conflict`).
   - Persiste toda nueva solicitud en estado inicial `PENDING` y registra `RESERVATION_CREATED` tras el commit transaccional (`TransactionSynchronization.afterCommit()`).
2. **Aprobación transaccional con bloqueo pesimista (`POST /api/reservations/{id}/approve` → `ReservationService.approve`)**:
   - Adquiere bloqueo pesimista exclusivo sobre el registro `Space` (`SELECT ... FOR UPDATE` mediante `@Lock(LockModeType.PESSIMISTIC_WRITE)` en `SpaceRepository.findOneByIdForUpdate`), serializando aprobaciones concurrentes del mismo espacio sin bloquear operaciones sobre otros espacios.
   - Re-verifica dentro de la transacción el estado `PENDING`, la disponibilidad del espacio, el horizonte temporal y la ausencia de solapamiento sobre intervalos semiabiertos `[startTime, endTime)` contra reservas `CONFIRMED`.
3. **Garantía física en PostgreSQL (`ADR-04` aprobado)**:
   - Migración Liquibase `20261209000300_update_reservation_exclusion_confirmed_only.xml` con extensión `btree_gist` y restricción nativa `EXCLUDE USING gist` (`ex_reservation_no_overlap`) sobre `(space_id WITH =, tstzrange(start_time, end_time, '[)') WITH &&) WHERE (status = 'CONFIRMED')`.
   - Incluso ante múltiples instancias de Spring Boot concurrentes, PostgreSQL impide físicamente el solapamiento y `ReservationService` traduce `DataIntegrityViolationException` / SQLState `23P01` a `ReservationConflictException` (`409 Conflict`) emitiendo el evento `RESERVATION_CONFLICT`.

```mermaid
sequenceDiagram
    actor U as Usuario / Admin (Angular PWA)
    participant C as ReservationResource (REST)
    participant S as ReservationService
    participant DB as PostgreSQL
    participant L as AuditEventLogger (JSON stdout -> ELK)

    U->>C: POST /api/reservations (CreateReservationRequestDTO)
    C->>C: Valida JWT, rol y Bean Validation (@Valid)
    C->>S: create(dto)
    S->>DB: Valida Space AVAILABLE, cuota y solapamiento contra CONFIRMED
    S->>DB: INSERT Reservation (status=PENDING) + COMMIT TX
    S->>L: INFO RESERVATION_CREATED (afterCommit, correlationId)
    C-->>U: 201 Created

    U->>C: POST /api/reservations/{id}/approve (ROLE_ADMIN)
    C->>S: approve(id, reviewReason)
    S->>DB: BEGIN TX + SELECT Space FOR UPDATE (PESSIMISTIC_WRITE)
    S->>DB: Re-verifica estado PENDING y solapamientos [startTime, endTime)
    alt Existe solapamiento o violación ex_reservation_no_overlap (23P01)
        DB-->>S: Conflicto detectado
        S->>L: WARN RESERVATION_CONFLICT (correlationId, reservationId, spaceId)
        S-->>C: ReservationConflictException
        C-->>U: 409 Conflict (RFC 7807)
    else Franja libre y condiciones vigentes
        S->>DB: UPDATE Reservation (status=CONFIRMED, reviewedBy, reviewedAt) + COMMIT TX
        S->>L: INFO RESERVATION_APPROVED (afterCommit, correlationId)
        C-->>U: 200 OK (ReservationDTO)
    end
```

---

## 6. Estrategia Progressive Web App (PWA — Implementada)

La aplicación Angular incorpora `@angular/service-worker` (`provideServiceWorker('ngsw-worker.js', { enabled: !isDevMode() })` en `app.config.ts`) y `src/main/webapp/manifest.webmanifest` (con íconos PNG institucionales `192x192` a `512x512` y MIME `application/manifest+json` registrado en `WebConfigurer.java`) bajo un diseño conservador orientado a seguridad e integridad:

| Recurso                                                              | Estrategia implementada                                                                                                                             | Evidencia en código                                                                                      |
| -------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------- |
| App Shell (`index.html`, JS/CSS, `/i18n/*.json`) y activos estáticos | `prefetch` / `lazy` en `ngsw-config.json` con `Cache-Control: no-cache` para `ngsw-worker.js`, `ngsw.json` y `manifest.webmanifest`                 | `ngsw-config.json`, `StaticResourcesWebConfiguration.java`                                               |
| Endpoints `/api/**` autenticados                                     | **Cero `dataGroups` en Service Worker** (nunca cacheados por SW)                                                                                    | `ngsw-config.json` (verificado con 0 URLs `/api/` en Cache Storage)                                      |
| Catálogo offline de espacios                                         | Almacenamiento explícito sin PII en `localStorage` con `updatedAt` y filtrado local; se limpia automáticamente al cerrar sesión                     | `SpaceOfflineCatalogService`, `LoginService.logout()`                                                    |
| Estado de red y mutaciones                                           | Indicador global `En línea`/`Sin conexión`, aviso de disponibilidad no vigente y deshabilitación de creación/aprobación/rechazo/cancelación sin red | `NetworkStatusService`, `SpaceCatalogComponent`, `MyReservationsComponent`, `AdminReservationsComponent` |

---

## 7. Arquitectura de Observabilidad (ELK Stack — Implementada)

```mermaid
flowchart LR
    SB["Spring Boot (LoggingConfiguration + AuditEventLogger)"] -->|"JSON estructurado a stdout"| FB["Filebeat 8.17.3"]
    FB -->|"Beats :5044"| LS["Logstash 8.17.3 (parseo + redacción de secretos)"]
    LS -->|"Índice diario aulareserv-logs-YYYY.MM.dd"| ES[("Elasticsearch 8.17.3")]
    ES -->|"Data View aulareserv-logs-*"| Kibana["Kibana 8.17.3 (Dashboard 6 paneles)"]
```

### Estándar de Logs Estructurados Implementado

- **Formato**: JSON por línea hacia `stdout` mediante `net.logstash.logback:logstash-logback-encoder:8.1` configurado en `LoggingConfiguration.java` (Twelve-Factor Factor XI, `ADR-07`).
- **Correlación**: `CorrelationIdFilter.java` acepta o genera `X-Correlation-Id` sanitizado, lo inyecta en MDC (`correlationId`) y lo devuelve en la respuesta HTTP.
- **Eventos de dominio y seguridad** (`AuditEventLogger.java`): `RESERVATION_CREATED`, `RESERVATION_APPROVED`, `RESERVATION_REJECTED`, `RESERVATION_CANCELLED`, `RESERVATION_CONFLICT`, `INVALID_RESERVATION`, `ACCESS_DENIED`, `AUTHENTICATION_FAILED`, `APPLICATION_ERROR`. Las mutaciones exitosas se emiten vía `TransactionSynchronization.afterCommit()`.
- **Despliegue desacoplado**: `src/main/docker/elk.yml` levanta ELK de forma independiente con `PIPELINE_ECS_COMPATIBILITY=disabled`, saneamiento de campos sensibles, plantilla de índice `aulareserv-index-template.json` y dashboard de 6 paneles (`aulareserv-dashboard.ndjson`). Si ELK no está activo, la aplicación opera sin degradación (`docs/OBSERVABILITY_ELK.md`).

---

## 8. Contratos REST e Integración Continua Implementados

### Endpoints REST Activos

- **Prefijo**: `/api` para recursos de negocio; `/management` para Spring Actuator (`/health`, `/health/liveness`, `/health/readiness`, `/info`).
- **Autenticación y usuarios**: `POST /api/authenticate`, `POST /api/register` (activación inmediata + rol forzado `ROLE_STUDENT`), `GET/POST /api/account`, `POST /api/account/change-password`, `/api/admin/users` (`ROLE_ADMIN`).
- **Espacios (`SpaceResource`)**: `GET /api/spaces`, `GET /api/spaces/{id}`, `GET /api/spaces/{id}/availability?from=...&to=...`, y operaciones `ROLE_ADMIN`: `POST /api/spaces`, `PUT /api/spaces/{id}`, `PATCH /api/spaces/{id}/status`, `DELETE /api/spaces/{id}`.
- **Reservas (`ReservationResource`)**: `GET /api/reservations/my`, `GET /api/reservations` (`ROLE_ADMIN`), `GET /api/reservations/{id}` (titular o `ROLE_ADMIN`), `POST /api/reservations`, `POST /api/reservations/{id}/cancel`, `POST /api/reservations/{id}/approve` (`ROLE_ADMIN`), `POST /api/reservations/{id}/reject` (`ROLE_ADMIN`). Sin `PUT`, `PATCH` ni `DELETE` genéricos.
- **Errores**: `application/problem+json` (RFC 7807) manejado por `ExceptionTranslator` con códigos semánticos (`400`, `401`, `403`, `404`, `409`).

### Pipeline de Integración Continua (`.github/workflows/ci.yml`)

- Ejecuta automáticamente en `push` y `pull_request` sobre `main` y `develop`: `lint-and-unit` (ESLint, Checkstyle, Spotless, Jest + cobertura, JUnit 5 + ArchUnit + JaCoCo), `dependency-security` (`npm audit --omit=dev --audit-level=critical` + Trivy SCA `CRITICAL,HIGH,MEDIUM` con gate bloqueante en `CRITICAL` y secretos), `integration-tests` (Failsafe + Testcontainers PostgreSQL 17.4 + JaCoCo IT), `build-prod` (Angular PWA + Maven `-Pprod` JAR + Modernizer) y `e2e-tests` (PostgreSQL 17.4 + Playwright Chromium ejecutando el JAR inmutable de `build-prod`). Sin despliegue continuo (CD).
