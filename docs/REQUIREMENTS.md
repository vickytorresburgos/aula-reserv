# Especificación de Requerimientos — AulaReserv

## 1. Introducción y Alcance

### 1.1 Propósito

Definir los requerimientos funcionales (RF), requerimientos no funcionales (RNF), casos de uso, matriz de permisos y criterios de aceptación de **AulaReserv**, una aplicación web progresiva para la gestión y reserva de espacios universitarios.

### 1.2 Alcance Incluido (In-Scope)

- Autenticación JWT stateless, auto-registro público de estudiantes y administración de usuarios/roles reutilizando el módulo `User` de JHipster (`ADR-01`, `ADR-05`, `ADR-10`).
- Administración de espacios universitarios (`Space`): alta, consulta, edición, restricción por rol (`professor_only`), requerimiento de aprobación (`requires_approval`) y cambio de estado operativo.
- Consulta de disponibilidad de espacios por fecha, franja horaria (`08:00–21:00`, bloques de 1 hora), tipo y capacidad.
- Gestión del ciclo de vida de reservas (`Reservation`): creación con validación anti-solapamiento, flujo de aprobación manual (`PENDING` -> `CONFIRMED`/`REJECTED`) para espacios que lo requieran (`ADR-02`), consulta propia/global según rol y cancelación sin plazo mínimo restrictivo (`ADR-09`).
- Experiencia Progressive Web App (PWA): instalabilidad, manifiesto web, Service Worker y manejo seguro del estado sin conexión.
- Observabilidad centralizada mediante stack ELK y calidad continua mediante tests unitarios, integración, Playwright E2E y GitHub Actions.

### 1.3 Fuera de Alcance (Out-of-Scope)

Confirmado en `ADR-10`, las siguientes funcionalidades **no forman parte** de esta versión:

- Gestión académica (materias, cátedras, comisiones, planes de estudio o importación automática de horarios desde sistemas SIU/ERP).
- Reservas recurrentes/periódicas automáticas.
- Gestión de equipamiento individual por aula (proyectores, PCs, mobiliario) o reportes de incidencias de mantenimiento.
- Pagos, aranceles, penalizaciones monetarias o sistemas de cuotas económicas.
- Notificaciones por email/SMTP, push, SMS o mensajería en tiempo real.
- Control de acceso físico (cerraduras inteligentes, check-in por QR/NFC).
- Integración con SSO/LDAP externo (Keycloak/OAuth2).
- Aplicaciones móviles nativas (Android/iOS).

---

## 2. Actores del Sistema

| Actor                      | Rol Técnico (`ADR-05`) | Descripción                                                                                                                                                                                                                                                                                                                                          |
| -------------------------- | ---------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Usuario No Autenticado** | `ANONYMOUS`            | Visitante que accede a la pantalla de inicio de sesión, al formulario de auto-registro público y a los recursos públicos mínimos de la PWA. No puede consultar espacios, disponibilidad ni reservas.                                                                                                                                                 |
| **Estudiante**             | `ROLE_STUDENT`         | Alumno universitario autenticado (puede darse de alta vía auto-registro). Explora espacios disponibles habilitados (`professor_only = false`), consulta disponibilidad, crea reservas dentro de sus cuotas y gestiona (ve/cancela) únicamente sus propias reservas.                                                                                  |
| **Profesor**               | `ROLE_TEACHER`         | Docente universitario autenticado (rol asignado por Administrador). Explora todos los espacios disponibles, crea reservas incluyendo espacios restringidos a docentes (`professor_only = true`) dentro de sus cuotas y gestiona sus propias reservas.                                                                                                |
| **Administrador**          | `ROLE_ADMIN`           | Personal de gestión universitaria. Administra usuarios y roles (vía JHipster), gestiona el catálogo completo de espacios (`Space`), visualiza todas las reservas, aprueba o rechaza reservas `PENDING` en espacios con `requires_approval = true`, cancela reservas de cualquier usuario con motivo auditado y accede a monitoreo/salud del sistema. |

---

## 3. Requerimientos Funcionales (RF)

### 3.1 Gestión de Usuarios y Autenticación (Reutilizando JHipster `User`)

- **RF-01 — Autenticación JWT de usuarios**: El sistema debe permitir a usuarios registrados autenticarse con credenciales válidas mediante JWT stateless nativo de JHipster (`ADR-01`).
- **RF-02 — Auto-registro público de Estudiantes**: El sistema debe permitir el auto-registro de nuevos usuarios reutilizando `/api/register` de JHipster, asignando obligatoriamente y en exclusiva el rol `ROLE_STUDENT` desde el backend (`ADR-10`, `RN-22`).
- **RF-03 — Gestión de perfil propio**: Todo usuario autenticado (`ROLE_STUDENT`, `ROLE_TEACHER`, `ROLE_ADMIN`) debe poder consultar sus datos básicos de cuenta y cambiar su contraseña mediante los endpoints estándar de JHipster.
- **RF-04 — Administración de usuarios y roles**: El Administrador debe poder crear, listar, editar, activar/desactivar usuarios y asignar roles exclusivos (`ROLE_STUDENT`, `ROLE_TEACHER`, `ROLE_ADMIN`) reutilizando `User` y `/api/admin/users` de JHipster (`ADR-05`).

### 3.2 Gestión de Espacios (`Space`)

- **RF-05 — Alta de espacio**: El Administrador debe poder registrar un nuevo espacio universitario indicando: código único, nombre, tipo de espacio, ubicación (edificio/piso), capacidad máxima, descripción breve, estado operativo, si es exclusivo de profesores (`professor_only`) y si requiere aprobación manual (`requires_approval`).
- **RF-06 — Modificación de espacio**: El Administrador debe poder actualizar los atributos de un espacio existente, incluyendo cambiar su estado (`AVAILABLE`, `MAINTENANCE`, `INACTIVE`), `professor_only` y `requires_approval`.
- **RF-07 — Baja lógica / desactivación de espacio**: El Administrador debe poder desactivar o eliminar un espacio respetando la integridad histórica y las reglas frente a reservas futuras activas (`RN-04`, `RN-05`).
- **RF-08 — Consulta y filtrado de espacios**: Todo usuario autenticado debe poder listar y filtrar espacios por tipo, capacidad mínima, ubicación, estado (según rol) y búsqueda por nombre/código, visualizando claramente si el espacio requiere aprobación manual.
- **RF-09 — Consulta de disponibilidad por espacio y rango temporal**: Todo usuario autenticado debe poder consultar qué espacios están libres para una fecha y franja horaria (bloques de 1 hora entre `08:00` y `21:00`), y visualizar las franjas ocupadas (`CONFIRMED` y `PENDING`) de un espacio específico sin exponer datos personales de otros usuarios.

### 3.3 Gestión de Reservas (`Reservation`)

- **RF-10 — Creación de reserva**: Estudiantes, Profesores y Administradores deben poder crear una reserva seleccionando un espacio, fecha/hora de inicio y fin en bloques exactos de 1 hora dentro de `08:00–21:00` (sin límite máximo de duración dentro de la franja) y motivo, sujeta a reglas de negocio (`docs/BUSINESS_RULES.md`). Si `space.requires_approval = true` y el solicitante no es Administrador, la reserva se crea en estado `PENDING`; en caso contrario se crea directamente en estado `CONFIRMED` (`ADR-02`).
- **RF-11 — Prevención estricta de solapamientos**: El sistema debe impedir la creación de reservas que se solapen total o parcialmente con otra reserva activa (`CONFIRMED` o `PENDING`) para el mismo espacio, incluso ante solicitudes concurrentes.
- **RF-12 — Consulta de reservas propias**: Estudiantes y Profesores deben poder listar, filtrar (por estado y rango de fechas) y ver el detalle exclusivamente de sus propias reservas, incluyendo estado de aprobación o motivo de rechazo/cancelación administrativa si aplica.
- **RF-13 — Consulta global de reservas y bandeja de pendientes**: El Administrador debe poder listar y filtrar todas las reservas del sistema (por espacio, usuario, rol, estado —incluyendo filtro rápido de `PENDING`— y rango de fechas).
- **RF-14 — Cancelación de reserva propia**: Todo usuario autenticado debe poder cancelar cualquiera de sus propias reservas activas (`CONFIRMED` o `PENDING`) antes de su inicio **sin plazo mínimo de antelación** (`ADR-09`, `RN-15`), liberando inmediatamente la franja horaria.
- **RF-15 — Aprobación, rechazo y cancelación administrativa de reservas**: El Administrador debe poder:
  - Aprobar una reserva `PENDING` pasándola a `CONFIRMED` (`ADR-02`).
  - Rechazar una reserva `PENDING` pasándola a `REJECTED` registrando obligatoriamente un motivo de rechazo, liberando la franja horaria.
  - Cancelar cualquier reserva activa (`CONFIRMED` o `PENDING`) registrando obligatoriamente un motivo de cancelación administrativa (`RN-16`).

### 3.4 Progressive Web App (PWA) y Experiencia de Usuario

- **RF-16 — Instalabilidad PWA**: La aplicación Angular debe proveer Web App Manifest válido, íconos y Service Worker para permitir su instalación en navegadores de escritorio y móviles.
- **RF-17 — Comportamiento ante pérdida de conectividad**: Ante ausencia de red, la aplicación debe cargar el App Shell, informar claramente el estado offline y bloquear acciones de escritura para evitar inconsistencias (`ADR-06`).

### 3.5 Auditoría y Operación

- **RF-18 — Registro auditable de eventos críticos**: Toda operación relevante (autenticación, auto-registro, acceso denegado, alta/edición/desactivación de espacios, creación/aprobación/rechazo/cancelación de reservas) debe generar logs estructurados correlacionables hacia el stack ELK.

---

## 4. Casos de Uso

### 4.1 Diagrama de Casos de Uso y Actores

```mermaid
flowchart LR
    Anon["No Autenticado"]
    Estudiante["Estudiante"]
    Profesor["Profesor"]
    Admin["Administrador"]

    subgraph Auth["Autenticación y Usuarios (JHipster)"]
        CU00["CU-00: Auto-registrarse como Estudiante"]
        CU01["CU-01: Iniciar sesión"]
        CU09["CU-09: Administrar usuarios y roles"]
    end

    subgraph Spaces["Gestión de Espacios"]
        CU02["CU-02: Consultar espacios y disponibilidad"]
        CU07["CU-07: Crear y editar espacios"]
        CU08["CU-08: Cambiar estado / desactivar espacio"]
    end

    subgraph Reservations["Gestión de Reservas"]
        CU03["CU-03: Crear reserva"]
        CU04["CU-04: Consultar mis reservas"]
        CU05["CU-05: Cancelar reserva propia"]
        CU06["CU-06: Gestionar reservas (aprobar, rechazar, cancelar)"]
    end

    Anon --> CU00
    Anon --> CU01

    Estudiante --> CU01
    Estudiante --> CU02
    Estudiante --> CU03
    Estudiante --> CU04
    Estudiante --> CU05

    Profesor --> CU01
    Profesor --> CU02
    Profesor --> CU03
    Profesor --> CU04
    Profesor --> CU05

    Admin --> CU01
    Admin --> CU02
    Admin --> CU03
    Admin --> CU06
    Admin --> CU07
    Admin --> CU08
    Admin --> CU09
```

### 4.2 Especificación de Casos de Uso Principales

#### CU-00 — Auto-registrarse como Estudiante

- **Actores**: Usuario No Autenticado (`ANONYMOUS`).
- **Precondiciones**: Login y correo electrónico no registrados previamente en `jhi_user`.
- **Flujo principal**:
  1. El visitante completa login, email, nombre, apellido y contraseña en la pantalla de registro.
  2. El frontend envía `POST /api/register`.
  3. El backend valida unicidad de login/email y política de contraseña, ignora cualquier rol enviado en la solicitud y crea el `User` en `jhi_user` asignando exclusivamente `ROLE_STUDENT` (`RN-22`).
  4. El sistema registra el evento `USER_SELF_REGISTERED` en ELK y devuelve `201 Created`.
- **Flujos alternativos**:
  - Login o email ya existente: responde `400 Bad Request` / `409 Conflict` según convención JHipster.

#### CU-01 — Iniciar sesión

- **Actores**: Estudiante, Profesor, Administrador.
- **Precondiciones**: El usuario existe en `jhi_user` y está activo (`activated = true`).
- **Flujo principal**:
  1. El usuario ingresa credenciales en la pantalla de login.
  2. El frontend envía `POST /api/authenticate`.
  3. Spring Security valida credenciales y estado de la cuenta.
  4. El sistema emite un token JWT firmado (`ADR-01`), registra `AUTH_LOGIN_SUCCESS` en ELK y redirige a la vista principal según rol.
- **Flujos alternativos**:
  - Credenciales inválidas o cuenta desactivada: responde `401 Unauthorized` con mensaje genérico y registra `AUTH_LOGIN_FAILURE` en ELK.

#### CU-02 — Consultar espacios y disponibilidad

- **Actores**: Estudiante, Profesor, Administrador.
- **Precondiciones**: Usuario autenticado.
- **Flujo principal**:
  1. El usuario accede al catálogo de espacios y aplica filtros (fecha, franja horaria, tipo, capacidad, ubicación).
  2. El sistema retorna los espacios `AVAILABLE` visibles para el rol (ocultando o señalando `professor_only` según permisos; el Administrador ve además `MAINTENANCE` e `INACTIVE`) e indica si el espacio requiere aprobación manual (`requires_approval`).
  3. Al consultar un espacio, el sistema muestra los bloques horarios de 1 hora entre `08:00` y `21:00` indicando cuáles están libres y cuáles ocupados (`CONFIRMED`/`PENDING`), sin revelar datos privados de otros usuarios.

#### CU-03 — Crear reserva

- **Actores**: Estudiante, Profesor, Administrador.
- **Precondiciones**: Usuario autenticado y activo; espacio existente y en estado `AVAILABLE`.
- **Flujo principal**:
  1. El usuario selecciona espacio, fecha, hora de inicio y fin (bloques exactos de 1 hora dentro de `08:00–21:00`, sin tope de duración) y motivo.
  2. El frontend envía `POST /api/reservations`.
  3. El backend valida JWT, rol sobre `professor_only`, reglas temporales, cuotas activas configurables y ausencia de solapamiento con reservas `CONFIRMED` o `PENDING` dentro de una transacción segura en PostgreSQL.
  4. Determina el estado inicial: `PENDING` si `space.requires_approval = true` y el solicitante no es `ROLE_ADMIN`; `CONFIRMED` en caso contrario (`ADR-02`).
  5. Persiste la entidad `Reservation` asignando siempre el `User` del contexto de seguridad (`RN-17`), emite log estructurado y devuelve `201 Created`.
- **Flujos alternativos**:
  - Solapamiento detectado (incluyendo carrera concurrente): `409 Conflict`.
  - Incumplimiento de regla temporal (`08:00–21:00`, bloque distinto de 1h) o cuota superada: `400 Bad Request` / `422 Unprocessable Entity`.
  - Estudiante intenta reservar un espacio `professor_only = true`: `403 Forbidden`.

#### CU-04 — Consultar mis reservas

- **Actores**: Estudiante, Profesor (y Administrador para sus propias reservas).
- **Precondiciones**: Usuario autenticado.
- **Flujo principal**:
  1. El usuario accede a "Mis Reservas".
  2. El backend devuelve únicamente las reservas cuyo `user` coincide con el principal autenticado, permitiendo filtrar por estado (`PENDING`, `CONFIRMED`, `REJECTED`, `CANCELLED`, `COMPLETED`) y rango de fechas.

#### CU-05 — Cancelar reserva propia

- **Actores**: Estudiante, Profesor, Administrador.
- **Precondiciones**: Usuario autenticado; la reserva existe, pertenece al usuario, está activa (`CONFIRMED` o `PENDING`) y no ha iniciado (`now < startTime`).
- **Flujo principal**:
  1. El usuario solicita cancelar la reserva seleccionada (sin restricción de antelación mínima, `ADR-09`).
  2. El backend verifica propiedad (ownership), estado activo y que la reserva no haya iniciado.
  3. Actualiza el estado a `CANCELLED`, registra timestamp y actor, libera de inmediato los bloques horarios y devuelve `200 OK`.
- **Flujos alternativos**:
  - Intento de cancelar reserva de otro usuario por un no-administrador: `403 Forbidden` + evento de seguridad en ELK.
  - Reserva ya iniciada o en estado terminal (`CANCELLED`, `REJECTED`, `COMPLETED`): `409 Conflict`.

#### CU-06 — Gestionar reservas globales (Aprobar, Rechazar, Cancelar)

- **Actores**: Administrador.
- **Precondiciones**: Usuario autenticado con `ROLE_ADMIN`.
- **Flujo principal**:
  1. El Administrador accede al panel global de reservas (con vista/filtro destacado de solicitudes `PENDING`).
  2. Puede ejecutar una de tres acciones auditadas:
     - **Aprobar (`PENDING` -> `CONFIRMED`)**: confirma la reserva y registra `reviewedBy` y `reviewedAt`.
     - **Rechazar (`PENDING` -> `REJECTED`)**: ingresa motivo obligatorio de rechazo (`reviewReason`), registra `reviewedBy`/`reviewedAt` y libera la franja horaria.
     - **Cancelar (`CONFIRMED`/`PENDING` -> `CANCELLED`)**: ingresa motivo obligatorio (`cancellationReason`), registra `cancelledBy`/`cancelledAt` y libera la franja horaria.
  3. El sistema emite el evento de auditoría correspondiente hacia ELK.

#### CU-07 — Crear y editar espacios

- **Actores**: Administrador.
- **Precondiciones**: Usuario autenticado con `ROLE_ADMIN`.
- **Flujo principal**:
  1. El Administrador crea o edita un `Space` configurando código único, nombre, tipo, ubicación, capacidad, descripción, estado, `professor_only` y `requires_approval`.
  2. El backend valida las reglas `RN-01` y `RN-02`, persiste en PostgreSQL y emite evento de auditoría.

#### CU-08 — Cambiar estado o desactivar espacio

- **Actores**: Administrador.
- **Precondiciones**: Usuario autenticado con `ROLE_ADMIN`; espacio existente.
- **Flujo principal**:
  1. El Administrador solicita cambiar un espacio a `MAINTENANCE` o `INACTIVE` (o su baja).
  2. El backend verifica historial (`RN-04`) y existencia de reservas futuras activas (`CONFIRMED` o `PENDING`, `RN-05`).
  3. Si no hay conflictos pendientes, aplica el cambio de estado impidiendo nuevas reservas sobre ese espacio.

#### CU-09 — Administrar usuarios y roles

- **Actores**: Administrador.
- **Precondiciones**: Usuario autenticado con `ROLE_ADMIN`.
- **Flujo principal**:
  1. El Administrador accede a la administración de usuarios de JHipster.
  2. Crea, activa/desactiva o edita un `User`, pudiendo promover una cuenta auto-registrada de `ROLE_STUDENT` a `ROLE_TEACHER` o `ROLE_ADMIN`.
  3. El sistema persiste en `jhi_user` / `jhi_user_authority` y registra auditoría en ELK.

---

## 5. Matriz de Permisos (RBAC + Ownership)

| Recurso / Operación                                         | Anónimo | Estudiante (`ROLE_STUDENT`) | Profesor (`ROLE_TEACHER`) | Administrador (`ROLE_ADMIN`) | Condición / Regla Especial                                                                          |
| ----------------------------------------------------------- | :-----: | :-------------------------: | :-----------------------: | :--------------------------: | --------------------------------------------------------------------------------------------------- |
| Auto-registro público (`/api/register`)                     |   Sí    |             No              |            No             |              No              | Asigna exclusivamente `ROLE_STUDENT` (`ADR-10`, `RN-22`)                                            |
| Iniciar sesión (`/api/authenticate`)                        |   Sí    |             Sí              |            Sí             |              Sí              | Cuenta debe estar `activated = true`                                                                |
| Ver / editar perfil propio y contraseña                     |   No    |             Sí              |            Sí             |              Sí              | Solo su propio `User` (`ADR-05`)                                                                    |
| Listar / crear / editar / desactivar `User` y cambiar roles |   No    |             No              |            No             |              Sí              | Reutiliza `/api/admin/users` de JHipster                                                            |
| Listar espacios `AVAILABLE` y ver disponibilidad            |   No    |             Sí              |            Sí             |              Sí              | No expone datos personales de otros reservantes                                                     |
| Listar espacios `MAINTENANCE` / `INACTIVE`                  |   No    |             No              |            No             |              Sí              | Solo gestión administrativa                                                                         |
| Crear / editar / cambiar estado / eliminar `Space`          |   No    |             No              |            No             |              Sí              | Incluye `professor_only` y `requires_approval` (`RN-01` a `RN-05`)                                  |
| Crear `Reservation` en espacio `professor_only = false`     |   No    |             Sí              |            Sí             |              Sí              | Sujeto a cuotas configurables (`ADR-03`); estado `PENDING` si `requires_approval = true` (no-admin) |
| Crear `Reservation` en espacio `professor_only = true`      |   No    |             No              |            Sí             |              Sí              | `403 Forbidden` para `ROLE_STUDENT` (`ADR-03`)                                                      |
| Crear `Reservation` en nombre de otro usuario               |   No    |             No              |            No             |              No              | El backend asigna siempre el `User` autenticado (`RN-17`)                                           |
| Ver detalle / listar reservas propias                       |   No    |             Sí              |            Sí             |              Sí              | Ownership validado en backend                                                                       |
| Ver detalle / listar reservas de terceros                   |   No    |             No              |            No             |              Sí              | Prevención estricta de IDOR/BOLA                                                                    |
| Cancelar reserva propia                                     |   No    |             Sí              |            Sí             |              Sí              | Sin plazo mínimo de antelación; antes de `startTime` (`ADR-09`, `RN-15`)                            |
| Aprobar / rechazar reserva `PENDING`                        |   No    |             No              |            No             |              Sí              | Motivo obligatorio al rechazar (`ADR-02`, `RN-21`)                                                  |
| Cancelar reserva de terceros                                |   No    |             No              |            No             |              Sí              | Motivo obligatorio (`RN-16`) + log de auditoría                                                     |
| Consultar Actuator / Métricas / Salud detallada             |   No    |             No              |            No             |              Sí              | `/management/health` público solo agregado UP/DOWN para probes                                      |

---

## 6. Requerimientos No Funcionales (RNF)

| ID         | Categoría                    | Requerimiento                                                                                                                                                                                                                        | Criterio de Verificación                                                                                                                                                       |
| ---------- | ---------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| **RNF-01** | Consistencia y Concurrencia  | El sistema debe garantizar cero reservas solapadas (`CONFIRMED` o `PENDING`) sobre un mismo espacio incluso bajo alta concurrencia simultánea.                                                                                       | Test de integración concurrente contra PostgreSQL real con N hilos simultáneos intentando reservar mismo espacio y franja: exactamente 1 éxito (`201`) y N-1 rechazos (`409`). |
| **RNF-02** | Rendimiento                  | Las consultas de disponibilidad y listado paginado de espacios/reservas deben responder en < 500 ms (p95) bajo carga nominal universitaria.                                                                                          | Pruebas de integración/perfilado y verificación de índices en PostgreSQL sobre `(space_id, start_time, end_time)` y `(user_id, status)`.                                       |
| **RNF-03** | Seguridad                    | Cumplimiento de controles clave de OWASP Top 10 y OWASP API Security (JWT stateless robusto, RBAC en backend, auto-registro sin escalación de privilegios, prevención IDOR/BOLA, DTOs, headers de seguridad, cero secretos en repo). | Tests de integración de seguridad (401/403/auto-registro), checklist de `docs/SECURITY.md` y chequeos automatizados en GitHub Actions.                                         |
| **RNF-04** | Observabilidad (ELK)         | Todos los logs de aplicación y eventos de auditoría deben emitirse en JSON estructurado hacia `stdout` con `correlationId`, nivel, timestamp ISO-8601 y metadatos de dominio, listos para ingesta en Kibana.                         | Verificación en entorno Docker Compose con stack ELK activo: eventos de reserva, aprobación/rechazo y seguridad indexados en Kibana.                                           |
| **RNF-05** | Capacidades PWA              | La aplicación Angular debe cumplir criterios de instalabilidad PWA (Web App Manifest, Service Worker activo, diseño responsive y manejo offline seguro).                                                                             | Verificación con Playwright + auditoría Lighthouse PWA.                                                                                                                        |
| **RNF-06** | Portabilidad (Twelve-Factor) | La aplicación debe poder ejecutarse en desarrollo, CI y producción sin modificar código fuente, variando únicamente variables de entorno y servicios adjuntos.                                                                       | Validación completa contra el checklist de `docs/TWELVE_FACTORS.md`.                                                                                                           |
| **RNF-07** | Calidad y Automatización     | El repositorio debe contar con pipeline CI en GitHub Actions que ejecute build, lint, tests unitarios, integración y Playwright E2E en cada Pull Request.                                                                            | Pipeline ejecutándose automáticamente en PRs hacia `main` bloqueando merges en rojo.                                                                                           |
| **RNF-08** | Mantenibilidad y Migraciones | El esquema de PostgreSQL debe versionarse íntegramente con Liquibase y el código debe respetar la separación de capas (Web -> Service -> Repository).                                                                                | Arranque limpio sobre base PostgreSQL vacía ejecutando Liquibase sin errores.                                                                                                  |
| **RNF-09** | Usabilidad y Accesibilidad   | La interfaz debe ser responsive (móvil y escritorio), clara en mensajes de error de reglas de negocio y accesible por teclado.                                                                                                       | Validación en Playwright en viewports desktop y mobile.                                                                                                                        |
| **RNF-10** | Trazabilidad Temporal        | Todas las fechas/horas persistidas en base de datos deben almacenarse en UTC (`Instant` / `TIMESTAMPTZ`), aplicando la zona horaria institucional configurable para evaluar `08:00–21:00` y bloques de 1 hora.                       | Tests unitarios e integración con horarios límite (`08:00`, `21:00`) y `Clock` inyectable.                                                                                     |

---

## 7. Criterios de Aceptación (CA)

### CA-01 — Reserva válida en espacio sin aprobación (RF-10, RF-11)

- **Dado** un usuario autenticado (`Estudiante` o `Profesor`) y un espacio `SALA-01` (`AVAILABLE`, `professor_only = false`, `requires_approval = false`) sin reservas entre `10:00` y `13:00` del día siguiente,
- **Cuando** solicita reservar `SALA-01` de `10:00` a `13:00` (3 bloques de 1 hora, sin tope de duración),
- **Entonces** el sistema crea la reserva con respuesta `201 Created` en estado `CONFIRMED`, la muestra en "Mis Reservas" y marca `10:00–13:00` como ocupada.

### CA-02 — Reserva en espacio con aprobación manual (`ADR-02`, RF-10, RF-15)

- **Dado** un espacio `AUD-01` con `requires_approval = true` y un `Profesor` autenticado,
- **Cuando** el Profesor crea una reserva válida de `14:00` a `16:00`,
- **Entonces** la reserva se crea en estado `PENDING` bloqueando esa franja ante nuevos intentos; cuando el Administrador la aprueba pasa a `CONFIRMED`, o cuando la rechaza con motivo obligatorio pasa a `REJECTED` liberando inmediatamente `14:00–16:00`.

### CA-03 — Rechazo de reserva solapada y concurrencia (RF-11, RNF-01)

- **Dado** un espacio `LAB-02` que ya posee una reserva activa (`CONFIRMED` o `PENDING`) de `14:00` a `16:00`, o dos solicitudes concurrentes para la misma franja,
- **Cuando** se solicita reservar `LAB-02` de `15:00` a `17:00` (o se envían peticiones simultáneas),
- **Entonces** solo una reserva prevalece y la solicitud en conflicto recibe `409 Conflict`.

### CA-04 — Reservas contiguas y bloques horarios estrictos (`ADR-09`, RN-08, RN-09, RN-10)

- **Dado** un espacio `SALA-01` con una reserva activa de `10:00` a `11:00`,
- **Cuando** un usuario reserva `11:00` a `12:00`, el sistema lo permite (`201 Created`); **cuando** intenta reservar `10:30` a `11:30` (bloque no alineado a 1 hora) o `20:00` a `22:00` (fuera de `08:00–21:00`), el sistema lo rechaza (`400`/`422`).

### CA-05 — Auto-registro seguro y control de autorización por rol/ownership (`ADR-05`, `ADR-10`, RNF-03)

- **Dado** un visitante que se auto-registra vía `/api/register` (incluso manipulando el JSON para incluir `ROLE_ADMIN`),
- **Cuando** completa el registro e inicia sesión,
- **Entonces** la cuenta creada posee exclusivamente `ROLE_STUDENT`, recibe `403 Forbidden` si intenta reservar un espacio `professor_only = true`, crear espacios (`POST /api/spaces`), aprobar reservas o acceder a reservas de otro usuario.

### CA-06 — Cancelación propia sin plazo mínimo y liberación inmediata (`ADR-09`, RF-14)

- **Dado** un usuario con una reserva futura en estado `CONFIRMED` o `PENDING` (incluso faltando pocos minutos para `startTime`),
- **Cuando** cancela su reserva antes de `startTime`,
- **Entonces** cambia a `CANCELLED` y la franja horaria vuelve a quedar inmediatamente disponible.

### CA-07 — Desactivación segura de espacio con reservas futuras (RF-07, RN-05)

- **Dado** un espacio con al menos una reserva futura activa (`CONFIRMED` o `PENDING`),
- **Cuando** el Administrador intenta eliminarlo físicamente o pasarlo a `INACTIVE` sin resolver sus reservas futuras,
- **Entonces** el sistema bloquea la operación e informa las reservas afectadas para su gestión controlada.

### CA-08 — Comportamiento PWA offline seguro, ELK y pipeline CI (RF-16 a RF-18, RNF-04 a RNF-07)

- **Dado** la PWA cargada en un navegador sin conectividad,
- **Cuando** el usuario intenta operar offline, el App Shell permanece usable con aviso claro y acciones de escritura bloqueadas; online, los eventos JSON se indexan en ELK sin secretos y el pipeline GitHub Actions valida unitarios, integración y Playwright E2E en verde.
