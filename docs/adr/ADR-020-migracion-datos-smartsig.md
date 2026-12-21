# ADR-020: Migración de datos de SmartSIG a SMR por olas

- **Estado:** Aceptado
- **Ajustado por ADR-028 (16/12/2026):** los metadatos de `file_type`, `file_header` y `file_version` (§3.5) se migran a `ssg_documents` de M11, no a `ssg_security`. Desde el 17/12/2026 (ADR-028 §3.5), cada `file_version` es un `Document`, la carpeta `file_header` la reemplaza el dueño y `file_link` pasa a `DocumentLink`.
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:** Todas las APIs de M01 a M09 y la base de datos nueva de SMR (DBA)
- **Responsables:** Equipo Arquitectura Backend, con el DBA

## 1. Contexto y Problema

SMR reemplaza a SmartSIG. La base de datos nueva la crea el DBA con un esquema por API:

| API | Esquema |
| :-- | :-- |
| M01 `platform-security` | `ssg_security` |
| M02 `contest-submission-evaluation` | `ssg_contest` |
| M03 `project-monitoring` | `ssg_projects` |
| M04 `financial-reconciliation` | `ssg_reconciliation` |
| M05 `planning-budget` | `ssg_planning_budget` |
| M06 `expenditure-execution` | `ssg_expenditure` |
| M07 `siaf-integration` | `ssg_siaf` |
| M08 `process-orchestration` | `ssg_bpm` |
| M09 `reporting-ai` | `ssg_reporting_ai` |

M10 `external-integrations` no tiene esquema de negocio. Desde ADR-023 tiene `ssg_external` solo para el registro de consumo de proveedores, que nace vacío y no recibe datos de SmartSIG: `bytsscom_bytsig.historico_consultas_servicio` no se migra porque guarda el documento consultado y la respuesta completa del proveedor.

PROCIENCIA necesita conservar el histórico, así que los datos de SmartSIG se migran a la estructura nueva, con sus nombres en inglés (ADR-006) y los campos rediseñados. La base de SmartSIG tiene 12 esquemas `bytsscom_*` con 1 139 tablas y 425 vistas (base local, diciembre de 2026); la mayor parte está en `bytsscom_bytsig` (686 tablas y 330 vistas).

El frontend, el backend, el DBA y los componentes de IA se desarrollan en secuencia, y SMR podría estar completo a fines de 2027. Hacia mediados de 2027 algunos módulos podrían migrarse, pero solo como fase de pruebas. No se prevé que SmartSIG y SMR operen en paralelo en producción. La fecha y la forma del paso a producción las decide el equipo de PROCIENCIA cuando el proyecto esté avanzado y haya pasado sus fases de calidad y pruebas.

Restricciones:

- El backend no ejecuta DDL ni migraciones, y no crea archivos `.sql` (ADR-003). Sobre el esquema solo hace lo que documenta `/solicitud-dba`.
- Cada API es dueña de su esquema y los datos personales solo los escribe M01 (ADR-017).
- SmartSIG es solo referencia: sus nombres, códigos y lógica no pasan tal cual a SMR.

## 2. Opciones Evaluadas

1. **Opción A (Elegida): desarrollar y migrar por olas en ambientes de prueba, con un solo paso a producción.** Cada ola, de uno o más módulos, tiene su especificación y sus scripts de migración, que se ensayan con copias de producción. SmartSIG sigue operando solo hasta el corte.
   - Ventajas: no hay que construir ni mantener sincronización entre SmartSIG y SMR, SmartSIG no se modifica y cada ensayo reduce el riesgo del corte.
   - Desventajas: nada entra en producción hasta el corte, y el riesgo se concentra en ese momento.
2. **Opción B: cada ola entra en producción y convive con SmartSIG.**
   - Ventajas: algo de valor llega antes a producción.
   - Desventajas: exige sincronización en los dos sentidos o asignar cada convocatoria entera a un solo sistema, y modificar SmartSIG. No se adopta: no está previsto operar en paralelo. Si PROCIENCIA decide adelantar una ola a producción, la convivencia se define en un ADR nuevo.
3. **Opción C: empezar SMR sin datos y dejar SmartSIG como archivo.** Descartada: se pierde el histórico dentro de SMR, y los procesos en curso (proyectos, desembolsos, conciliaciones) lo necesitan.
4. **Opción D: copiar las tablas de SmartSIG con su estructura y sus nombres.** Descartada: contradice ADR-006 y el diseño por esquema de cada API, y trae las fallas del legado.

## 3. Decisión Tomada

### 3.1 Quién hace qué

- **Backend:** por cada módulo entrega una **especificación de migración**. Contiene el inventario de tablas de origen, la tabla de destino, la transformación de cada campo, la equivalencia de estados y códigos, lo que se descarta con su motivo, y las validaciones. Es una extensión de `/solicitud-dba`: el backend la redacta, pero no ejecuta nada en la base.
- **DBA:** escribe y ejecuta los scripts de migración (DML de la base de SmartSIG a la base nueva) y elige la herramienta: `postgres_fdw`, `dblink` o una herramienta ETL. Los scripts son del DBA y no se guardan en este repositorio.
- **Equipo de PROCIENCIA:** valida los resultados de cada ensayo y decide el paso a producción.

### 3.2 Inventario de tablas

Cada tabla y vista de SmartSIG recibe una de estas decisiones:

| Decisión | Significado |
| :-- | :-- |
| Migrar | Pasa a una tabla de un módulo, con nombres nuevos |
| Transformar | Cambia la estructura (separar, unir, normalizar o convertir códigos) |
| Unificar | Varias tablas o grupos pasan a una sola (ej. listas de opciones repetidas) |
| Descartar | No se migra, con su motivo (ej. nodos `FOLDER`, tablas vacías o en desuso) |
| Archivar | No se migra a SMR y se consulta en la copia archivada de SmartSIG (§3.8) |
| Solo consulta | Se migra a un área de histórico de solo lectura de M09 (`ssg_reporting_ai`, tablas `legacy_*`), con transformación mínima y sin lógica de negocio. Se aplica a lo que está fuera del alcance de SMR: pedidos, viáticos, caja chica, adquisiciones y almacén (detalle en `docs/migracion/fuera-de-alcance.md`) |

- Las **vistas** no se migran: sus lecturas se rehacen como consultas o modelos de lectura de cada API.
- Las **funciones y procedimientos** tampoco se migran: su lógica se rehace en el código de SMR, con las reglas ya registradas (por ejemplo, la del dirimente).
- El inventario se arma módulo por módulo a partir del catálogo de la base, empezando por la ola que se construya primero, y vive en `docs/migracion/` (un archivo por módulo y un índice).

### 3.3 Identificadores

- Los identificadores de SMR son nuevos. Cada tabla migrada guarda el id de SmartSIG en `legacy_id`, y la tabla de origen si se unieron varias, para rastrear y conciliar.
- Las referencias entre módulos se traducen durante la migración con esos `legacy_id`. Por ejemplo, `id_persona` de SmartSIG se traduce al id de `Person` de M01, y M02 guarda ese id.
- Las olas se migran respetando las dependencias: primero M01 (personas, usuarios y catálogos), porque las demás APIs lo referencian.

### 3.4 Transformaciones

- Se aplican las reglas ya registradas en `glosario.md`. Entre ellas:
  - los estados heredados pasan a `enum` en inglés (§2);
  - las evaluaciones `L` y `A` pasan a `SUBMITTED`;
  - las reasignaciones sin motivo pasan a `ReassignmentReason.OTHER`;
  - los clasificadores con espacios pasan al formato con puntos;
  - los nodos `FOLDER` del plan se descartan;
  - las listas de opciones repetidas se unifican;
  - la modalidad se migra leyendo los formatos de cada convocatoria.
- Los **datos personales** se migran solo a M01. Las copias que SmartSIG tiene en otras tablas (por ejemplo `numerodocumento` y `domicilio` en `postulante_evaluador` o `panelista`) no se migran: los módulos referencian a `Person`.
- Cada regla nueva que aparezca al armar el inventario se registra en el glosario o en la especificación del módulo.

### 3.5 Archivos

- La base de SmartSIG solo guarda los metadatos de los archivos (`file_header`, `file_version`); los binarios están en un almacenamiento en la nube, fuera de la base.
- `storage.api` ubica cada binario como `<path>/<id_file>.<ext_fver>`: `path` es la carpeta guardada en `file_version` y, si está vacía, la carpeta por defecto configurada en el servicio.
- Se migran los metadatos a `Document` y `DocumentVersion` de M01 (`document`), con `legacy_id` = `id_file`.
- **Ajustado por ADR-025:** los binarios del EFS se copian una sola vez a S3 con AWS DataSync, con la clave `legacy/<ruta relativa>/<id_file>.<ext>`, que cada versión guarda. La copia completa se hace antes del corte y una pasada incremental en el corte. El EFS queda en solo lectura hasta aprobar la conciliación final. Antes, esta sección decía que los binarios no se movían y que `document` apuntaba al mismo almacenamiento; se cambió para tener un solo almacenamiento y retirar el EFS y su exposición NFS.
- Los archivos nuevos de SMR siguen ADR-025.
- Los enlaces `apisig.prociencia.gob.pe/api/storage/view?idfile=` de las fichas PDF históricas se resuelven por `legacy_id` (ADR-025 §3.8). Los mismos enlaces dentro de textos enriquecidos migrados se reescriben al formato nuevo.
- La conciliación de cada ensayo incluye: archivos del EFS contra objetos en S3, versiones sin binario, una muestra de SHA-256 y archivos abiertos desde SMR.

### 3.6 Ensayos y validación

- Cada ola se ensaya varias veces en un ambiente de pruebas con una copia de producción. Ese ambiente tiene datos personales reales, así que se protege como producción, o la copia se enmascara antes de usarla.
- Cada ensayo produce un informe de conciliación por tabla:
  - conteo de filas de origen y de destino, separando descartadas y archivadas;
  - sumas de montos por convocatoria, proyecto y año;
  - distribución de estados;
  - cero referencias huérfanas entre módulos;
  - cero `legacy_id` repetidos.
- Las diferencias se corrigen en la especificación o en los scripts y se vuelve a ensayar.

### 3.7 Paso a producción

- Un solo corte, en la fecha que decida PROCIENCIA. SmartSIG queda en solo lectura durante la ventana de corte.
- Se ejecuta la migración completa ya ensayada, no solo los cambios desde el último ensayo, y se valida con el mismo informe de conciliación.
- Si PROCIENCIA decide pasar a producción una ola antes del corte final, este ADR no cubre la convivencia: hace falta un ADR nuevo.

### 3.8 Después del corte

La base de SmartSIG queda como archivo en solo lectura, para consultar lo que no se migró. Su retención y su acceso los define PROCIENCIA.

**Procesos BPM de SmartSIG (`bytsscom_bpm` y el motor Camunda): no se migran.** Los procesos en curso se verifican y terminan en SmartSIG; los procesos nuevos nacen directamente en SMR (M08). Los datos de negocio que esos procesos dejan (por ejemplo una aprobación registrada en su tabla de origen) sí se migran como el resto del histórico. Si alguno termina después del corte, sus datos de negocio se cargan en una migración complementaria acotada a esos registros.

**Auditoría de SmartSIG (`bytsscom_auditoria`): se archiva y no se migra.** No es base de la migración ni de la auditoría de SMR. Mientras SmartSIG opere, se consulta en su propio ambiente; después del corte queda como dato histórico en la copia archivada.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - SmartSIG no se modifica y no hay sincronización que mantener.
  - El histórico queda en SMR con la estructura y los nombres nuevos, y cada fila se puede rastrear a su origen con `legacy_id`.
  - Los ensayos repetidos detectan los problemas de datos antes del corte.
- **Riesgos / Compensaciones:**
  - El corte concentra el riesgo y necesita una ventana con SmartSIG en solo lectura.
  - El ambiente de ensayo tiene datos personales y debe protegerse como producción.
  - Quedan puntos abiertos (en «Decisiones Pendientes» de `adr-resumen.md`):
    - **Endeudamiento externo:** el préstamo cierra el 30/04/2028. Si no se desarrolla en M04, SmartSIG debe seguir operando para ese módulo hasta entonces.
- **Verificación:**
  - Cada módulo tiene su especificación de migración aprobada antes de que el DBA escriba los scripts.
  - Cada ensayo tiene su informe de conciliación sin diferencias sin explicar.
  - Ninguna tabla de SmartSIG queda sin decisión en el inventario.
