# Inventario de migración de SmartSIG a SMR

Este inventario aplica [ADR-020](../adr/ADR-020-migracion-datos-smartsig.md). Cada tabla de SmartSIG recibe una decisión: migrar, transformar, unificar, descartar, archivar o migrar solo para consulta. El backend redacta la especificación de cada módulo. El DBA escribe y ejecuta los scripts, que no se guardan en este repositorio.

## Base de origen

Base de SmartSIG revisada en la copia local, en diciembre de 2026: 12 esquemas, 1 139 tablas y 425 vistas.

| Esquema SmartSIG | Tablas | Vistas | Decisión general |
| :-- | --: | --: | :-- |
| `bytsscom_bytsig` | 686 | 330 | Se reparte entre M01 a M09, tabla por tabla |
| `bytsscom_bytcore` | 152 | 21 | Principalmente M01 (personas, usuarios, catálogos); sus 39 tablas `act_*` del Camunda antiguo y las `qrtz_*` **no se migran** |
| `bytsscom_bytpoa` | 114 | 59 | Principalmente M05; endeudamiento externo según su decisión pendiente |
| `bytsscom_bytsiaf` | 74 | 9 | Principalmente M07 |
| `bytsscom_bpm` | 51 | 1 | **No se migra**: los procesos en curso terminan en SmartSIG |
| `bytsscom_auditoria` | 8 | 0 | **No se migra**: se archiva con SmartSIG |
| `bytsscom_ayudapostulante` | 9 | 0 | Por revisar (asistente al postulante) |
| `bytsscom_contractual` | 9 | 1 | Solo consulta: contratos de consultoría (ver [fuera del alcance](fuera-de-alcance.md)) |
| `bytsscom_fondos` | 8 | 1 | M02 (`FundingOpportunity`) |
| `bytsscom_resumenejecutivo` | 8 | 0 | Por revisar |
| `bytsscom_vinculacion` | 8 | 0 | M03, según la reunión de vinculación pendiente |
| `bytsscom_perucris` | 2 | 0 | Por revisar |

Las vistas, funciones y procedimientos no se migran (ADR-020 §3.2).

## Especificaciones

| Archivo | Contenido | Estado |
| :-- | :-- | :-- |
| [referencias-persona.md](referencias-persona.md) | Las 211 columnas de todos los esquemas que guardan el `id_persona` con otro nombre y casi siempre sin llave foránea; reglas para traducirlas y para no confundirlas con el id de usuario | Borrador |
| [fuera-de-alcance.md](fuera-de-alcance.md) | Pedidos, viáticos, caja chica, adquisiciones y almacén: se migran solo para consulta | Borrador |
| [m01-platform-security.md](m01-platform-security.md) | Personas, instituciones, usuarios, roles, catálogos y notificaciones | Borrador |
| [m11-document-management.md](m11-document-management.md) | Documentos, versiones, tipos y sus roles de acceso (antes en M01, ADR-028) | Borrador |
| `m02-contest-submission-evaluation.md` … `m09-reporting-ai.md` | Una por módulo, en el orden de las olas | Pendiente |

## Formato de cada especificación

Cada especificación de módulo lleva estas secciones:

1. **Inventario:** tabla de origen, filas, decisión y tabla de destino.
2. **Transformación por campo:** origen, destino, regla y equivalencia de códigos o estados.
3. **Referencias a otros módulos:** cómo se traducen los ids con `legacy_id`. Las columnas que guardan personas se toman de [referencias-persona.md](referencias-persona.md), sin deducirlas por el nombre.
4. **Descartes:** qué no se migra y por qué.
5. **Validaciones:** las del informe de conciliación (ADR-020 §3.6).
