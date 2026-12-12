# Registro de Decisiones Arquitectónicas (ADRs) — AulaReserv

Este documento centraliza las **decisiones base ya fijadas** por el enunciado del proyecto, las **decisiones arquitectónicas aprobadas** y los **ADRs aún pendientes de validación** antes de sus respectivas fases.

---

## 1. Decisiones Base Establecidas (Fijas por Alcance)

| ID          | Decisión                                                                                                                                             | Estado     |
| ----------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- | ---------- |
| **BASE-01** | Stack base: JHipster (monolito modular), Angular + PWA, Spring Boot, PostgreSQL + Liquibase.                                                         | **Fijada** |
| **BASE-02** | Actores del sistema: `Estudiante`, `Profesor` y `Administrador`.                                                                                     | **Fijada** |
| **BASE-03** | Entidades principales: `Space`, `Reservation` y `User` reutilizando estrictamente el `User` de JHipster.                                             | **Fijada** |
| **BASE-04** | Pilares de ingeniería obligatorios: tests unitarios, Playwright E2E, observabilidad con ELK, CI/CD en GitHub Actions, Seguridad y Twelve-Factor App. | **Fijada** |

---

## 2. Matriz de Estado de ADRs

| ADR        | Tema                                         | Decisión Vigente / Recomendación                                                                                                                  | Bloquea Fase 1 | Estado       |
| ---------- | -------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------- | :------------: | ------------ |
| **ADR-01** | Mecanismo de autenticación                   | **JWT stateless nativo de JHipster**                                                                                                              |       Sí       | **Aprobada** |
| **ADR-02** | Flujo de aprobación de reservas              | **Aprobación manual (`PENDING`) para ciertos espacios (`requires_approval = true`)**                                                              |       Sí       | **Aprobada** |
| **ADR-03** | Diferenciación Estudiante vs. Profesor       | **Restricción por tipo de espacio (`professor_only`) + cuotas configurables**                                                                     |       Sí       | **Aprobada** |
| **ADR-04** | Prevención de solapamientos en PostgreSQL    | **Defensa en profundidad: Bloqueo pesimista (`FOR UPDATE`) + `EXCLUDE USING gist` (`btree_gist`)**                                                |  No (Fase 2)   | **Aprobada** |
| **ADR-05** | Mapeo de roles sobre `jhi_authority`         | **Roles exclusivos de negocio (`ROLE_STUDENT`, `ROLE_TEACHER`, `ROLE_ADMIN`)**                                                                    |       Sí       | **Aprobada** |
| **ADR-06** | Alcance del modo offline en la PWA           | **App Shell offline + catálogo explícito de espacios sin PII + bloqueo de escrituras**                                                            |  No (Fase 3)   | **Aprobada** |
| **ADR-07** | Estrategia de ingesta de logs hacia ELK      | **Logs JSON a `stdout` + Filebeat -> Logstash -> Elasticsearch -> Kibana (stack independiente)**                                                  |  No (Fase 4)   | **Aprobada** |
| **ADR-08** | Herramienta de build y versiones LTS         | **Maven (`./mvnw`) + Java 21 LTS + Node 20/22 LTS + JHipster 8.x**                                                                                |       Sí       | **Aprobada** |
| **ADR-09** | Parámetros temporales y cancelación          | **08:00–21:00, bloques de 1 hora, sin límite de duración ni de plazo de cancelación**                                                             |       Sí       | **Aprobada** |
| **ADR-10** | Alcance de alta de usuarios y exclusiones v1 | **Auto-registro público con activación inmediata (`activated = true`) y `ROLE_STUDENT`; diferir notificaciones, recurrencia, equipamiento y SSO** |       Sí       | **Aprobada** |

---

## 3. Detalle de ADRs

### ADR-01 — Mecanismo de Autenticación: JWT Stateless Nativo de JHipster

- **Estado**: `Aprobada`
- **Decisión**: Utilizar autenticación stateless basada en **JWT nativo de JHipster** sobre `jhi_user` en PostgreSQL.
- **Justificación**: Reutiliza íntegramente el módulo de usuarios de JHipster, cumple con Twelve-Factor Factor VI (procesos stateless) y simplifica el entorno de pruebas en GitHub Actions y Playwright sin requerir un servidor OIDC externo (Keycloak).
- **Consecuencias**: El secreto JWT Base64 se inyecta exclusivamente por variable de entorno (`JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET`) con expiración acotada.

---

### ADR-02 — Flujo de Aprobación de Reservas: Creación Siempre `PENDING` y Aprobación Transaccional

- **Estado**: `Aprobada (actualizada para el motor de reservas)`
- **Decisión**:
  - Toda solicitud creada mediante `POST /api/reservations` nace obligatoriamente en estado **`PENDING`**, obteniendo el titular desde `SecurityContextHolder`.
  - Pueden crearse solicitudes `PENDING` competidoras para un mismo espacio y franja libre (si ya existe una reserva `CONFIRMED` superpuesta, la creación falla inmediatamente con `409 Conflict`).
  - La transición `PENDING -> CONFIRMED` se ejecuta exclusivamente mediante `POST /api/reservations/{id}/approve` (`ROLE_ADMIN`), re-verificando todas las condiciones de dominio dentro de una transacción con bloqueo pesimista sobre `Space`.
  - La transición `PENDING -> REJECTED` exige motivo obligatorio (`reviewReason >= 10` caracteres).
- **Justificación**: Evita inconsistencias entre solicitudes competidoras, unifica la máquina de estados sin atajos CRUD (`PUT`/`PATCH` no existen sobre `/api/reservations/{id}`) y garantiza trazabilidad completa de toda aprobación.

---

### ADR-03 — Política Diferenciada entre Estudiante, Profesor y Administrador

- **Estado**: `Aprobada`
- **Decisión**:
  - `Space` incluye `professor_only` (booleano) para restringir espacios académicos/docentes (ej. aulas, laboratorios o auditorios según configure el Administrador) exclusivamente a `ROLE_TEACHER` y `ROLE_ADMIN`.
  - Se aplican **cuotas configurables por variables de entorno** para limitar la cantidad máxima de reservas futuras activas y la ventana de antelación por rol (con valores iniciales sugeridos externalizados: máx. 2 futuras / 7 días para Estudiantes; máx. 5 futuras / 30 días para Profesores; sin restricción operativa para Administradores).
  - Los Administradores gestionan espacios, usuarios y reservas (incluyendo aprobación, rechazo y cancelación con motivo), sin crear reservas a nombre de terceros en v1.
- **Impacto**: Reglas `RN-11`, `RN-13` y `RN-14` parametrizadas por entorno (Twelve-Factor Factor III).

---

### ADR-04 — Control de Concurrencia y Garantía de Consistencia en PostgreSQL

- **Estado**: `Aprobada`
- **Decisión**: **Defensa en profundidad en 2 capas** enfocada en el punto crítico de serialización (`approve`):
  1. **Capa de Aplicación (Bloqueo Pesimista sobre `Space`)**: Dentro de `ReservationService.approve(id)` (`@Transactional`), primero se obtiene `spaceId` sin cargar `Reservation` en el caché L1 de Hibernate, luego se adquiere un bloqueo de escritura a nivel de fila sobre `Space` (`SELECT ... FROM space WHERE id = :id FOR UPDATE` vía `@Lock(PESSIMISTIC_WRITE)`), y recién después se carga el estado fresco de la reserva y se re-verifican todas las condiciones (`status == PENDING`, `Space == AVAILABLE`, usuario activo, vigencia temporal, no solapamiento `CONFIRMED` en espacio y usuario).
  2. **Capa de Base de Datos (Restricción Física `EXCLUDE USING gist`)**: Migración Liquibase `20261209000300_update_reservation_exclusion_confirmed_only.xml` define `ex_reservation_no_overlap` sobre `(space_id WITH =, tstzrange(start_time, end_time, '[)') WITH &&) WHERE (status = 'CONFIRMED')` usando `btree_gist`. Cualquier violación SQL `23P01` se traduce a `409 Conflict` (`reservation.overlap`).
- **Por qué bloqueo pesimista sobre `Space` y no alternativas**:
  - _Vs. bloqueo optimista (`@Version`) sobre `Reservation`_: No previene que dos filas **distintas** (`res1` y `res2` en estado `PENDING`) se aprueben simultáneamente sin colisionar en versión (fenómeno _write skew_).
  - _Vs. aislamiento `SERIALIZABLE`_: Requiere infraestructura de reintentos ante errores `40001` y mayor sobrecarga global en PostgreSQL; el bloqueo sobre la fila `Space` serializa únicamente aprobaciones del **mismo espacio** (sin bloquear otros espacios) y evita abortos por serialización.
  - _Lectura fresca post-lock_: Consultar `findSpaceIdById(id)` antes de `findByIdForUpdate(spaceId)` evita leer datos obsoletos del caché L1 de Hibernate cuando dos hilos compiten por el mismo espacio o la misma reserva.

---

### ADR-05 — Mapeo de Roles de AulaReserv sobre `Authority` de JHipster

- **Estado**: `Aprobada`
- **Decisión**: Utilizar exclusivamente los roles de negocio **`ROLE_STUDENT`**, **`ROLE_TEACHER`** y **`ROLE_ADMIN`** en `jhi_authority`, sin asignar ni requerir `ROLE_USER` para operar el dominio.
- **Consecuencias**:
  - Actualizar `AuthoritiesConstants`, los changesets iniciales de Liquibase y `SecurityConfiguration` para que los endpoints comunes de cuenta de JHipster (`/api/account`, cambio de contraseña) acepten `hasAnyAuthority('ROLE_STUDENT', 'ROLE_TEACHER', 'ROLE_ADMIN')`.
  - Todo usuario del dominio posee un rol de negocio explícito y sin ambigüedades.

---

### ADR-06 — Alcance del Modo Offline en la PWA

- **Estado**: `Aprobada`
- **Contexto**: En un sistema de reservas en tiempo real, permitir crear reservas sin conexión genera conflictos al sincronizar posteriormente, y cachear respuestas `/api/**` en el Service Worker arriesga fugas de información personal (PII) en equipos compartidos.
- **Decisión**:
  1. **App Shell y recursos estáticos vía Angular Service Worker (`ngsw-config.json`)**: `app-shell` (`prefetch`: `index.html`, `manifest.webmanifest`, `/i18n/*.json`, JS/CSS) y `static-assets` (`lazy`: `/content/**`, íconos, fuentes). **Prohibición estricta de `dataGroups` sobre `/api/**`**; `navigationUrls`excluye`/api/**`, `/management/**`, `/swagger-ui/**`y`/v3/api-docs/**`. En producción, `/ngsw-worker.js`, `/ngsw.json`y`/manifest.webmanifest`se sirven con`Cache-Control: no-cache`.
  2. **Catálogo offline explícito sin PII (`SpaceOfflineCatalogService`)**: Guarda en `localStorage` únicamente campos públicos de `Space` más la marca temporal `updatedAt` (sin tokens, contraseñas, reservas ni datos personales), permitiendo consulta y filtrado local sin conexión y **limpiándose explícitamente en `LoginService.logout()`**.
  3. **Bloqueo seguro de mutaciones y aviso de disponibilidad no vigente**: `NetworkStatusService` muestra un indicador visible de estado (`En línea` / `Sin conexión`), oculta los bloques de disponibilidad en vivo mientras no haya red (aclarando que la copia offline no representa disponibilidad actual) y deshabilita creación, aprobación, rechazo y cancelación hasta recuperar conectividad.

---

### ADR-07 — Estrategia de Ingesta de Logs hacia el Stack ELK

- **Estado**: `Aprobada`
- **Contexto**: Integrar Spring Boot con ELK respetando Twelve-Factor App y las limitaciones de recursos en notebook de desarrollo.
- **Decisión**: Emitir logs estructurados en formato **JSON a `stdout`** mediante `logstash-logback-encoder` (`LoggingConfiguration`) y recolectarlos mediante **Filebeat -> Logstash -> Elasticsearch -> Kibana** en un `docker compose` independiente (`src/main/docker/elk.yml`, versión `8.17.3` fijada, límites de memoria acotados y puertos ligados a `127.0.0.1` con autenticación X-Pack).
- **Justificación**: Cumple estrictamente Twelve-Factor Factor XI, desacopla totalmente la disponibilidad de AulaReserv respecto de ELK y permite encender el stack solo cuando se realiza análisis de observabilidad.

---

### ADR-08 — Herramienta de Build Backend y Versiones LTS

- **Estado**: `Aprobada`
- **Decisión**: **Maven (`./mvnw`) + Java 21 LTS + Node 20/22 LTS + JHipster 8.x**.
- **Consecuencias**: Todo el scaffolding de Fase 1 y el pipeline de GitHub Actions estandarizan el uso de `./mvnw`, `npm ci` y versiones LTS homogéneas.

---

### ADR-09 — Parámetros Temporales Institucionales y Política de Cancelación

- **Estado**: `Aprobada`
- **Decisión**:
  - **Franja horaria institucional**: **`08:00` a `21:00`** (mismo día calendario, evaluado en zona horaria institucional configurable `AULARESERV_TIMEZONE`, persistido en UTC).
  - **Granularidad de bloques**: **Bloques exactos de 1 hora** (`:00`), con duración mínima de 1 hora (múltiplos enteros de 1 hora).
  - **Límite máximo de duración**: **Sin límite máximo** por reserva más allá de permanecer íntegramente dentro de la franja `08:00–21:00` (hasta 13 horas en el mismo día).
  - **Límite de cancelación**: **Sin plazo mínimo de antelación** para cancelar reservas propias activas (`CONFIRMED` o `PENDING`) antes de su finalización/inicio (cancelable en cualquier momento mientras esté activa y antes de `startTime`; el Administrador también puede cancelar reservas en curso con motivo obligatorio).
  - **Reprogramación directa (`RF-15`)**: No se requiere en v1; se opera mediante cancelación (sin penalización ni plazo mínimo) y nueva reserva.

---

### ADR-10 — Alta de Usuarios con Auto-Registro y Exclusiones del Alcance v1

- **Estado**: `Aprobada`
- **Decisión**:
  - **Alta de usuarios**: Se habilita el **auto-registro público** reutilizando el endpoint estándar `/api/register` de JHipster, creando cuentas **activas inmediatamente (`activated = true`)** sin depender de SMTP y **asignando obligatoriamente `ROLE_STUDENT` en servidor** (ignorando cualquier rol enviado en la solicitud). El Administrador puede además crear usuarios y promover cuentas a `ROLE_TEACHER` o `ROLE_ADMIN` desde `/api/admin/users`.
  - **Exclusiones confirmadas para v1 (Out-of-Scope)**:
    1. Notificaciones por email/SMTP o push notifications.
    2. Reservas recurrentes (semanales/cuatrimestrales).
    3. Gestión de equipamiento por aula o tickets de mantenimiento.
    4. Integración con sistemas académicos externos (SIU/LDAP/SSO).
