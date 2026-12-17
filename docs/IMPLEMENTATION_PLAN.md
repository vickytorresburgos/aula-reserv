# Plan de Implementación — AulaReserv

Este documento define la hoja de ruta incremental por fases para construir **AulaReserv** de forma ordenada, verificable y sin adelantar código hasta validar las decisiones abiertas en `docs/DECISIONS.md`.

---

## 1. Mapa de Fases y Dependencias

```mermaid
flowchart LR
    F0["Fase 0: Validación de ADRs y Línea Base"] --> F1["Fase 1: Scaffolding JHipster + Roles + PostgreSQL"]
    F1 --> F2["Fase 2: Dominio Space/Reservation + Reglas RN-* + Concurrencia"]
    F2 --> F3["Fase 3: Frontend Angular + PWA"]
    F2 --> F4["Fase 4: Observabilidad ELK + Logs JSON"]
    F3 --> F5["Fase 5: Playwright E2E + Hardening Seguridad + 12-Factor"]
    F4 --> F5
    F5 --> F6["Fase 6: Pipeline CI/CD GitHub Actions + Release"]
```

---

## 2. Detalle por Fase

### Fase 0 — Documentación Inicial y Validación de Decisiones (Completada para Fase 1)

- **Objetivo**: Alinear alcance, reglas de negocio, seguridad y arquitectura antes de generar el proyecto JHipster.
- **Entregables**:
  - Conjunto documental completo (`AGENTS.md` y `docs/*.md`).
  - Validación completada de los ADRs bloqueantes de Fase 1: `ADR-01` (JWT), `ADR-02` (aprobación `PENDING`), `ADR-03` (`professor_only` + cuotas), `ADR-05` (roles exclusivos), `ADR-08` (Maven/Java 21/JHipster 8.x), `ADR-09` (`08:00–21:00`, bloques de 1h, sin límite de duración/cancelación) y `ADR-10` (auto-registro + exclusiones v1).
- **Pendientes menores antes de sus respectivas fases**: Confirmar activación inmediata vs. manual en auto-registro (`ADR-10`) y validar `ADR-04` (Fase 2), `ADR-06` (Fase 3) y `ADR-07` (Fase 4).

### Fase 1 — Scaffolding JHipster, Seguridad Base y Persistencia PostgreSQL (Completada)

- **Estado**: **Completada y verificada en vivo** (JUnit 5: 40/40, Integration Tests con Testcontainers PostgreSQL 17.4: 114/114, ESLint + Jest Angular: 59 suites / 269 tests, build Angular + empaquetado JAR y verificación HTTP en vivo con PostgreSQL Docker Compose).
- **Objetivo**: Contar con la aplicación base ejecutable, limpia, 12-Factor y conectada a PostgreSQL real.
- **Actividades realizadas**:
  1. Compatibilidad oficial de versiones verificada (JHipster 8.11.0, Java 21.0.4 LTS, Maven 3.9.16, Spring Boot 3.4.5, Node v20.20.2 LTS, npm 11.15.0, Angular 19.2.9, PostgreSQL 17.4, Docker 29.9.2).
  2. Monolito JHipster 8.11.0 generado desde `aula-reserv.jdl` (Maven, Angular, PostgreSQL, Liquibase y JWT stateless — `ADR-01`, `ADR-08`), sin entidades de negocio, PWA ni ELK todavía.
  3. PostgreSQL configurado en `src/main/docker/postgresql.yml` y `src/main/docker/app.yml` con credenciales 100% externalizadas (`.env.example`, `.gitignore`); secretos residuales eliminados de `application-dev.yml`, `application-prod.yml`, `.yo-rc.json` y `jhipster-control-center.yml`.
  4. Roles exclusivos `ROLE_STUDENT`, `ROLE_TEACHER` y `ROLE_ADMIN` configurados en `AuthoritiesConstants`, `SecurityConfiguration`, `authority.constants.ts` y Liquibase (`ADR-05`), con seeds demo `professor`/`student` aislados al contexto `dev, test`.
  5. Auto-registro `/api/register` adaptado para activación inmediata (`activated = true`) sin SMTP y asignación forzada de `ROLE_STUDENT` (`ADR-10`), verificado tanto en tests de integración como en ejecución en vivo (incluyendo `403` para `ROLE_USER` y `ROLE_STUDENT` sobre `/api/admin/users`).
  6. Compatibilidad portátil con Docker Engine 29+ para Testcontainers mediante `src/test/resources/docker-java.properties` (`api.version=1.44`).
  7. Documentación de versiones y ejecución desde cero publicada en `README.md`.
- **Definition of Done**: Cumplida íntegramente.

### Fase 2 — Dominio `Space` y `Reservation`, Motor de Reservas, Seguridad y Concurrencia (Completada)

- **Estado**: **Completada y verificada** (JUnit 5 + ArchUnit + Spotless + Checkstyle 0 violaciones; Integration Tests sobre PostgreSQL 17.4 real vía Testcontainers con prueba de aprobación concurrente de 10 hilos simultáneos sobre solicitudes `PENDING` superpuestas y verificación física de `ex_reservation_no_overlap`; ESLint + Jest Angular de navegación por roles y conversión UTC/local).
- **Objetivo**: Implementar completamente el motor de reservas del backend con 100% de las reglas `RN-01` a `RN-22`, seguridad RBAC/IDOR y garantía física de consistencia ante concurrencia.
- **Actividades realizadas**:
  1. Modelo JDL validado en `aulareserv.jdl` con JHipster 8.11.0 (`--json-only`, 0 errores y 0 advertencias -> `.jhipster/Space.json` y `.jhipster/Reservation.json`), entidades `Space` y `Reservation`, mappers **MapStruct** (`EntityMapper`, `SpaceMapper`, `ReservationMapper`) y paginación.
  2. Migraciones Liquibase `20261209000100_added_entity_Space.xml`, `20261209000200_added_entity_Reservation.xml` y `20261209000300_update_reservation_exclusion_confirmed_only.xml` con extensión PostgreSQL `btree_gist`, restricción nativa `EXCLUDE USING gist` (`ex_reservation_no_overlap` sobre `WHERE status = 'CONFIRMED'`), `CHECK` constraints, claves foráneas (`fk_reservation_space_id`, `fk_reservation_user_id`) e índices compuestos verificados en PostgreSQL (`SchemaIntegrityIT`).
  3. Motor de reservas en `ReservationService` (creación siempre en `PENDING` con titular desde `SecurityContextHolder`, consulta propia y administrativa, aprobación transaccional con bloqueo pesimista `SELECT ... FOR UPDATE` sobre `Space` + re-validación completa, rechazo y cancelación auditadas, validación de disponibilidad en intervalos semiabiertos `[startTime, endTime)` con `Clock` inyectable, códigos HTTP `400`/`403`/`409`) y conversión UTC ↔ horario institucional en Angular (`dayjs` UTC/timezone + `utc-datetime.util.ts`).
  4. Seguridad estricta con roles exclusivos `ROLE_STUDENT`, `ROLE_TEACHER`, `ROLE_ADMIN`, endurecimiento de `PublicUserResource`, eliminación de `PUT`/`PATCH`/`DELETE` genéricos sobre `/api/reservations/{id}` y navegación/guards Angular adaptados por rol.
  5. Pruebas unitarias (`SpaceServiceTest`, `ReservationServiceTest`, `SpaceMapperTest`, `ReservationMapperTest`), integración PostgreSQL 17.4 (`SchemaIntegrityIT`, `SecurityAuthorizationIT`, `SpaceResourceIT`, `ReservationResourceIT` con 10 aprobaciones concurrentes) y Jest Angular (`navbar`, `account`, `has-any-authority`, `utc-datetime.util`).
- **Definition of Done**: Cumplida íntegramente.

### Fase 3 — Frontend Angular por Rol y Capacidades PWA (Completada)

- **Estado**: **Completada y verificada en producción** (UI Angular por rol + auditoría de pruebas/cobertura + PWA instalable verificada en Google Chrome real contra build de producción `prod` en `http://localhost:8080`: `manifest.webmanifest` con `application/manifest+json` y `0` errores, `ngsw-worker.js` activado y controlando, `42` recursos estáticos en Cache Storage con `0` respuestas `/api/**`, recarga real sin conexión del catálogo descargado con marca temporal de última actualización, ocultamiento de disponibilidad no vigente, mutaciones deshabilitadas sin red y limpieza automática al cerrar sesión).
- **Objetivo**: Construir las vistas de usuario final y convertir la SPA Angular en una PWA instalable y segura ante desconexión.
- **Actividades**:
  1. ✅ Implementadas las pantallas responsivas por rol sin bibliotecas UI adicionales (Bootstrap 5 + `@ng-bootstrap` + FontAwesome + JHipster SharedModule): catálogo/filtros de espacios + mapa de disponibilidad 08:00–21:00 + solicitud de reserva (`/spaces`), consulta y cancelación de reservas propias (`/reservations/my`), gestión administrativa de espacios (`/admin/spaces`), bandeja global administrativa de aprobación/rechazo/cancelación (`/admin/reservations`) y `HomeComponent` adaptado por rol, con selectores semánticos `data-cy`, etiquetas accesibles, traductor de errores RFC 7807 y conversión UTC/local.
  2. ✅ Aplicados `UserRouteAccessService` con `authorities` por rol (y apertura controlada del catálogo offline sin PII en `/spaces`), manejo unificado de errores (`domain-error.util.ts`) y diseño responsive mobile-first.
  3. ✅ Habilitado `@angular/service-worker` en producción (`provideServiceWorker`, `manifest.webmanifest`, íconos PNG institucionales `192`–`512`, `ngsw-config.json` con `app-shell`/`static-assets`, `/i18n/*.json` y cero `dataGroups` sobre `/api/**`; cabeceras `no-cache` en `StaticResourcesWebConfiguration` y MIME `application/manifest+json` en `WebConfigurer`).
  4. ✅ Implementados `NetworkStatusService` (indicador global `En línea`/`Sin conexión` + banner offline) y `SpaceOfflineCatalogService` (catálogo offline explícito sin PII con marca de última actualización, filtrado local offline, aviso de disponibilidad no vigente, bloqueo de mutaciones sin conexión y limpieza en `LoginService.logout()`, `ADR-06`).
  5. ✅ Tests unitarios Jest (servicios, guard, utilitarios y componentes PWA) y JUnit (`WebConfigurerTest`, `StaticResourcesWebConfigurerTest`), build de producción `npm run webapp:prod` y comprobación real de instalación/offline en Chrome.
- **Definition of Done**: Cumplida íntegramente.

### Fase 4 — Observabilidad con Stack ELK (Completada)

- **Estado**: **Completada y verificada en vivo** (`StructuredLoggingTest` 3/3, `ReservationServiceTest` 19/19, `TechnicalStructureTest` ArchUnit, `0` violaciones Checkstyle; flujo real `AulaReserv stdout JSON -> Filebeat 8.17.3 -> Logstash 8.17.3 -> Elasticsearch 8.17.3 -> Kibana 8.17.3` verificado con operaciones reales en `aulareserv-logs-*`, cero fugas de contraseñas/JWT/Authorization, Data View `aulareserv-logs-*` y Dashboard de 6 paneles importados automáticamente).
- **Objetivo**: Instrumentar logging estructurado JSON hacia `stdout` y validar ingesta/visualización en ELK.
- **Actividades realizadas**:
  1. ✅ Configurado Logback con `logstash-logback-encoder` (`8.1`, oficial de JHipster 8.11.0) en `LoggingConfiguration` emitiendo JSON estructurado a `stdout` (Factor XI) y filtro HTTP `CorrelationIdFilter` (`X-Correlation-Id` sanitizado en MDC y cabecera de respuesta).
  2. ✅ Implementado `AuditEventLogger` con emisión consistente post-commit (`TransactionSynchronization.afterCommit()`) para mutaciones exitosas y cobertura de los 9 eventos requeridos (`RESERVATION_CREATED`, `RESERVATION_APPROVED`, `RESERVATION_REJECTED`, `RESERVATION_CANCELLED`, `RESERVATION_CONFLICT`, `INVALID_RESERVATION`, `ACCESS_DENIED`, `AUTHENTICATION_FAILED`, `APPLICATION_ERROR`), sin contraseñas, JWT ni cabeceras `Authorization`.
  3. ✅ Creado el stack independiente `src/main/docker/elk.yml` (Elasticsearch, Logstash con `PIPELINE_ECS_COMPATIBILITY=disabled` y saneamiento de campos sensibles, Filebeat, Kibana y contenedores `elk-es-init`/`elk-kibana-init` con template de índices y dashboard exportado de 6 paneles en `src/main/docker/elk/kibana/aulareserv-dashboard.ndjson`), acotado en memoria para notebook y ligado exclusivamente a `127.0.0.1` con credenciales externalizadas.
  4. ✅ Documentados arquitectura, despliegue independiente y troubleshooting en `docs/OBSERVABILITY_ELK.md` y aprobada `ADR-07` en `docs/DECISIONS.md`.
- **Definition of Done**: Cumplida íntegramente.

### Fase 5 — Suite E2E Playwright, Hardening de Seguridad y Auditoría Twelve-Factor (Completada)

- **Estado**: **Completada y verificada** (Playwright E2E **10/10 en verde** sobre Chromium contra build de producción PWA `prod,e2e` y PostgreSQL 17.4 aislado en `tmpfs`, con Page Objects estandarizados 100% sobre el atributo propio `data-cy` vía `testIdAttribute: 'data-cy'` + `getByTestId(...)`, reporte HTML y captura de traces/screenshots ante fallos; auditorías finales de `docs/SECURITY.md` y `docs/TWELVE_FACTORS.md` respaldadas por evidencia real en código).
- **Objetivo**: Validar el sistema de punta a punta como lo experimenta el usuario final y endurecer configuración operativa.
- **Actividades realizadas**:
  1. ✅ Configurados `@playwright/test` (`1.56.1`), `playwright.config.ts` (proyecto Chromium, `webServer` automático vía `e2e/start-e2e-server.sh`, soporte de ejecución directa de JAR inmutable vía `E2E_JAR_PATH`, reporte HTML y traces/screenshots/video ante fallo), entorno PostgreSQL E2E aislado (`src/main/docker/postgresql-e2e.yml`, `application-e2e.yml`), Page Object Model (`e2e/pages/*`) y helpers de aislamiento (`e2e/fixtures/test-data.ts`).
  2. ✅ Implementados y ejecutados en verde los 10 escenarios `E2E-01` a `E2E-10` (`e2e/tests/auth-and-security.spec.ts`, `spaces-and-reservations.spec.ts`, `pwa-offline.spec.ts`), cubriendo login por rol, alta de espacio, solicitud `PENDING`, aprobación `CONFIRMED`, conflicto `409` por superposición, cancelación propia, bloqueo RBAC administrativo, anti-IDOR sobre reserva ajena y modo offline real PWA con Service Worker activo.
  3. ✅ Completados los checklists y matrices de evidencia real en `docs/ARCHITECTURE.md`, `docs/SECURITY.md` y `docs/TWELVE_FACTORS.md`.
- **Definition of Done**: Cumplida íntegramente.

### Fase 6 — Pipeline CI en GitHub Actions y Documentación Final (Completada)

- **Estado**: **Completada y verificada en GitHub Actions** — Corrida real `#49042886404` sobre `develop` (`59bd839`) finalizada en **Success (`6m 35s`)** con **5/5 jobs en verde** y los **5 artefactos publicados** (`unit-test-and-coverage-reports` 1.06 MB, `integration-test-and-coverage-reports` 736 KB, `dependency-security-reports` 28.8 KB, `aulareserv-prod-jar` 66 MB, `playwright-e2e-reports` 211 KB).
- **Objetivo**: Automatizar las verificaciones del proyecto en GitHub Actions (sin despliegue continuo) y dejar la evidencia lista para el examen.
- **Actividades realizadas**:
  1. ✅ Creado `.github/workflows/ci.yml` sobre runners LTS `ubuntu-24.04`, activado en `push`, `pull_request` (`main`, `develop`) y `workflow_dispatch`, con `permissions: contents: read`, cancelación por concurrencia y sin `continue-on-error` en pasos obligatorios.
  2. ✅ Definidos y verificados en verde los 5 jobs del pipeline: `lint-and-unit` (`1m 44s`), `dependency-security` (`1m 14s`, `npm audit --omit=dev --audit-level=critical` + `aquasecurity/trivy-action@v0.36.0`), `integration-tests` (`54s`, Failsafe + PostgreSQL 17.4 Testcontainers + JaCoCo IT), `build-prod` (`1m 52s`, Angular PWA + Maven `-Pprod` JAR + Modernizer) y `e2e-tests` (`1m 52s`, PostgreSQL 17.4 + Playwright Chromium sobre el JAR inmutable), publicando todos los reportes como artefactos.
  3. ✅ Actualizado `README.md` y documentación técnica con guía completa de instalación, configuración, seeders demo (`context="dev"`), ejecución (dev/prod/ELK), pruebas, cobertura combinada `jacoco-merged` y CI.
  4. ✅ Ejecutado y verificado remotamente en GitHub Actions (`https://github.com/vickytorresburgos/aula-reserv/actions/runs/49042886404`).
- **Definition of Done**: Cumplida íntegramente.

---

## 3. Definición de Terminado Global (Project DoD)

Un incremento solo se considera listo para integrarse en `main` cuando cumple:

1. Código alineado a `AGENTS.md`, sin entidades ni funcionalidades fuera del alcance aprobado.
2. Tests unitarios y de integración actualizados y en verde.
3. Escenarios Playwright E2E pertinentes en verde.
4. Cero secretos introducidos y controles RBAC/ownership verificados.
5. Migraciones Liquibase probadas sobre base limpia.
6. Documentación en `docs/` actualizada si cambió algún contrato, regla o decisión.

---

## 4. Riesgos Técnicos Principales y Mitigaciones

| Riesgo                                                                              | Probabilidad | Impacto | Mitigación                                                                                                                                                                                                       |
| ----------------------------------------------------------------------------------- | :----------: | :-----: | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Condiciones de carrera en reservas simultáneas**                                  |    Media     | Crítico | Combinar bloqueo pesimista por `Space` + restricción `EXCLUDE USING gist` en PostgreSQL + test concurrente obligatorio en CI.                                                                                    |
| **Sobreescritura de lógica personalizada al regenerar JHipster/JDL**                |    Media     |  Alto   | Aislar validadores de reglas de negocio y políticas en clases dedicadas fuera de stubs regenerados; revisar diffs antes de commit.                                                                               |
| **Caché de Service Worker devolviendo disponibilidad vieja o datos de otra sesión** |    Media     |  Alto   | Configurar estrictamente `Network-Only` para `/api/**` autenticado, limpiar estado en logout y cubrir con test Playwright.                                                                                       |
| **Consumo elevado de RAM del stack ELK en desarrollo/CI**                           |     Alta     |  Medio  | Separar `docker-compose` de ELK como perfil opcional (`--profile observability`) con límites de memoria JVM en dev; en CI validar formato JSON emitido por la app sin obligar a levantar ES completo en cada PR. |
| **Flakiness en Playwright por fechas dinámicas o estado compartido**                |    Media     |  Medio  | Sembrar datos aislados por test, usar horarios relativos dentro de la franja institucional y habilitar traces en CI.                                                                                             |
| **Desviación de alcance (scope creep)**                                             |     Alta     |  Medio  | Hacer cumplir la lista _Fuera de Alcance_ de `docs/REQUIREMENTS.md` y exigir ADR aprobado en `docs/DECISIONS.md` antes de sumar capacidades.                                                                     |
