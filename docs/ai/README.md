# Guía de Gobernanza y Uso de Claude Code — Microservicio Backend

Este documento describe la arquitectura de asistencia con IA configurada en este repositorio para **Java 25, Spring Boot 4.1, MyBatis, PostgreSQL y Redis**, orientada a mantener los estándares de arquitectura hexagonal y seguridad del equipo.

## 1. Mapa de Configuración del Repositorio

| Ruta                          | Propósito                                                                               | Control en Git          |
| :---------------------------- | :-------------------------------------------------------------------------------------- | :---------------------- |
| `.claude/CLAUDE.md`           | Mapa maestro del microservicio, patrones Backend y gobierno de BD (se carga siempre).   | Versionado              |
| `docs/ai/README.md`           | Documentación humana sobre gobernanza, responsables y ciclo de actualización.           | Versionado              |
| `docs/ia-backend.docx`        | Documento Word con toda la configuración de Claude Code; **generado** localmente, no se edita a mano. | Ignorado (`.gitignore`) |
| `docs/ai/generar-ia-backend.py` | Generador del `.docx` (Python 3.10+, solo biblioteca estándar).                       | Versionado              |
| `.claude/settings.json`       | Permisos granulares (`allow`, `ask`, `deny`) y registro de `hooks` automáticos.         | Versionado              |
| `.claude/settings.local.json` | Preferencias individuales de cada desarrollador en VS Code.                             | Ignorado (`.gitignore`) |
| `.claude/hooks/`              | Scripts deterministas (`validar-comandos-bash.sh` y `verificar-compilacion.sh`).        | Versionado              |
| `.claude/rules/`              | Reglas globales (`estandares-codigo.md`, `glosario.md`) y reglas por módulo (`paths:`). | Versionado              |
| `.claude/agents/`             | Subagentes especialistas por capa hexagonal (`@arquitecto-dominio`, etc.) y `@documentador-backend`. | Versionado              |
| `<servicio>/docs/`            | Documentación de arquitectura del microservicio, versionada con su código.               | Versionado              |
| `.claude/skills/`             | Flujos reutilizables (`/nuevo-endpoint`, `/solicitud-dba`, `/revision-pull-request`, `/analisis-impacto-contrato`, `/crear-adr`, `/escribir-pruebas`). | Versionado              |

## 2. Guardrails de Seguridad y Gobierno de Base de Datos

- **Separación Backend vs. DBA:** El microservicio **no ejecuta migraciones ni sentencias DDL** (`CREATE`, `ALTER`, `DROP`, `TRUNCATE`); lo único que hace sobre el esquema es lo que documenta `/solicitud-dba`. `.claude/settings.json` deniega escribir archivos `.sql` y carpetas `db/migration` y ejecutar herramientas de migración, y `.claude/hooks/validar-comandos-bash.sh` bloquea DDL enviado a clientes SQL (`psql`, `sqlplus`…), las herramientas de migración y la creación de scripts `.sql`. Las búsquedas de texto (`grep "DROP"`) no se bloquean para permitir auditorías. Ante cambios estructurales, se debe usar `/solicitud-dba`.
- **Credenciales externalizadas (`backend/backend-config/`, hermana de este repositorio):** Las conexiones a PostgreSQL y Redis viven fuera del repositorio en formato `.properties` con respaldo de variables de entorno (`${DB_URL:...}`). Cada servicio las importa desde `${BACKEND_CONFIG_DIR:../../backend-config}` (relativo a la carpeta del microservicio). Claude requiere confirmación explícita (`ask`) antes de leer o editar esa carpeta.
- **Privacidad en logs:** Está prohibido registrar datos personales (PII) o secretos; solo se permiten identificadores técnicos opacos (`orderId`, `correlationId`).

## 3. Flujo de Trabajo Recomendado en VS Code

1. **Nueva funcionalidad vertical:** Invoca `/nuevo-endpoint <descripción>` para coordinar en orden: Contrato OpenAPI → Dominio/Aplicación → Persistencia MyBatis/Redis → Auditoría ArchUnit.
2. **Requerimiento de nuevos objetos en BD:** Invoca `/solicitud-dba <descripción>` para generar la especificación técnica formal para el Administrador de Base de Datos.
3. **Cambios en contratos existentes:** Invoca `/analisis-impacto-contrato` antes de modificar `openapi/*.yaml`.
4. **Pruebas:** Invoca `/escribir-pruebas <clase o caso>` para generar pruebas con una regla por caso.
5. **Revisión previa a Pull Request:** Invoca `/revision-pull-request`, que delega en `@auditor-archunit` y ejecuta ArchUnit y pruebas.
6. **Decisiones de arquitectura:** Invoca `/crear-adr <tema>` y revisa las decisiones pendientes en `.claude/rules/adr-resumen.md`.
7. **Documentación del microservicio:** Invoca `/documentar <servicio>` tras cada cambio (lo hace `/nuevo-endpoint` en su Fase 5) y `/documentar <servicio> release <version>` antes de etiquetar. La documentación vive en `<servicio>/docs/`, se versiona con Git y registra la versión documentada en el frontmatter (`serviceVersion`, `apiVersion`, `documentedCommit`) y en `CHANGELOG.md`.

## 4. Responsables y Ciclo de Revisión

- **Responsables de mantenimiento:** Tech Lead / Arquitecto Backend del microservicio.
- **Cuándo actualizar `.claude/`:**
  - Al incorporar una nueva dependencia o patrón transversal en `pom.xml`.
  - Cuando `@auditor-archunit` o una revisión de PR detecte un antipatrón recurrente (convertirlo en regla en `.claude/rules/` o prueba en `HexagonalArchitectureTest`).
  - Al actualizar versiones mayores de Java, Spring Boot o esquemas de contrato OpenAPI.
- **Solo a pedido:** `docs/ia-backend.docx` no se regenera tras cada cambio en `.claude/`. Cuando se necesite la guía actualizada, ejecuta `/actualizar-guia-ia` (o `python docs/ai/generar-ia-backend.py` desde la raíz). Al abrirlo en Word, acepta actualizar los campos para recalcular el índice.
