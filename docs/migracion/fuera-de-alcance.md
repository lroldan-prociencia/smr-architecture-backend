# Datos fuera del alcance: migración solo para consulta

- **Estado:** Borrador, con las decisiones del 2026-12-16 (§4)
- **Decisión (ADR-020):** los pedidos, viáticos, caja chica, adquisiciones, almacén, contratos con proveedores, de personal y de consultoría, y planilla de SmartSIG no tienen módulo en SMR (`glosario.md` §2). Igual se migran, pero **solo para consulta** histórica.
- **Filas:** conteos de la copia local de SmartSIG, diciembre de 2026.

## 1. Destino

- Van a un área de histórico de solo lectura de **M09 `reporting-ai`** (esquema `ssg_reporting_ai`), porque M09 es dueño de los reportes y de los modelos de lectura transversales. Las tablas se proponen al DBA con el prefijo `legacy_`; por ejemplo, `legacy_purchase_orders`.
- La transformación es mínima: nombres de tablas y columnas en inglés (ADR-006), estados con su texto en español como dato y `legacy_id`.
- No llevan lógica de negocio. Ninguna API escribe en ellas después de la migración: solo se consultan y se usan en reportes.
- Los montos se migran tal cual, con su moneda y su año, para que los reportes cuadren con SmartSIG.
- Datos personales: estas tablas tienen proveedores personas naturales, beneficiarios de viáticos y responsables de caja chica. Cuando la persona ya existe en M01, se guarda la referencia a `Person`. Cuando no existe, como un proveedor persona natural, **no se crea en M01**: el histórico guarda solo su RUC y su razón social o nombre tal como figura en el documento. Estas tablas tienen datos personales, así que su consulta requiere un permiso propio de M09 y no se exponen a consumidores externos.

## 2. Tablas que comparten fuera del alcance y dentro del alcance

Estas tablas mezclan filas de las dos partes. Se separan por su tipo:

| Tabla SmartSIG | Columna de tipo | Dentro del alcance (migración normal) | Fuera del alcance (solo consulta) |
| :-- | :-- | :-- | :-- |
| `memo_requerimiento` (13 382) con `memo_requerimiento_item` (26 867) y `memo_requerimiento_meta` (22 596) | `id_memo_tipo` | `DESEM` desembolso de cuotas (2 179) → M03 `DisbursementRequest` | `REQ` requerimiento (3 035), `CCHI` caja chica (5 975), `ALM` pedido de almacén (1 232), `VIA` viático (840), `BIRF` requerimiento BIRF (121). `CNT` y `PJUD` no tienen filas |
| `certificacion` (CCP con `tipo_cert = 'DP'`, CA con `'CA'`) y sus fases en `registro_fase` | `id_certdoc` | `DESEM` (2 125), `PAGO_EVAL` (15), `CONV` (4 537) → M06 | `REGADQ` adquisiciones (1 952), `OC` orden de compra (4), `AME` viáticos (206), `CAJ_CHI` y `CAJ_CHI_RC` caja chica (40), `PLA` planilla (63) |
| | | `CONT` de contratos `ESQFINAN` (7 000) → M06 | `CONT` de contratos `ADMINISTRATIVO`, `LOGISTICO` y `BIRF` (5 102) |
| | | `OT` (352, CCP manuales «Otros», con sus previsiones) → M06 con origen «otros» (§4) | `CONT` sin contrato (36) |
| `contrato` (12 565) | `tipo_contrato` | `ESQFINAN` y `ESQFINAN-MARCO` (5 438, con `id_convocatoria`) → M03 `GrantAgreement` | `ADMINISTRATIVO` (5 031), `LOGISTICO` (62) y `BIRF` (25), que salen de adquisiciones (`id_reg_adquisicion`); `PERSONAL` (9) |

Conclusión: `memo_requerimiento`, `certificacion`, `registro_fase` y `contrato` no se migran enteras a un solo destino. Su especificación filtra por tipo.

## 3. Tablas fuera del alcance

| Grupo | Tablas SmartSIG (filas) |
| :-- | :-- |
| **Caja chica** | `caja_chica` (6), `caja_chica_det` (80), `caja_chica_solicitud` (118), `caja_chica_solicitud_det` (408), `caja_chica_recibo` (5 957), `caja_chica_recibo_movilidad` (7 183), `caja_chica_doc` (5 705), `caja_chica_doc_item` (5 738), `caja_chica_doc_meta` (5 737), `caja_chica_ingreso` (50), `caja_chica_ingreso_det` (370) |
| **Adquisiciones** | `reg_adquisicion` (2 579), `reg_adquisicion_item` (4 170), `reg_adquisicion_item_especific` (3 140), `reg_adquisicion_meta` (4 254), `reg_adq_cotizacion` (5 495), `reg_adq_cotizacion_item` (6 387), `reg_adq_cuota_meta` (278), `reg_adq_comite` (1), `tipo_proc_seleccion` (91); vacías: `reg_adquisicion_f01`, `reg_adq_archivo`, `reg_adq_tipodoc` |
| **Órdenes de compra y servicio** | `orden_compra` (15 116), `orden_compra_det` (15 515), `orden_compra_especificacion` (5 841), `orden_compra_meta` (15 564) |
| **Proveedores** | `proveedor` (2 423); `proveedor_bk` (234) es un respaldo y se descarta |
| **Pedidos y requerimientos de compra** | Las filas fuera del alcance de `memo_requerimiento` (§2); `memo_item_especificacion_tecnica` (2 564); `requerimiento_siga` (467), `requerimiento_siga_det` (583), `requerimiento_siga_siaf` (1 519); `requerimiento_siaf_directo` y `_det` de `bytsscom_bytsiaf` (10 cada una); `ud_memo` (27), `ud_memo_det` (27); `requerimiento_siga_tmp` (7) es temporal y se descarta; vacías: `requerimiento_plantilla`, `requerimiento_plantilla_det`, `requerimiento_siaf_directo` de `bytsscom_bytsig`, `solicitud_bm_prevision*` |
| **Viáticos** | Las filas `VIA` de `memo_requerimiento` (§2) y las certificaciones `AME`. No hay tablas propias de viáticos: SmartSIG los trae de SIGA (`RefreshViaticoFromSigaJob`). `expediente_encargo` está vacía |
| **Almacén** | `almacen` (2), `alm_movimiento` (1 541), `alm_movimiento_det` (4 721), `alm_kardex` (5 711), `alm_kardex_periodo` (47), `alm_tipo_movimiento` (19), `pecosa` (1 236), `pecosa_det` (3 941) |
| **Contratos de adquisiciones y de personal** | Las filas `ADMINISTRATIVO`, `LOGISTICO`, `BIRF` y `PERSONAL` de `contrato` (§2), con sus certificaciones `CONT` |
| **Contratos de consultoría (`bytsscom_contractual`)** | `cont_contrato` (260), `cont_contrato_componente` (262), `cont_contrato_mod` (242), `cont_contrato_notificaciones` (85), `cont_contrato_pagos` (3 661), `cont_contrato_pagos_cambios` (562), `cont_contrato_presupuesto` (586), `cont_contrato_proveedor` (259), `cont_contrato_supervisor` (294). Seguimiento de contratos de consultores y proveedores: tipo de consultoría, código STEP (sistema de adquisiciones del Banco Mundial), pagos programados contra informes, recibos por honorarios, penalidades y adendas |
| **Planilla** | `planilla` (1), `planilla_calculada` (54), `planilla_concepto` (12), `planilla_periodo` (3), `planilla_persona` (2), `planilla_persona_tarea` (3), `planilla_tipo` (2), `planilla_x_concepto` (9); vacías: `planilla_calculada_tarea`, `planilla_transf`. Con sus certificaciones `PLA` |
| **Previsiones de adquisiciones** | Las filas de `certificacion_prevision` de CCP `REGADQ` (50 CCP) |
| **Catálogo de bienes y servicios** | `catalogo_bien_servicio` (267 363), copia del catálogo de SIGA. Se migra solo si los ítems migrados de órdenes y requerimientos lo necesitan para mostrar su descripción. **Por confirmar** |

## 4. Decisiones tomadas (2026-12-16)

- **Certificaciones `OT` («Otros», 352):** se migran todas a M06 como `BudgetCertification` con origen «otros», con sus previsiones de `certificacion_prevision`.
  - `OT` es el origen por defecto, y el único que ofrece, la pantalla genérica «Nueva Certificación de Crédito Presupuestario (CCP)» (`certificacion/new`, documento `086 - MEMORANDUM`). No es un tipo propio de previsión.
  - La **previsión presupuestal** (montos de años siguientes por clasificador y tarea-meta) se guarda aparte, en `certificacion_prevision` (83 filas, 2017-2020), como detalle de un CCP de cualquier origen: 16 CCP `OT` y 50 `REGADQ`. Las de `REGADQ` van al histórico de consulta con sus adquisiciones.
  - Motivo: desde 2019 casi todos los CCP `OT` son de concursos o convocatorias (171 de 182 lo mencionan en su descripción), y el texto libre no permite separar con seguridad los demás (concentrados en 2018: 119 CCP, 71 registrados como `BIRF`; y 45 CA de 2016 a 2019).
- **Contratos:** las certificaciones `CONT` son compromisos anuales de la tabla `contrato` (`id_referencia` = `id_contrato`).
  - `ESQFINAN` y `ESQFINAN-MARCO`, con convocatoria, son **contratos de subvención**: van a M03 `GrantAgreement` y sus CA a M06. Son 5 438 contratos y 7 000 certificaciones, de 2011 a 2026.
  - `ADMINISTRATIVO`, `LOGISTICO` y `BIRF` salen de un registro de adquisición: son **contratos con proveedores**, 3 790 de los 5 118 con personas naturales. Tienen 5 102 certificaciones, de 2016 a 2023, y van al histórico de consulta.
  - `PERSONAL`: 9 contratos de 2016 a 2017, sin certificaciones. Van al histórico de consulta.
  - `bytsscom_contractual` es el seguimiento de **contratos de consultoría** (STEP del Banco Mundial, informes, honorarios y penalidades). Va al histórico de consulta.
  - Las 36 certificaciones `CONT` que no encuentran su contrato van al histórico de consulta.
- **Planilla:** queda fuera del alcance, igual que los contratos de personal, y va al histórico de consulta.
- **Proveedores personas naturales:** no se crean en M01; el histórico guarda solo su RUC (§1).

## 5. Por confirmar

- **Catálogo de bienes y servicios:** si se migra completo o solo los ítems que usan las órdenes y requerimientos migrados (§3).
