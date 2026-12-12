# Arquitectura y Controles de Seguridad — AulaReserv

Este documento establece los lineamientos de seguridad por diseño (_Security by Design_) de **AulaReserv**, alineados con **OWASP Top 10** y **OWASP API Security Top 10**, cubriendo Spring Security, Angular PWA, PostgreSQL, ELK y CI/CD.

---

## 1. Principios de Seguridad

1. **Deny by Default**: Todo endpoint `/api/**` y `/management/**` requiere autenticación explícita salvo la lista mínima pública (`/api/authenticate`, `/api/register` con asignación forzada de `ROLE_STUDENT`, `/management/health` agregado si aplica y activos estáticos de la PWA).
2. **Backend como única frontera de confianza**: La autorización, validación de ownership y reglas de negocio se imponen exclusivamente en Spring Boot; Angular solo adapta la interfaz de usuario.
3. **Mínimo privilegio**: Cada rol (`ROLE_STUDENT`, `ROLE_TEACHER`, `ROLE_ADMIN`) accede únicamente a los recursos y operaciones definidos en la matriz de permisos (`docs/REQUIREMENTS.md`).
4. **Cero secretos en el código fuente**: Ninguna clave JWT, contraseña de base de datos ni credencial de ELK se versiona en Git.
5. **Privacidad y trazabilidad segura**: Los logs enviados a ELK permiten auditar incidentes sin exponer credenciales, tokens ni PII innecesaria.

---

## 2. Autenticación y Gestión de Identidad (JHipster `User`)

- **Reutilización de `User`**: Se conserva íntegramente el modelo `jhi_user` y `jhi_authority` de JHipster, evitando implementaciones caseras de autenticación o criptografía.
- **Almacenamiento de contraseñas**: Hashing adaptativo mediante **BCrypt** (estándar de Spring Security / JHipster). Nunca se almacenan ni registran contraseñas en texto claro.
- **Mecanismo de sesión / tokens (`ADR-01` aprobado — JWT stateless de JHipster)**:
  - Firma HMAC-SHA512 con secreto de alta entropía (>= 512 bits en Base64) inyectado por variable de entorno (`JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET`).
  - Tiempo de expiración acotado (ej. 1 hora para sesiones estándar; sin tokens indefinidos).
  - Verificación de cuenta activa (`activated = true`) durante autenticación y operaciones sensibles.
- **Auto-registro público seguro (`ADR-10` aprobado, `RN-22`)**:
  - `/api/register` acepta únicamente datos básicos del usuario (`login`, `email`, `firstName`, `lastName`, `password`), **ignora cualquier rol/autoridad enviado en el JSON** y asigna obligatoriamente `ROLE_STUDENT` en la capa de servicio.
  - Aplicar rate limiting en `/api/register` y `/api/authenticate` para mitigar abuso automatizado y fuerza bruta.
- **Respuestas uniformes ante fallos de login**: Devolver `401 Unauthorized` con mensaje genérico para evitar enumeración de usuarios válidos.
- **Protección contra fuerza bruta**: Recomendar rate limiting en el punto de entrada (reverse proxy / filtro HTTP en `/api/authenticate`) y alertas en Kibana ante múltiples `401` consecutivos por IP o login.

---

## 3. Autorización (RBAC + Ownership / Prevención de BOLA-IDOR)

### 3.1 Control Basado en Roles (RBAC — `ADR-05` aprobado)

- Roles exclusivos de negocio: `ROLE_STUDENT`, `ROLE_TEACHER`, `ROLE_ADMIN` (sin dependencia de `ROLE_USER`).
- Configuración centralizada en `SecurityConfiguration` de Spring Security + anotaciones `@PreAuthorize` a nivel de recurso/servicio:
  - `/api/admin/**`, mutaciones sobre `/api/spaces/**` (`POST`, `PUT`, `PATCH`, `DELETE`), listado global `GET /api/reservations` y acciones `/api/reservations/{id}/approve` y `/reject`: restringidas exclusivamente a `ROLE_ADMIN`.
  - `/api/account` y cambio de contraseña, consultas de espacios y creación de reservas: `hasAnyAuthority('ROLE_STUDENT', 'ROLE_TEACHER', 'ROLE_ADMIN')`.
  - Validación adicional en capa de servicio: `ROLE_STUDENT` recibe `403 Forbidden` sobre espacios con `professor_only = true`.

### 3.2 Control de Propiedad (Ownership — Mitigación OWASP API1: BOLA/IDOR)

- En `GET /api/reservations/{id}` y `POST /api/reservations/{id}/cancel`, el servicio verifica:
  - Que el usuario autenticado tenga `ROLE_ADMIN`, **o** que `reservation.user.login` coincida con el usuario extraído de `SecurityContextHolder`.
- En `POST /api/reservations`, para Estudiantes y Profesores el titular se obtiene siempre del `SecurityContextHolder` (`RN-17`), nunca del cuerpo de la solicitud.
- En `GET /api/spaces/{id}/availability`, las franjas ocupadas retornan únicamente `startTime`, `endTime` y estado de ocupación; **no exponen** `email`, `login` ni datos personales del titular a otros usuarios no administradores.

### 3.3 Endpoints CRUD Genéricos que Deben Restringirse / Eliminarse (Prevención de Bypass de Reglas de Negocio)

Un CRUD estándar generado automáticamente por JHipster expone operaciones que permitirían a un usuario eludir validaciones de dominio (`RN-01` a `RN-22`). En AulaReserv se aplican las siguientes restricciones explícitas:

| Endpoint CRUD típico de JHipster                                | Riesgo si queda abierto                                                                                                                                                                                    | Control aplicado en AulaReserv                                                                                                                                                                                           |
| --------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `PUT /api/reservations/{id}` y `PATCH /api/reservations/{id}`   | Permitiría modificar `status` a `CONFIRMED` sin aprobación (`RN-21`), cambiar `userId` (`RN-17`), alterar `startTime`/`endTime` saltando reglas temporales/cupos o reactivar estados terminales (`RN-19`). | **Eliminados / no expuestos**. Las transiciones solo existen mediante acciones de dominio auditadas: `POST /api/reservations/{id}/cancel`, `POST /api/reservations/{id}/approve` y `POST /api/reservations/{id}/reject`. |
| `DELETE /api/reservations/{id}`                                 | Borraría físicamente el historial auditable y permitiría evadir trazabilidad de cancelaciones/rechazos.                                                                                                    | **Eliminado / no expuesto**. Toda baja lógica ocurre vía `POST /api/reservations/{id}/cancel` (`status = CANCELLED`).                                                                                                    |
| `POST /api/reservations` con entidad/DTO genérico               | Permitiría enviar `userId` de otro usuario (`RN-17`) o forzar `status = CONFIRMED` en espacios `requires_approval = true` (`ADR-02`).                                                                      | Usa `CreateReservationRequestDTO` restringido (`spaceId`, `startTime`, `endTime`, `purpose`); titular tomado de `SecurityContextHolder` y estado calculado en `ReservationService`.                                      |
| `GET /api/reservations` (listado sin filtro de titular)         | Expondría reservas de todos los usuarios a Estudiantes y Profesores (BOLA/IDOR).                                                                                                                           | Restringido a `@PreAuthorize("hasAuthority('ROLE_ADMIN')")`; usuarios no-admin consumen exclusivamente `GET /api/reservations/my`.                                                                                       |
| `GET /api/reservations/{id}`                                    | Acceso directo a reservas ajenas por ID secuencial (IDOR).                                                                                                                                                 | Verificación estricta de ownership en `ReservationService.findOne(id)` (`403 Forbidden` si no es titular ni `ROLE_ADMIN`).                                                                                               |
| `POST`, `PUT`, `PATCH`, `DELETE /api/spaces/**`                 | Permitiría a Estudiantes o Profesores crear/modificar espacios, quitar `professor_only`/`requires_approval` o borrar espacios con historial.                                                               | Restringidos a `@PreAuthorize("hasAuthority('ROLE_ADMIN')")` + validaciones `RN-01`, `RN-04`, `RN-05` en `SpaceService`.                                                                                                 |
| `GET /api/spaces` y `GET /api/spaces/{id}` sin filtro de estado | Mostraría espacios `MAINTENANCE` o `INACTIVE` a usuarios finales.                                                                                                                                          | `SpaceService` fuerza `status = AVAILABLE` para todo usuario no-admin (`RN-03`).                                                                                                                                         |

---

## 4. Validación de Entrada, Integridad y Protección contra Inyecciones

- **DTOs estrictos (Mitigación Mass Assignment / OWASP API3)**:
  - Entradas y salidas usan DTOs específicos (`CreateReservationRequestDTO`, `SpaceDTO`, `ReservationDTO`). Nunca se enlaza una entidad JPA directamente en un controlador.
- **Bean Validation (`jakarta.validation`)**:
  - Restricciones de longitud, obligatoriedad, rangos numéricos (`capacity >= 1`) y formatos válidos en todos los DTOs de entrada.
- **Prevención de SQL Injection**:
  - Uso exclusivo de Spring Data JPA / JPQL parametrizado y consultas nativas parametrizadas cuando sea necesario. Prohibida la concatenación de strings en queries.
- **Prevención de XSS**:
  - Aprovechar el saneamiento y escapado nativo de templates de Angular; prohibido el uso innecesario de `bypassSecurityTrustHtml`.
  - Encabezado `Content-Security-Policy (CSP)` restrictivo que impide scripts inline no autorizados.

---

## 5. Seguridad Web, Transporte y PWA

| Control              | Requisito en AulaReserv                                                                                                                                                                                                                  |
| -------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **HTTPS / TLS**      | Obligatorio en staging y producción (requisito también indispensable para habilitar Service Worker de la PWA).                                                                                                                           |
| **HSTS**             | `Strict-Transport-Security: max-age=31536000; includeSubDomains` en producción.                                                                                                                                                          |
| **CSP y Headers**    | `Content-Security-Policy`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY` (o `frame-ancestors 'none'`), `Referrer-Policy: strict-origin-when-cross-origin`, `Permissions-Policy`.                                            |
| **CORS**             | Lista blanca explícita de orígenes permitidos configurada por variable de entorno (`ALLOWED_ORIGINS`); nunca `*` con credenciales.                                                                                                       |
| **CSRF**             | Si se usa JWT en header `Authorization: Bearer` (sin cookies de sesión), CSRF puede deshabilitarse en API stateless; si se usan cookies `HttpOnly` o OAuth2 basado en sesión, habilitar protección CSRF con `CookieCsrfTokenRepository`. |
| **Caché PWA Segura** | El Service Worker (`ngsw-config.json`) **nunca** debe cachear respuestas de `/api/reservations/**`, `/api/account`, `/api/admin/**` ni tokens. Al cerrar sesión (`logout`), limpiar cualquier estado en memoria/storage del cliente.     |

---

## 6. Gestión de Secretos y Configuración

- Prohibido almacenar contraseñas, `JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET`, credenciales de PostgreSQL o API keys de ELK en `application.yml`, `application-prod.yml` o `docker-compose.yml` versionados.
- Uso de archivos `.env.example` con placeholders documentados; `.env` local siempre listado en `.gitignore`.
- En CI/CD, los secretos se administran únicamente mediante **GitHub Actions Secrets** con mínimo alcance por entorno.
- Rotación planificada del secreto JWT y contraseñas de base de datos sin necesidad de recompilar artefactos (Twelve-Factor Factor III).

---

## 7. Auditoría y Monitoreo de Seguridad (ELK — Implementado)

### Eventos registrados por `AuditEventLogger`

- **Dominio (`INFO`)**: `RESERVATION_CREATED`, `RESERVATION_APPROVED`, `RESERVATION_REJECTED`, `RESERVATION_CANCELLED` (emitidos vía `TransactionSynchronization.afterCommit()` para reflejar únicamente transacciones confirmadas).
- **Conflictos y validación (`WARN`)**: `RESERVATION_CONFLICT` (`409`), `INVALID_RESERVATION` (`400`).
- **Seguridad (`WARN`)**: `AUTHENTICATION_FAILED` (`401` desde `AuthenticateController` y `SecurityConfiguration.authenticationEntryPoint`), `ACCESS_DENIED` (`403` desde `SecurityConfiguration.accessDeniedHandler` y `ExceptionTranslator`).
- **Errores de aplicación (`ERROR`)**: `APPLICATION_ERROR` (`5xx` desde `ExceptionTranslator`).
- Todos incluyen `timestamp`, `level`, `application` (`aulareserv`), `event`, `correlationId` (`CorrelationIdFilter`), `message` y, cuando aplica, `reservationId` y `spaceId`.

### Datos que NUNCA aparecen en logs

- Contraseñas en claro o hashes `password_hash`.
- Encabezados `Authorization`, `Cookie`, `Set-Cookie` o tokens JWT completos.
- Secretos de entorno (`SPRING_DATASOURCE_PASSWORD`, `JHIPSTER_SECURITY_AUTHENTICATION_JWT_BASE64_SECRET`, `ELASTIC_PASSWORD`).
- Además de no ser registrados desde Java, el pipeline de Logstash (`src/main/docker/elk/logstash/pipeline/aulareserv.conf`) aplica saneamiento defensivo eliminando campos sensibles si aparecieran en eventos externos.

---

## 8. Matriz de Amenazas y Mitigaciones (STRIDE)

| Categoría STRIDE           | Amenaza Concreta en AulaReserv                                                                                                                                         | Mitigación Implementada                                                                                                                                                                               |
| -------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Spoofing**               | Estudiante intenta crear una reserva a nombre de un Profesor manipulando el JSON.                                                                                      | `RN-17`: `CreateReservationRequestDTO` no expone titular; `ReservationService` extrae el usuario desde `SecurityContextHolder`.                                                                       |
| **Tampering**              | Solicitudes concurrentes manipulan disponibilidad provocando double-booking o alteración de estados terminales.                                                        | `@Lock(PESSIMISTIC_WRITE)` sobre `Space` + restricción `EXCLUDE USING gist` (`ex_reservation_no_overlap`) en PostgreSQL + endpoints específicos de transición (sin `PUT`/`PATCH`/`DELETE` genéricos). |
| **Repudiation**            | Un Administrador aprueba, rechaza o cancela una reserva sin trazabilidad.                                                                                              | Campos `reviewedBy`/`reviewedAt`/`reviewReason` y `cancelledBy`/`cancelledAt`/`cancellationReason` persistidos en BD + eventos JSON auditados en ELK.                                                 |
| **Information Disclosure** | Usuario consulta `GET /api/reservations/{id}` de otro alumno o inspecciona caché PWA en equipo compartido.                                                             | Verificación de ownership en `ReservationService` (`403`) + cero `dataGroups` sobre `/api/**` en `ngsw-config.json` + limpieza de catálogo local en `LoginService.logout()`.                          |
| **Denial of Service**      | Acaparamiento masivo de espacios por un alumno o consultas sin paginación.                                                                                             | Cuotas configurables de reservas activas por rol (`RN-14`), ventana de anticipación (`RN-13`) y paginación obligatoria en endpoints de listado.                                                       |
| **Elevation of Privilege** | Visitante intenta auto-registrarse como `ROLE_ADMIN` en `/api/register`, o Estudiante/Profesor intenta crear `Space`, aprobar reservas o acceder a `/api/admin/users`. | `UserService.registerUser()` fuerza exclusivamente `ROLE_STUDENT` (`RN-22`) + `SecurityConfiguration` y `@PreAuthorize` + tests automatizados verificando `403`.                                      |

---

## 9. Controles de Seguridad en CI (GitHub Actions — Implementado)

Definidos en `.github/workflows/ci.yml` con principio de mínimo privilegio (`permissions: contents: read`) y sin `continue-on-error` en controles obligatorios:

- **SCA y Secret Scanning (`dependency-security`)**:
  - `npm audit --omit=dev --audit-level=critical` (reporte JSON completo de dependencias productivas en `target/security-reports/npm-audit-prod.json`, fallando en `CRITICAL`; los avisos `HIGH` de Angular `19.2.9` fijados por JHipster 8.11.0 que requieren migración mayor a Angular 21 quedan trazados en el reporte).
  - **Trivy** (`aquasecurity/trivy-action@v0.36.0`) en modo `fs` generando reporte JSON completo (`CRITICAL,HIGH,MEDIUM` sobre `pom.xml`, `package-lock.json` y código fuente) y aplicando gates bloqueantes (`exit-code: '1'`, sin `continue-on-error`) ante vulnerabilidades `CRITICAL` con parche disponible y ante cualquier secreto detectado en todas las severidades.
- **Análisis estático (`lint-and-unit` y `build-prod`)**:
  - ESLint + Prettier (`npm run lint`), Checkstyle (`0` violaciones), Spotless (`spotless:check`), ArchUnit (`TechnicalStructureTest`) y `modernizer-maven-plugin`.
- **Tests de seguridad automatizados (`integration-tests` y `e2e-tests`)**:
  - `SecurityAuthorizationIT`, `ReservationResourceIT`, `SpaceResourceIT`, `AccountResourceIT`, `UserResourceIT` y escenarios Playwright `E2E-07` / `E2E-08` validando `401`, `403`, anti-IDOR y bloqueo de escalación de privilegios.

---

## 10. Criterios de Aceptación de Seguridad

- **CA-SEC-01**: Ningún endpoint bajo `/api/spaces/**` (escritura), `/api/reservations/**` ni `/api/admin/**` responde `200` sin autenticación válida.
- **CA-SEC-02**: Existen tests automatizados que confirman `403 Forbidden` ante intentos de acceso cruzado de roles y de reservas de terceros.
- **CA-SEC-03**: El escaneo de secretos en el repositorio devuelve cero hallazgos y la configuración sensible ingresa 100% por variables de entorno.
- **CA-SEC-04**: Los logs inspeccionados en ELK registran eventos de autenticación y autorización sin exponer contraseñas ni tokens JWT.

---

## 11. Evidencia de Controles Implementados en Código

| Control de Seguridad                              | Implementación Real en el Repositorio                                                                                                                                                                                                                | Verificación Automatizada                                                                                |
| ------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------- |
| **Autenticación JWT stateless + BCrypt**          | `SecurityConfiguration.java`, `SecurityJwtConfiguration.java`, `AuthenticateController.java`                                                                                                                                                         | `AuthenticateControllerIT`, `TokenProviderTest`, `E2E-01`                                                |
| **RBAC en capas (HTTP + Método + Servicio)**      | `SecurityConfiguration.java` (`hasAuthority(ADMIN)` en `/api/admin/**`, `/api/users`, mutaciones `/api/spaces/**`, `approve`/`reject`), `@PreAuthorize` en `SpaceResource`/`ReservationResource`, validación `professorOnly` en `ReservationService` | `SecurityAuthorizationIT`, `SpaceResourceIT`, `ReservationResourceIT`, `E2E-07`                          |
| **Auto-registro seguro (`ROLE_STUDENT` forzado)** | `AccountResource.java`, `UserService.registerUser()`                                                                                                                                                                                                 | `AccountResourceIT`, `SecurityAuthorizationIT`                                                           |
| **Anti-IDOR / Ownership estricto**                | `ReservationService.findOne()`, `cancel()`, `create()` (identidad desde `SecurityUtils.getCurrentUserLogin()`)                                                                                                                                       | `ReservationServiceTest`, `ReservationResourceIT`, `E2E-08`                                              |
| **Headers HTTP de seguridad**                     | `SecurityConfiguration.java` (CSP, `X-Frame-Options: SAMEORIGIN`, `Referrer-Policy`, `Permissions-Policy`)                                                                                                                                           | `SecurityConfiguration` + `WebConfigurerTest`                                                            |
| **Caché PWA sin PII ni `/api/**`\*\*              | `ngsw-config.json` (0 `dataGroups`), `SpaceOfflineCatalogService`, `LoginService.logout()`                                                                                                                                                           | `space-offline-catalog.service.spec.ts`, `E2E-09`, `E2E-10`, inspección real en Chrome                   |
| **Observabilidad segura + ELK aislado**           | `LoggingConfiguration.java`, `CorrelationIdFilter.java`, `AuditEventLogger.java`, `src/main/docker/elk.yml` (puertos `127.0.0.1`, credenciales por env)                                                                                              | `StructuredLoggingTest`, validación en vivo en Kibana                                                    |
| **CI con mínimo privilegio y SCA**                | `.github/workflows/ci.yml` (`permissions: contents: read`, Trivy `vuln,secret`, `npm audit --omit=dev`)                                                                                                                                              | Validación YAML + ejecución local de pasos de lint/test/build (pendiente corrida remota tras `git push`) |
