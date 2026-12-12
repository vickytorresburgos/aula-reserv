# AGENTS.md — AulaReserv

## Contexto

AulaReserv es una aplicación de gestión y reserva de espacios universitarios desarrollada como proyecto para un examen final de Ingeniería en Informática.

El objetivo es demostrar la integración de JHipster, PWA, pruebas unitarias, pruebas E2E con Playwright, ELK, integración continua, seguridad y Twelve-Factor App.

## Arquitectura

- Monolito generado con JHipster.
- Frontend Angular.
- Backend Spring Boot.
- PostgreSQL como base de datos.
- Liquibase para migraciones.
- Maven para gestionar dependencias backend.
- Spring Security y JWT.
- Docker Compose para servicios de infraestructura.
- GitHub Actions para integración continua.

## Instrucciones de trabajo

1. Leer los documentos de `/docs` antes de implementar una funcionalidad.
2. Inspeccionar el código existente antes de modificarlo.
3. Trabajar únicamente sobre la etapa solicitada.
4. Mantener las convenciones y la arquitectura generada por JHipster.
5. Verificar la compatibilidad de las dependencias utilizando documentación oficial.
6. No incorporar dependencias innecesarias.
7. No implementar funcionalidades que estén fuera del MVP.
8. No modificar ni eliminar tests para ocultar errores.
9. No deshabilitar controles de seguridad para solucionar problemas funcionales.
10. No almacenar credenciales, tokens ni secretos en el repositorio.
11. Mantener la lógica de negocio en la capa de servicios.
12. Implementar las validaciones y autorizaciones en el backend, independientemente del frontend.
13. Implementar pruebas para cada regla de negocio.
14. No afirmar que una funcionalidad funciona sin haberla verificado.
15. No ejecutar comandos destructivos ni publicar cambios remotos sin autorización.
16. Documentar las decisiones técnicas relevantes.
17. Priorizar soluciones simples, mantenibles y comprensibles.

## Protocolo de ejecución

Antes de implementar:

- Identificar los requerimientos involucrados.
- Analizar los archivos existentes.
- Presentar un plan de modificaciones.
- Identificar riesgos y dependencias.

Durante la implementación:

- Realizar cambios incrementales.
- Mantener el proyecto compilable.
- Incorporar pruebas.
- Respetar las reglas de negocio y seguridad.

Al finalizar:

- Ejecutar las verificaciones correspondientes.
- Informar los archivos creados y modificados.
- Informar los comandos ejecutados y sus resultados reales.
- Informar errores o problemas pendientes.
- Explicar las decisiones de diseño.
- Actualizar el estado de la etapa en IMPLEMENTATION_PLAN.md.
- Proponer un mensaje de commit.
- Detenerse antes de comenzar la siguiente etapa.

## Definition of Done

Una tarea se considera terminada únicamente cuando:

- Cumple todos sus criterios de aceptación.
- El código compila.
- Las pruebas correspondientes pasan.
- No introduce regresiones conocidas.
- La documentación está actualizada.
- Los cambios pueden ser explicados y defendidos por la estudiante.
