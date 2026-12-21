# Referencias a `persona` en SmartSIG

- **Estado:** Borrador
- **Alcance:** todas las especificaciones de migración (M01 a M09 y las tablas de solo consulta)
- **Base:** ADR-020 §3.3 (ids nuevos con `legacy_id`) y §3.4 (datos personales solo en M01)

## 1. Problema

En SmartSIG, el id de `bytsscom_bytcore.persona` (`id_persona`) se guarda en tablas de todos los esquemas con nombres distintos: `id_persona`, `id_evaluador`, `id_responsable`, `id_coordinador`, `id_monitor`, `id_especialista`, `id_integrante`, `id_entidad`, `id_replegal`, `id_pers_reg`, `id_user_*`, entre otros. De las 211 columnas con datos que guardan ese id (en 153 tablas), solo 45 tienen llave foránea a `persona`; las demás solo se unen en las consultas. Si una especificación de migración no traduce una de estas columnas, la referencia queda apuntando a un id que no existe en SMR, o a otra persona.

## 2. Cómo se verificó

Se cruzaron tres fuentes:

- **Código de SmartSIG:** las 95 clases Java que consultan `persona` o las vistas `vw_persona*` (las consultas están en anotaciones de los mappers, no en XML). Se extrajo cada `JOIN` o `LEFT JOIN` con `persona`, `vw_persona` o `vw_personal` y la columna de la otra tabla en la condición.
- **Base de datos:** las llaves foráneas hacia `persona`, las vistas (`vw_persona`, `vw_persona_contacto`, `vw_persona_email`, `vw_personal`, `vw_persona_ef`, `vw_persona_escala`, `persona_postulante_union_all`, `vwc_persona_postulante`, `vw_vinculacion_proyecto_persona` y las demás que unen con `persona`) y las 117 funciones que la mencionan.
- **Datos:** para las 394 columnas numéricas con nombre de persona o de rol, el porcentaje de valores distintos que existe en `persona.id_persona` y en `user_auth.id_user_auth`.

No se revisaron `bytsscom_auditoria` (no se migra) ni las tablas `act_*` y `qrtz_*`.

## 3. Reglas para las especificaciones

1. **Cada especificación lista estas columnas** de sus tablas (inventario del §5) y las traduce con el `legacy_id` de `Person` o `Institution`. Si el id es de un duplicado (`id_padre_persona`), se traduce al de su persona padre (`m01-platform-security.md` §1).
2. **El nombre de la columna no dice qué guarda.** En SmartSIG, `id_user_auth` nunca es igual a `id_persona`, pero 24 559 de los 26 819 ids de usuario existen también como ids de persona, de otra persona. Traducir una columna de usuario como si fuera de persona asigna el dato a otra persona sin que ningún conteo lo detecte. Por eso:
   - Las columnas `id_user_*`, `id_usuario` e `id_pers_reg` guardan casi siempre el `id_persona` del usuario conectado: el código usa `getIdpersona()` 204 veces para llenarlas.
   - Solo estas guardan el id de usuario (`getIduserauth()`, 17 usos) y se traducen con el `legacy_id` de `User`: `user_role.id_user_auth`, `user_auth_alias.id_user_auth`, `certificacion_sec.id_user_auth` y `concurso_favorito.id_user_auth`. `user_auth_siafweb` se descarta (`m01-platform-security.md` §2).
   - Las columnas de texto con el nombre de usuario (`user_crea`, `user_modi`, `usu_registro`, `usu_modifica`, `usuario_registro`, `usuario_mod`, `usuario_ing`, entre otras; el código lo toma de `getUsername()` 18 veces) se traducen por `user_auth.username` a `User`. Si no se encuentra, se conserva el texto solo en el legado.
3. **`id_evaluador` es un `id_persona`:** la llave de `evaluador` es `id_persona`, y `conv_evaluador`, `conv_panel_evaluador`, `postulante_evaluador` y `retroalimentacion` usan ese mismo valor.
4. **`id_entidad`, `id_replegal` y `id_proveedor` pueden ser persona natural o jurídica:** se traducen a `Person` o a `Institution` según el `tipo_per` de la fila de `persona`. En las tablas de solo consulta (`fuera-de-alcance.md` §1), los proveedores personas naturales no se crean en M01.
5. **Institución del acta de visita:** `proyecto_acta_equipo_asoc.id_entidad_asoc` y `proyecto_acta_participacion_asoc.id_entidad_asoc` se copian de `proyecto_asoc.id_entidad` al registrar el acta (`ProyectoMapper.getActaEquipoAsoc` de `sig.api`), así que guardan el `id_persona` de la institución asociada: todos sus valores son personas jurídicas. Se traducen a `Institution` y se conservan tal como quedaron en el acta, aunque la institución asociada del proyecto haya cambiado después (630 de 5 068 filas). El id 9499 (2 filas) no existe en `persona`: va como huérfano al informe de conciliación.
6. **Ids de opciones de formulario que coinciden con personas:** `informacion_propuesta.id_entidad_pasantia` parecía un `id_persona` (sus 6 valores existen en `persona`, todos naturales), pero el formulario de la convocatoria 459 lo llena desde la lista `PASANTIA_TIPO_ENTIDAD` de `conv_lista` (ids 22538 a 22543: universidad, empresa o centro de investigación, peruano o extranjero). Es una opción de formulario (`FormOption` de M02) y no está en el inventario. Antes de traducir una columna de `informacion_propuesta` u otra tabla que llene un formulario, se revisa su `listsource` en `formato_pos_item`.
7. **Revisadas en el código para M02 y M03:** `conv_formato_eval.id_usuario` (cartillas de evaluación) y `conv_evaluador_email.id_pers_reg` se llenan con el `id_persona` del usuario conectado (`EvaluacionService` y `EvaluadorService`); `esquema_finan.id_coordinador` se une con `persona` en `EsquemaFinanMapper` de `sig.api`; `memo_pago_eval_ca_det.id_persona` (pago a evaluadores) se copia de `memo_pago_eval_det.id_persona` en la función `solicitud_pago_eval_ca`. `coordinador_esquema_monitor` es del proceso de proyecto (M03) y ningún código la usa: solo la une la vista `vw_proyecto_for_save` por `id_monitor` con `contrato.id_monitor`; sus 5 `id_coordinador` son monitores de `contrato`, y uno de sus 32 `id_monitor` no existe en `persona` (huérfano).
8. **Las vistas no se migran** (ADR-020): las vistas `vw_persona*` y similares que usa el código se reemplazan por las consultas de cada módulo a M01. Sus columnas no hace falta listarlas.
9. **Columnas «Por confirmar»:** sus valores existen en `persona` y en `user_auth`, y ni el código ni el nombre lo deciden. **Pendiente para el DBA**, con apoyo del responsable backend: se resuelven revisando filas concretas antes de escribir los scripts de la ola del módulo dueño de la tabla. Quedan 8: seis de tablas fuera del alcance (`alm_movimiento.id_persona_ate` e `id_persona_reg`, `caja_chica_solicitud.id_personal`, `cheque.id_pers_anul_che`, `pecosa.id_user_reg_pec`, `reg_adquisicion.id_pers_reg`) y dos de RENOES en M03 (`ren_proceso.id_aprob_coord` e `id_aprob_resp`).
10. **Al crear una tabla en SMR**, toda columna que guarde una persona se nombra con su rol (`evaluatorPersonId`, `principalInvestigatorId`, `registeredByUserId`) y el DBA le pone llave foránea dentro del esquema, o la documenta como id de otro módulo (sin llave entre esquemas, ADR-017). Se pide en cada `/solicitud-dba`.

## 4. Validación

Además de las de ADR-020 §3.6, el informe de conciliación incluye para cada columna del inventario:

- cuántos valores se tradujeron, cuántos quedaron vacíos y cuántos no existen en `persona` (huérfanos, que se listan y no se inventan);
- que ninguna columna «Por confirmar» se haya migrado sin decisión;
- que ninguna columna de id de usuario se haya traducido como persona, ni al revés.

## 5. Inventario

Evidencia:

- **FK:** tiene llave foránea a `persona`.
- **Código:** el código de SmartSIG, una vista o una función la une con `persona`, y al menos el 90 % de sus valores existe en `persona`.
- **Datos:** sin unión en el código, pero el 98 % o más de sus valores existe en `persona` y alguno no existe en `user_auth`, así que no puede ser un id de usuario.
- **PROCIENCIA:** confirmada como `id_persona` por PROCIENCIA (16/12/2026). `panel_evaluador.id_evaluador` se incluye porque todos sus valores están en `panel_evaluacion.id_evaluador`.
- **Por confirmar:** ver §3.9.

Las tablas vacías no aparecen. El módulo destino de cada tabla lo fija la especificación del módulo y `fuera-de-alcance.md`.

### `bytsscom_bytcore`

| Tabla | Columna | Evidencia | Valores distintos |
| :-- | :-- | :-- | --: |
| `area` | `id_user_boss` | FK | 18 |
| `calendar` | `id_persona` | FK | 1 |
| `employee` | `id_persona` | FK | 1 857 |
| `file_version` | `id_persona` | FK | 13 095 |
| `persona_cargo` | `id_persona` | FK | 6 |
| `persona_contacto` | `id_persona` | FK | 30 507 |
| `persona_cta_bco` | `id_persona` | FK | 3 772 |
| `persona_estudio` | `id_persona` | FK | 94 |
| `persona_familia` | `id_persona` | FK | 18 |
| `persona_familia` | `id_persona_fam` | Código | 38 |
| `persona_integrante` | `id_persona_integrante` | Código | 131 |
| `persona_integrante` | `id_persona` | Datos | 66 |
| `persona_otro_docu` | `id_persona` | Código | 311 |
| `persona_skill` | `id_persona` | FK | 2 |
| `persona_xrole` | `id_persona` | FK | 6 675 |
| `user_auth` | `id_persona` | FK | 22 928 |
| `user_auth_alias` | `id_persona` | Código | 223 |
| `user_favs` | `id_persona` | FK | 4 |

### `bytsscom_bytpoa`

| Tabla | Columna | Evidencia | Valores distintos |
| :-- | :-- | :-- | --: |
| `ee_comprobante` | `id_persona` | Código | 1 230 |
| `plan_item` | `id_responsable` | Datos | 10 |
| `solicitud_bm_modificacion` | `id_persona_rev` | FK | 1 |
| `solicitud_bm_modificacion` | `id_persona_sol` | FK | 2 |
| `solicitud_bm_modificacion_hist` | `id_persona_hist_sol` | Código | 3 |

### `bytsscom_bytsiaf`

| Tabla | Columna | Evidencia | Valores distintos |
| :-- | :-- | :-- | --: |
| `padron_persona` | `sys_id_persona` | Datos | 77 |
| `persona` | `sys_id_persona` | Datos | 595 |

### `bytsscom_bytsig`

| Tabla | Columna | Evidencia | Valores distintos |
| :-- | :-- | :-- | --: |
| `acta_po` | `id_coordinador` | Código | 1 029 |
| `acta_po` | `id_gestor` | Código | 306 |
| `acta_po` | `id_monitor_financiero` | Código | 33 |
| `acta_po` | `id_monitor_tecnico` | Código | 48 |
| `activity_support` | `id_persona` | Código | 1 |
| `alm_movimiento` | `id_persona_sol` | Código | 86 |
| `alm_movimiento` | `id_persona_ate` | Por confirmar | 16 |
| `alm_movimiento` | `id_persona_reg` | Por confirmar | 18 |
| `ame` | `id_persona` | FK | 101 |
| `ame_escala_assig` | `id_persona` | FK | 111 |
| `arap` | `id_user_reg` | Datos | 428 |
| `arap_integrante` | `id_persona` | FK | 6 126 |
| `avirap` | `id_monitor` | Código | 58 |
| `avirap` | `id_monitor_financiero` | Código | 37 |
| `avirap` | `id_coordinador` | Datos | 1 369 |
| `avirap` | `id_gestor_proy_coord_admin` | Datos | 528 |
| `avirap_integrante` | `id_persona` | Datos | 6 415 |
| `caja_chica` | `id_personal` | Código | 2 |
| `caja_chica_doc` | `id_persona` | FK | 529 |
| `caja_chica_recibo` | `id_persona` | FK | 129 |
| `caja_chica_recibo` | `id_recepciona_dinero` | Código | 83 |
| `caja_chica_solicitud` | `id_personal` | Por confirmar | 6 |
| `carta_fianza` | `id_persona_avala` | Código | 27 |
| `certificacion_sec` | `id_persona` | FK | 3 390 |
| `certificacion_sec` | `id_pers_reg` | Datos | 10 |
| `cheque` | `id_pers_anul_che` | Por confirmar | 7 |
| `comite_det` | `id_persona` | FK | 6 |
| `comite_miembro_nego` | `id_persona` | FK | 63 |
| `conciliacion_acta_firmante` | `id_persona` | Código | 6 |
| `conciliacion_proyecto_historico` | `id_persona` | Código | 7 |
| `contrato` | `id_persona` | FK | 3 915 |
| `contrato` | `id_coordinador` | Código | 3 369 |
| `contrato` | `id_monitor` | Código | 88 |
| `contrato` | `id_monitor_financiero` | Código | 80 |
| `contrato` | `id_pers_reg` | Código | 16 |
| `contrato_finan` | `id_persona` | Código | 1 622 |
| `conv_base_opinion` | `id_persona` | FK | 6 |
| `conv_consulta` | `id_persona` | FK | 768 |
| `conv_elegible_criterio` | `id_usuario` | Datos | 17 |
| `conv_especialista` | `id_especialista` | Código | 22 |
| `conv_evaluador` | `id_user_confirma` | Código | 219 |
| `conv_evaluador` | `id_evaluador` | Datos | 2 440 |
| `conv_evaluador` | `id_user_cambio` | Datos | 23 |
| `conv_evaluador_email` | `id_evaluador` | Datos | 19 |
| `conv_evaluador_email` | `id_pers_reg` | Código | 3 |
| `conv_evaluador_pago` | `id_persona` | Código | 336 |
| `conv_evaluador_pago_cta_bco` | `id_persona` | Datos | 314 |
| `conv_evaluador_pago_doc` | `id_persona` | Datos | 322 |
| `conv_formato_eval` | `id_usuario` | Código | 8 |
| `conv_panel_evaluador` | `id_evaluador` | Código | 2 398 |
| `conv_ppto_config` | `id_usuario` | Datos | 59 |
| `convocatoria` | `id_coordinador_susse` | Código | 18 |
| `convocatoria` | `id_coordinador_ud` | Código | 23 |
| `convocatoria` | `id_especialista_ud` | Código | 27 |
| `convocatoria` | `id_persona_contacto_ues` | Código | 17 |
| `coordinador_esquema_monitor` | `id_coordinador` | Datos | 5 |
| `coordinador_esquema_monitor` | `id_monitor` | Código | 32 |
| `cuenta_banco_mov` | `id_persona` | FK | 78 |
| `dispositivo_push` | `id_persona` | Datos | 1 020 |
| `encuesta_acceso` | `id_persona` | FK | 28 |
| `encuesta_invitado` | `id_persona` | Código | 881 |
| `encuesta_respuesta` | `id_persona` | Código | 591 |
| `encuesta_respuesta_opcion` | `id_persona` | Datos | 568 |
| `entidades` | `id_persona` | Datos | 1 956 |
| `esquema_finan` | `id_coordinador` | Código | 6 |
| `evaluador` | `id_persona` | FK | 3 093 |
| `evaluador_documentos` | `id_evaluador` | Datos | 118 |
| `evaluador_facademica` | `id_persona` | FK | 328 |
| `evaluador_produccion` | `id_persona` | FK | 296 |
| `excel` | `id_persona` | Datos | 123 |
| `hi_pac` | `id_especialista_adq` | Datos | 4 |
| `hi_pac` | `id_monitor` | Datos | 6 |
| `hi_proyecto` | `id_investigador` | Datos | 1 037 |
| `hi_proyecto` | `sys_id_persona_crea` | Datos | 124 |
| `hi_proyecto_asoc` | `id_entidad` | Código | 2 528 |
| `hi_proyecto_asoc` | `id_replegal` | Código | 1 196 |
| `hi_proyecto_equipo` | `id_integrante` | Datos | 7 150 |
| `hi_proyecto_equipo` | `id_persona_baja` | Datos | 173 |
| `inv_postulante_eva` | `id_evaluador` | Código | 1 698 |
| `inv_postulante_eva` | `id_user_cambio` | Datos | 20 |
| `medio_pago` | `id_persona` | Datos | 558 |
| `medio_pago` | `id_persona_c` | Datos | 79 |
| `memo_pago_eval` | `id_especialista` | Código | 2 |
| `memo_pago_eval` | `id_persona_reg` | Código | 1 |
| `memo_pago_eval_ca_det` | `id_persona` | Código | 3 |
| `memo_pago_eval_det` | `id_persona` | Código | 189 |
| `memo_requerimiento` | `id_responsable` | Código | 20 |
| `memo_requerimiento` | `id_user_reg_requ` | Código | 165 |
| `memo_requerimiento` | `id_user_solrequ` | Código | 204 |
| `memo_requerimiento_item` | `id_persona` | Código | 2 |
| `orden_compra` | `id_persona` | FK | 3 400 |
| `orden_compra` | `id_user_reg_oc` | Datos | 185 |
| `pac` | `id_especialista_adq` | FK | 4 |
| `pac` | `id_monitor` | Datos | 6 |
| `pac_conforme` | `id_especialista` | Datos | 4 |
| `pac_historial` | `id_persona` | Datos | 139 |
| `pago_evaluador` | `id_evaluador` | Código | 128 |
| `panel_evaluacion` | `id_evaluador` | PROCIENCIA | 31 |
| `panel_evaluacion_reporte` | `id_evaluador_eva3` | Datos | 32 |
| `panel_evaluacion_reporte` | `id_evaluador_eva1` | PROCIENCIA | 31 |
| `panel_evaluacion_reporte` | `id_evaluador_eva2` | PROCIENCIA | 31 |
| `panel_evaluador` | `id_evaluador` | PROCIENCIA | 31 |
| `panel_seleccion` | `id_responsable` | Código | 10 |
| `panel_seleccion` | `id_persona_reg` | Datos | 10 |
| `panel_seleccion_panelista` | `id_pers_reg` | Datos | 11 |
| `panel_seleccion_propuesta` | `id_pers_reg` | Datos | 13 |
| `panel_seleccion_propuesta_ilo` | `id_responsable` | Código | 9 |
| `panelista` | `id_persona` | Código | 314 |
| `pecosa` | `id_user_reg_pec` | Por confirmar | 6 |
| `pgas_contrato_hito_accion` | `id_persona_reg` | Código | 3 |
| `pgas_reunion` | `id_persona_bloqueo` | Código | 4 |
| `pgas_reunion` | `id_persona_registro` | Código | 4 |
| `planilla_calculada` | `id_persona` | FK | 2 |
| `planilla_persona` | `id_persona` | FK | 2 |
| `planilla_persona_tarea` | `id_persona` | FK | 2 |
| `postulante` | `id_persona` | Código | 19 456 |
| `postulante_comite_consistencia` | `id_persona` | Código | 8 |
| `postulante_elegible` | `id_persona_eval_elegible` | Código | 16 |
| `postulante_eval_analisis` | `id_evaluador` | Datos | 2 191 |
| `postulante_eval_evaluador` | `id_evaluador` | Datos | 2 202 |
| `postulante_eval_observaciones` | `id_evaluador` | Datos | 326 |
| `postulante_evaluador` | `id_evaluador` | Código | 2 396 |
| `postulante_evaluador` | `id_revisor` | PROCIENCIA | 12 |
| `postulante_evaluador_email` | `id_evaluador` | Datos | 1 060 |
| `postulante_evaluador_email` | `id_pers_reg` | Datos | 60 |
| `postulante_evaluador_instrumento` | `id_evaluador` | Datos | 772 |
| `postulante_evaluador_instrumento_det` | `id_evaluador` | Datos | 375 |
| `postulante_formato_eval` | `id_moderador` | Código | 7 |
| `postulante_hist` | `id_persona` | Código | 1 124 |
| `postulante_prop` | `id_persona` | Datos | 1 756 |
| `producto_academico` | `id_asesor` | Datos | 47 |
| `producto_academico` | `id_entidad` | Datos | 214 |
| `producto_academico_integrante` | `id_entidad` | Datos | 20 |
| `producto_academico_integrante_entidad` | `id_entidad` | Datos | 238 |
| `producto_academico_integrante_entidad` | `id_integrante` | Datos | 758 |
| `propuesta_asoc` | `id_persona` | PROCIENCIA | 135 |
| `proveedor` | `id_persona` | FK | 2 422 |
| `proyecto` | `id_gestor_proy_coord_admin` | Datos | 613 |
| `proyecto` | `id_investigador` | Datos | 1 221 |
| `proyecto_acta_equipo_asoc` | `id_entidad_asoc` | Código | 407 |
| `proyecto_acta_participacion_asoc` | `id_entidad_asoc` | Código | 133 |
| `proyecto_acta_visita` | `id_monitor` | Código | 47 |
| `proyecto_acta_visita` | `id_entidad_eje` | Datos | 172 |
| `proyecto_asoc` | `id_entidad` | Código | 3 518 |
| `proyecto_asoc` | `id_replegal` | Código | 2 056 |
| `proyecto_equipo` | `id_integrante` | FK | 13 707 |
| `proyecto_equipo` | `id_persona_baja` | Datos | 179 |
| `proyecto_estado` | `id_persona` | Código | 124 |
| `proyecto_hist` | `id_persona` | Datos | 1 432 |
| `proyecto_historial_obs` | `id_pers_lev` | Datos | 994 |
| `proyecto_historial_obs` | `id_pers_reg` | Datos | 79 |
| `proyecto_historial_obs` | `id_pers_ver` | Datos | 79 |
| `proyecto_indicador` | `id_pers_obs` | Datos | 41 |
| `proyecto_indicador` | `id_pers_reg` | Datos | 1 394 |
| `proyecto_indicador` | `id_pers_rev` | Datos | 61 |
| `proyecto_informe` | `id_monitor_aprueba` | Datos | 38 |
| `proyecto_informe` | `id_monitor_crea` | Datos | 26 |
| `proyecto_informe_apertura` | `id_persona` | FK | 6 |
| `proyecto_informe_hist` | `id_persona` | Datos | 1 584 |
| `proyecto_informe_ind_integrante` | `id_entidad` | FK | 103 |
| `proyecto_informe_ind_integrante` | `id_integrante` | Datos | 485 |
| `proyecto_informe_ind_logro` | `id_asesor` | Datos | 47 |
| `proyecto_informe_ind_logro` | `id_entidad` | Datos | 43 |
| `proyecto_informe_ind_logro` | `id_persona` | Datos | 299 |
| `proyecto_informe_vinculacion` | `id_persona` | FK | 338 |
| `proyecto_lab_entidad` | `id_entidad` | Datos | 42 |
| `proyecto_publicaciones_per` | `id_persona_postulante` | Datos | 81 |
| `recursos_humanos` | `id_persona` | Datos | 11 660 |
| `reg_adq_cotizacion` | `id_proveedor` | Código | 1 741 |
| `reg_adquisicion` | `id_pers_reg` | Por confirmar | 17 |
| `reg_adquisicion_item` | `id_proveedor` | Datos | 184 |
| `registro_fase` | `id_persona` | Código | 3 578 |
| `registro_sec` | `id_persona_user` | FK | 58 |
| `ren_infractor` | `id_persona` | FK | 59 |
| `ren_proceso` | `id_concluye` | FK | 3 |
| `ren_proceso` | `id_reporta` | FK | 12 |
| `ren_proceso` | `id_aprob_coord` | Por confirmar | 4 |
| `ren_proceso` | `id_aprob_resp` | Por confirmar | 3 |
| `retroalimentacion` | `id_evaluador` | Código | 2 085 |
| `ud_memo` | `id_persona_reg` | Datos | 5 |

### `bytsscom_contractual`

| Tabla | Columna | Evidencia | Valores distintos |
| :-- | :-- | :-- | --: |
| `cont_contrato_pagos` | `id_responsable_adq` | Código | 3 |
| `cont_contrato_proveedor` | `id_proveedor` | Datos | 232 |
| `cont_contrato_supervisor` | `id_supervisor` | Código | 37 |

### `bytsscom_fondos`

| Tabla | Columna | Evidencia | Valores distintos |
| :-- | :-- | :-- | --: |
| `concurso_favorito` | `id_persona` | Código | 46 |
| `concursos_log` | `idpersona` | Datos | 11 |
| `dispositivo_push` | `id_persona` | Datos | 295 |
