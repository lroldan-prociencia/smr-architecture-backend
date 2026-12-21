---
name: solicitud-dba
description: Genera una especificación técnica estandarizada en español para el Administrador de Base de Datos (DBA) cuando un requerimiento necesita nuevas tablas, columnas, índices, vistas, funciones o procedimientos almacenados, con una propuesta referencial de script DDL para que el DBA la valide y ejecute. Nunca ejecuta DDL ni crea archivos .sql.
---

# Generador de Especificación Técnica para el DBA

Dado que el usuario de base de datos del microservicio **solo cuenta con permisos DML (`SELECT`, `INSERT`, `UPDATE`, `DELETE`) y ejecución (`EXECUTE`) sobre objetos existentes**, utiliza este procedimiento cada vez que falte un objeto estructural en BD para implementar `$ARGUMENTS`.

## Reglas Obligatorias

1. **El script DDL es solo una propuesta:** inclúyelo en la sección 5 de la entrega y en el registro `docs/persistencia/solicitudes-dba.md` como bloque ` ```sql `. **Nunca** lo ejecutes (ni con `psql` ni con ningún cliente), **nunca** crees archivos `.sql` ni migraciones y no pongas DDL en `src/` ni en ninguna otra carpeta del proyecto.
2. **Nomenclatura técnica en inglés (`snake_case`):** Todos los nombres propuestos de esquemas, tablas, vistas, columnas, índices, funciones (`fn_*`) y procedimientos (`sp_*`) deben estar en inglés `snake_case`. Recuérdalo al DBA en cada especificación: en SMR todos los objetos de base de datos van en inglés (ADR-006), aunque el lineamiento general del DBA pida nombres en español.
3. **Documentación funcional en español:** Redacta el propósito, reglas de integridad y notas operativas en español claro para el equipo de DBA.
4. **Estándar del DBA (ADR-030):** esquema `ssg_<svc>` y usuario `svc_mNN_<svc>` del servicio. Toda tabla de negocio propuesta lleva `id`, `public_id`, `entity_id`, `row_version` si es mutable, `COMMENT ON TABLE` y `COMMENT ON COLUMN` en cada columna; lo de otro servicio va como `<nombre>_public_id` sin FK; los datos personales como `*_enc` + `*_hash`; lo auditable, en `audit_outbox`.
5. **Registro versionado:** Tras entregar la especificación, añade una fila en `<servicio>/docs/persistencia/solicitudes-dba.md` (fecha, objetos solicitados, caso de uso, estado `Solicitada`) seguida de la sección `## Propuesta de script — solicitud <fecha>` con el contenido de la sección 5 y una línea en `CHANGELOG.md` bajo `[Unreleased]` → `Added`. Si `docs/` no existe, indica al usuario que ejecute `/documentar <servicio> completo`.

## Formato de Entrega (Genera la respuesta con esta estructura exacta)

### 1. Resumen de la Solicitud

- **Microservicio / Contexto:** Nombre del servicio solicitante.
- **Objetivo funcional:** Explicación breve en español de qué caso de uso soporta este cambio.
- **Tipo de requerimiento:** Creación o modificación de Tabla / Vista / Índice / Función / Procedimiento Almacenado.

### 2. Especificación de Objetos Requeridos

_(Completa únicamente las subsecciones que apliquen al requerimiento)_

#### A. Tablas o Columnas (`snake_case`)

| Objeto / Tabla | Columna   | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones (PK, FK, UK, Check) | Descripción Funcional (Español)                   |
| :------------- | :-------- | :-------------------- | :-------------------- | :-------------------------------- | :------------------------------------------------ |
| `contests`     | `row_version` | `BIGINT`          | `NOT NULL DEFAULT 1`  | Control de concurrencia           | Versión para bloqueo optimista en actualizaciones |

#### B. Vistas de Lectura (`vw_*`)

- **Nombre de la vista:** `vw_...`
- **Tablas origen y reglas de cruce:** Descripción funcional de los datos que consolida y filtros base.
- **Columnas de salida esperadas:** Lista explícita en `snake_case` y su descripción.

#### C. Procedimientos Almacenados (`sp_*`) o Funciones (`fn_*`)

- **Nombre de la rutina:** `sp_...` / `fn_...`
- **Parámetros:**

  | Nombre Parámetro | Modo (`IN` / `OUT` / `INOUT`) | Tipo de Dato | Obligatorio | Descripción Funcional |
  | :--------------- | :---------------------------- | :----------- | :---------- | :-------------------- |

- **Comportamiento transaccional y códigos de retorno/error esperados.**

### 3. Permisos Requeridos para el Usuario de Aplicación

Lista explícitamente los privilegios mínimos necesarios sobre cada objeto nuevo (Principio de Mínimo Privilegio):

- `SELECT`, `INSERT`, `UPDATE`, `DELETE` sobre `schema.tabla`
- `SELECT` sobre `schema.vw_vista`
- `EXECUTE` sobre `schema.sp_procedimiento` / `schema.fn_funcion`

### 4. Contrato Esperado por el Mapper MyBatis

Indica brevemente cómo lo consumirá el microservicio (ej. `SELECT` con columnas explícitas, `UPDATE` validando `row_version`, o `<select statementType="CALLABLE">`) para que el DBA valide tipos e índices de rendimiento.

### 5. Propuesta de Script (referencial, la ejecuta el DBA)

Encabeza la sección con la advertencia: _"Referencial, no ejecutable por el backend. El DBA valida, ajusta a sus estándares (propietarios, ventana de mantenimiento, respaldo) y ejecuta."_ Luego incluye:

- **Script principal** en un bloque ` ```sql ` con el formato de un archivo Flyway del repositorio del DBA (`V1.x.0__descripcion.sql`, nombre sugerido, ADR-030): empieza con `SET LOCAL ROLE ssg_<svc>_owner;` y termina con `SELECT util.pr_apply_standard('ssg_<svc>');` y `RESET ROLE;`, con nombres calificados por esquema (`ssg_<svc>.tabla`) y comentarios en español por paso. Usa la sintaxis segura cuando aplique (`IF NOT EXISTS`, `LOCK TABLE` al resincronizar secuencias, `DEFAULT` constante para columnas `NOT NULL` en tablas con datos) e incluye `COMMENT ON` con la descripción funcional.
- **Verificación posterior:** consultas de solo lectura (`information_schema`, `pg_catalog`, conteos) que confirmen el resultado.
- **Reversión:** script para deshacer el cambio, o la indicación de que no aplica.
- **Consideraciones:** permisos (`GRANT` solo si el usuario de aplicación no los tiene), triggers o auditoría afectados, otros consumidores del objeto y tiempo de bloqueo esperado.

Basa el script en la estructura real verificada (columnas, tipos, secuencias, triggers); nunca inventes objetos existentes.
