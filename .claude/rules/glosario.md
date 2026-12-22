# Glosario Oficial de Negocio (Español ↔ Inglés Técnico)

Para cumplir la **Regla de Oro de Idiomas** (código, OpenAPI, Redis y SQL en inglés; documentación y mensajes funcionales en español), utiliza **siempre** estas equivalencias exactas y evita sinónimos arbitrarios.

SMR reprograma SmartSIG módulo a módulo: los términos de negocio salen de su documentación (`D:\Proyectos\Documentacion SMARTSIG`, glosario en `2. arquitectura/08-glosario.md` y dominios en `3. dominios/`). La columna **SmartSIG** indica la tabla, columna o código heredado solo como referencia para entender el legado y migrar datos; nunca se usa como nombre en SMR.

## 1. Términos por módulo

### 1.1 Transversales

| Término de Negocio (Español) | Término Técnico (Inglés) | Ejemplos en Código / OpenAPI / BD | SmartSIG |
| :--------------------------- | :----------------------- | :-------------------------------- | :------- |
| Estado | `<Aggregate>Status` (`enum`) | `ContestStatus`, `status`, `status_code` | Columnas `esta_*`, `estado_*` |
| Monto / Moneda | `Money` (`amount` + `currency`) | `Money`, `totalAmount`, `total_amount`, `currency_code` | `monto_*`, `moneda` |
| Tipo de cambio | `ExchangeRate` | `ExchangeRate`, `exchange_rate` (en `ssg_security`, registrado desde el evento de M10) | `TipoCambioSBSJob` |
| Fuente de financiamiento | `FundingSource` | `fundingSourceId`, `funding_source_id` | `fuente` |
| Identificador de correlación | `CorrelationId` | `correlationId`, `X-Correlation-Id` | — |
| Clave de idempotencia | `IdempotencyKey` | `idempotencyKey`, `Idempotency-Key`, `idempotency_keys` | — |
| Evento de salida (Outbox) | `OutboxEvent` | `OutboxEvent`, `outbox_events` | — |
| Salida de auditoría (entrada pendiente de enviar a M0, en el esquema de cada API; ADR-030) | `AuditOutbox` | `audit_outbox` | — |
| Identificador público (el único que sale del servicio: API, eventos, colas y auditoría; ADR-030) | `publicId` | `public_id`, `<nombre>_public_id` para referencias a otro servicio | — |
| Entidad (institución dueña de los datos; SMR usa solo PROCIENCIA; ADR-030) | `entityId` | `entity_id`, `smr.entity-id`, `util.set_context` | — |
| Versión de fila (bloqueo optimista) | `version` (dominio y API) | `row_version` | — |
| Evento recibido (Inbox) | `InboxEvent` | `InboxEvent`, `inbox_events` | — |
| Consumo de proveedor externo (un intento de llamada de M10 a un proveedor, sin datos personales; ADR-023) | `ProviderCall` | `ProviderCall`, `provider_calls` (esquema `ssg_external`) | `historico_consultas_servicio` (`servicio` `CVD`/`D`/`R`/`S`, `estado` 1/0 con texto en `de_status`; guarda el documento y la respuesta completa: no se migra) |
| Resultado del consumo | `ProviderCallOutcome` (`SUCCESS`, `NOT_FOUND`, `INVALID_REQUEST`, `PROVIDER_ERROR`, `TIMEOUT`, `CIRCUIT_OPEN`, `RATE_LIMITED`, `UNAUTHORIZED`) | `outcome` | — |
| Entrada de auditoría (cambio de un agregado auditado o escritura fallida; una sola tabla cuyo único dueño es M0 `audit-monitoring`, alimentada por cola; ADR-026, reemplaza a `AuditRecord` de ADR-024) | `AuditEntry` | `AuditEntry`, `audit_entries` (esquema `ssg_audit`), `/v1/audit-entries`, `audit-entry.v1`, puerto `AuditTrail`, contexto `AuditContext` | `public.tbl_audit_iud` (trigger en 572 tablas, fila completa) y `bytsscom_auditoria.aud_*`: no se migran |
| Tipo de entrada de auditoría | `AuditEntryType` (`DATA_CHANGE`, `WRITE_REQUEST`, `SESSION`; este último solo de M01) | `entryType`, `entry_type` | — |
| Resultado de la entrada de auditoría | `AuditResultCode` (`OK`, `FAILED`, `DENIED`, `ERROR`) | `result_code` | — |
| Hecho de sesión (registrado como `SESSION`; ADR-029 §3.7) | `SessionAction` (`LOGIN`, `LOGIN_FAILED`, `LOGOUT`, `SESSION_CLOSED`, `ACCOUNT_LOCKED`, `ACTIVATION_REQUESTED`, `ACCOUNT_ACTIVATED`, `PASSWORD_CHANGED`, `PASSWORD_RESET_REQUESTED`, `MFA_CODE_SENT`, `MFA_CODE_ACCEPTED`, `MFA_CODE_BLOCKED`, `TRUSTED_DEVICE_ADDED`, `TRUSTED_DEVICE_REMOVED`) | `action`, `business_action`, `v_login_log` | `user_sesion` (bitácora) |
| Política de lo auditado (agregado auditable por API, obligatorio u opcional, y si el opcional está activo: «matricular» y «quitar») | `AuditPolicy` | `AuditPolicy`, `audit_policies` (`is_mandatory`, `is_enabled`, `mandatory_reason`; «sin clasificar» = opcional que nadie revisó, ADR-026 §3.6), `/v1/audit-policies/{api}/{aggregateType}` | `aud_register` (tablas matriculadas) |
| Tipo de actor | `ActorType` (`USER`, `SERVICE`, `SYSTEM`) | `actorType`, `actorId`, `onBehalfOf` | — |
| Registro de acceso (petición auditada en CloudWatch: escrituras, `401`/`403`, visualización y exportación de datos personales) | `AccessAuditEntry` | logger `AUDIT`, `x-smr-personal-data`, `x-smr-export` | `aud_transaction` (usuario, IP y ruta de cada escritura; la captura del cuerpo está comentada en el código) |
| Resumen de consumo por proveedor, API y mes | `ProviderUsageSummary` | `/v1/provider-usage-summaries` | — |

### 1.2 M01 · `platform-security`

| Término de Negocio (Español) | Término Técnico (Inglés) | Ejemplos en Código / OpenAPI / BD | SmartSIG |
| :--------------------------- | :----------------------- | :-------------------------------- | :------- |
| Persona (natural o jurídica) | `Person` | `Person`, `PersonId`, `/v1/persons`, `person` (`person_type` `N`/`J`), `person_contact` | `persona` |
| Usuario (una persona puede tener uno por tipo de cuenta; ADR-029 §3.2) | `User` | `User`, `userId`, `app_user`, `user_credential` | `user_auth` |
| Tipo de cuenta (fija el prefijo de ingreso, el bloqueo y los plazos de sesión) | `AccountType` (`STAFF`, `PROJECT_LEAD`, `APPLICANT`, `EXTERNAL`) | `accountType`, `account_type` | tipo de `user_auth` (prefijo `DINA:` para postulantes) |
| Rol (global, sin entidad; un usuario tiene varios) | `Role` | `Role`, `role`, `user_role`, código `smr-<role>`; claim `roles` del token emitido por M01 (ADR-029; antes grupos de Cognito, ADR-015) | `role`, `user_role` (no se migran) |
| Opción de menú (una sola aplicación; se asigna por rol, nunca directo al usuario; solo muestra, no autoriza) | `MenuItem` | `MenuItem`, `menu_item`, `role_menu_item`, `v_user_menu` | `menu`, `menu_role` (`user_menu` se elimina) |
| Sesión de usuario (renovación opaca rotativa) | `UserSession` | `UserSession`, `user_session`, `sid` | `user_sesion` |
| Equipo confiable (omite el código del segundo factor durante un plazo) | `TrustedDevice` | `TrustedDevice`, `trusted_device` | `user_dispositivo_seguro` |
| Área / Unidad orgánica | `OrganizationalUnit` | `OrganizationalUnit`, `organizationalUnitId`, `org_unit` | `area` |
| Institución | `Institution` | `Institution`, `InstitutionId` (en la base es `person` con `person_type = 'J'`) | `institucion` |
| Datos bancarios (cuentas de una persona o institución; varias por titular, con estado y moneda y campos por país: CCI, SWIFT, IBAN, CLABE, CBU, BSB, ABA, banco intermediario. Solo M01 los escribe; la API devuelve el número enmascarado salvo con permiso de pagos y registra cada cambio. M02, M03 y M06 guardan una copia congelada de la cuenta al validar cada pago o desembolso, para que un cambio posterior no lo altere) | `BankAccountDetails` | `BankAccountDetails`, `bankAccountDetailsId`, `/v1/persons/{personId}/bank-accounts` (sin tabla en `ssg_security` en la base v1.1.0, donde el DBA la puso en M06 como `payment_account`; por revisar, ADR-030 §5 punto 12) | `persona_cta_bco` (la escriben `core.api`, `sig.api` y `convocatoria.api`); copia congelada del pago a evaluadores en `conv_evaluador_pago_cta_bco` |
| Ítem de catálogo (lista) | `CatalogItem` | `CatalogItem`, `CatalogItemId`, `/v1/catalog-items`, `catalog_item` | `lista` |
| Tipo de catálogo (entidad; incluye los catálogos comunes que antes estaban dentro de las listas de los formularios: ubigeo, país, tipo de documento, sexo y áreas OCDE) | `CatalogType` | `catalogType`, `catalog` | `lista.entidad`; además grupos de `conv_lista` (`DISTRITO`, países) y los campos `ORIGEN-*`, `OCDE-*`, `POSTULANTE-TIPO_DOCUMENTO` y `POSTULANTE-SEXO` del formato |
| Plantilla de mensaje | `MessageTemplate` | `MessageTemplate`, `messageTemplateId`, `notification_template` | `message_template` |
| Notificación | `Notification` | `Notification`, `/v1/notifications`, `notification` | `notification`, `sig_notificacion` |

### 1.3 M02 · `contest-submission-evaluation`

| Término de Negocio (Español) | Término Técnico (Inglés) | Ejemplos en Código / OpenAPI / BD | SmartSIG |
| :--------------------------- | :----------------------- | :-------------------------------- | :------- |
| Convocatoria | `Contest` | `Contest`, `ContestId`, `/v1/contests`, `contests` | `convocatoria` |
| Estado de convocatoria | `ContestStatus` | `status` | `convocatoria.esta_conv` |
| Concurso (portal público de fondos) | `FundingOpportunity` | `FundingOpportunity`, `/v1/funding-opportunities` | `bytsscom_fondos.concurso` (enlazado por `id_interno`) |
| Calendario de convocatorias | `ContestCalendar` | `ContestCalendar` | `calendario_convocatoria` |
| Bases de la convocatoria | `ContestGuidelines` | `contestGuidelines` | — |
| Esquema financiero | `FinancingScheme` | `financingSchemeId` | `esquema_finan` |
| Convenio de financiamiento | `FundingAgreement` | `fundingAgreementId` | convenio (ej. BM 43) |
| Partida presupuestal | `BudgetLine` | `BudgetLine`, `budgetLineId` | `conv_partida_*` |
| Rubro de gasto | `ExpenseCategory` | `expenseCategoryId` | `conv_pptorubro` |
| Restricción de la convocatoria | `ContestRestriction` | `ContestRestriction` | `conv_restriccion` |
| Modalidad de la convocatoria (con su propia cartilla y cuota) | `ContestModality` | `ContestModality`, `contestModalityId` (entidad propia de cada convocatoria con código, nombre, nombre en inglés, cartilla y cuota; la postulación guarda `contestModalityId`, no un valor de lista del formulario) | Sin tabla maestra: `informacion_propuesta.id_modalidad` (texto) lo llena el campo del formato con `"exportcolumn":"id_modalidad"`, con opciones fijas en el formato (PIS/PIA/PIM, PIAR/PIAL/PISL, TRL2/TRL3, TRL6/TRL7, A/B, I/M/A; el mismo código cambia de sentido entre convocatorias) o de `conv_lista` (`CATEGORIA`, `MOV_TI_PAS_MOD_2025`). `modalidad_proyecto` está vacía y no se usa; `esquema_finan_modalidad` (9 filas, 2 esquemas) solo la usa el plan del concurso (`plan_concurso_presupuesto`). Se migra leyendo los formatos de cada convocatoria |
| Meta física (número de proyectos a adjudicar; solo referencial: se muestra en el acta de selección y en reportes, pero no limita la cuota de postulaciones ni los contratos) | `ProjectTarget` | `projectTarget` | `convocatoria.meta_proyectos_conv` (en SmartSIG también limita los contratos: meta menos contratos firmados) |
| Cuota de postulaciones (máximo de enviadas por convocatoria o modalidad; al alcanzarse cierra la recepción, gana la primera que llega a la BD) | `SubmissionQuota` | `submissionQuota` | `convocatoria.fl_cuota`, `nu_cuota` y `fe_cuota` (momento en que se alcanzó; cierre con `UPDATE` condicional al contar las enviadas); cuota por tipo con `fl_cuotatipo`, `id_cuotatipo` (campo del formato) y límites fijos en el código para una convocatoria; independiente de la meta física |
| Formato (formulario de postulación) | `SubmissionForm` | `SubmissionForm`, `submissionFormId` | `formato_pos` |
| Campo del formato | `FormField` | `FormField` | `formato_pos_item` |
| Regla del formato | `FormRule` | `FormRule` | `formato_pos_event` |
| Lista de opciones del formulario (general o de una sola convocatoria; puede ser jerárquica, ej. palabras clave por disciplina o clasificación IPC de patentes) | `FormOptionList` | `FormOptionList`, `formOptionListId`, `contestId` (vacío si es general) | `conv_lista.grupo_lista` (referida desde `formato_pos_item.config_item` con `listsource`); 291 grupos, 58 con número de convocatoria y 33 con año en el nombre |
| Opción de la lista (código, texto, texto en inglés, opción padre y orden) | `FormOption` | `FormOption`, `code`, `label`, `labelEn`, `parentFormOptionId`, `sortOrder` | fila de `conv_lista` (`codigo`, `des_lista`, `des_lista_en`, `id_conv_lista_sup`, `nu_orden`) |
| Opciones fijas del campo (solo para opciones de un único uso; las repetidas, como Sí/No, Sexo, Público/Privado o Grado académico, se unifican en una `FormOptionList` común al migrar) | `FormField.options` | `options` | `"items"` dentro de `formato_pos_item.config_item` (1 156 listas distintas, con grafías repetidas: Sí/No en 4 formas) |
| Origen dinámico de opciones (las opciones salen de datos ya registrados en la misma postulación: entidades, equipo, objetivos, métodos; no es un catálogo) | `FormDynamicSource` | `dynamicSource` | `"sourcecombo"` en `formato_pos_item.config_item` (ej. `list_EntidadSolicitante`, `list_Equipo`; 24 orígenes) |
| Tarifa de manutención por país (monto de manutención y seguro médico por país de destino, por convocatoria de becas o movilizaciones) | `LivingAllowanceRate` | `LivingAllowanceRate`, `countryCode`, `livingAllowance`, `healthInsurance` (`Money`) | columnas `manutencion`, `seguro_medico` y `moneda` de `conv_lista` (13 grupos, ej. `PAIS_MOVILIZACIONES`, `PAIS_BECAS`); en SMR sale de la lista de opciones |
| Postulación / Ficha de postulación (también llamada «propuesta») | `Submission` | `Submission`, `SubmissionId`, `/v1/submissions`, `submissions`. No usar `Application` (choca con la capa `*-application`) ni `Proposal` | `postulante` (la tabla es la postulación) |
| Estado de postulación | `SubmissionStatus` | `status` | `postulante.estado_pos` |
| Postulante (persona que postula) | `Applicant` | `applicantId` | `postulante.id_persona` |
| Integrante | `TeamMember` | `TeamMember`, `teamMembers` | `list_integrantes` |
| Ficha de postulación (PDF) | `SubmissionSheet` | `submissionSheetDocumentId` | `id_file_postulante` |
| Ampliación de plazo | `DeadlineExtension` | `DeadlineExtension` | `formato_pos_fecha`, `fl_apertura` |
| Consulta | `Inquiry` | `Inquiry`, `/v1/inquiries` | `conv_consulta` |
| Pre-evaluación (revisión automática de requisitos antes de la evaluación) | `PreEvaluation` | `PreEvaluation`, `preEvaluationId` | Sin tabla documentada (el estudio PUCP cita `id_preevaluacion`) |
| Regla de pre-evaluación | `PreEvaluationRule` | `PreEvaluationRule` | — |
| Elegibilidad | `Eligibility` | `Eligibility` | `postulante_elegible` |
| Criterio de elegibilidad | `EligibilityCriterion` | `EligibilityCriterion` | `postulante_elegible_criterio` |
| Evaluación | `Evaluation` | `Evaluation`, `EvaluationId`, `/v1/evaluations`, `evaluations` | `postulante_evaluador` |
| Estado de la evaluación (solo `SUBMITTED` y no excluida por `EvaluationQualityControl` cuenta para la nota, el dirimente, el resultado y la retroalimentación; ver §2) | `EvaluationStatus` | `status` | `postulante_evaluador.estado_eval` |
| Observación a la evaluación (la registra el revisor de calidad; mientras está abierta la evaluación no cuenta; al levantarla el evaluador reenvía y vuelve a `SUBMITTED`; el historial queda en la observación, no en el estado) | `EvaluationObservation` | `EvaluationObservation`, `resolvedAt` | `postulante_evaluador.obser_eval`, `id_revisor`; estados `O` y `L` |
| Control de calidad de la evaluación (revisión interna de los especialistas de la SUSB sobre una evaluación ya `SUBMITTED`; si declaran que no cumple los estándares, la evaluación queda excluida: no cuenta para la nota final, el dirimente ni la retroalimentación, pero sí para el pago a evaluadores. Es interno: el evaluador no lo ve ni lo levanta, a diferencia de `EvaluationObservation`. Se puede deshacer, y cada cambio recalcula la nota final. Si al excluirla quedan menos evaluaciones válidas que las requeridas por la convocatoria (por categoría si las usa), se avisa al especialista para que asigne otro evaluador; la asignación no es automática, porque la decide el especialista) | `EvaluationQualityControl` | `EvaluationQualityControl`, `excludedByQualityControl`, `qualityControlComment` | `postulante_evaluador.has_control_calidad` (`true` = excluida; 123 evaluaciones en 25 convocatorias), `control_calidad_comen`, `updateControlCalidadFromPostulanteEvaluacion` (recalcula con `generarNotasDeEvaluacionFinalDelPostulante`); la excluyen también la detección del dirimente y `getPostulantesEvaluadosForInsertRetroalimentacion`; las consultas de pago no la filtran |
| Motivo de reasignación (lo registra el especialista al reasignar a mano; la reasignación por conflicto de interés lo pone sola) | `ReassignmentReason` (`CONFLICT_OF_INTEREST`, `DEADLINE_MISSED`, `WITHDRAWN`, `OTHER`) | `reassignmentReason`, `reassignmentComment` | sin columna: solo `is_conflicto_interes = 'S'` distingue el conflicto; las demás `R` (≈2 400 de 2 583) son reasignaciones manuales (`reasignarEvaluadorFromPostulante`) por no evaluar a tiempo o por retirarse; al migrar van como `OTHER` |
| Cartilla de evaluación | `EvaluationScorecard` | `EvaluationScorecard` | `cartilla_eval` |
| Criterio de la cartilla (con peso, nota de 0 a 5) | `ScorecardCriterion` | `ScorecardCriterion`, `weight` | `conv_formato_eval` (secciones y subcriterios) |
| Puntaje mínimo aprobatorio (ej. 3,5) | `PassingScore` | `passingScore` | `conv_formato_eval.min_puntaje` |
| Tipo de evaluación: simple (un evaluador) o por pares (dos o más) | `EvaluationType` (`SINGLE`, `PEER`) | `evaluationType` | `convocatoria.tipo_evaluacion` (`S`, `P`) |
| Panel de evaluación | `EvaluationPanel` | `EvaluationPanel` | `conv_panel` |
| Evaluador | `Evaluator` | `Evaluator`, `evaluatorId` | `conv_panel_evaluador` |
| Invitación al evaluador (con plazo de respuesta, vencido = desiste, y plazo de evaluación; al aceptar se crea el usuario y se asigna) | `EvaluatorInvitation` | `EvaluatorInvitation`, `/v1/evaluator-invitations` | `conv_evaluador.cant_invitaciones`, `fnc_msg_invitacion_evaluador` |
| Categoría del evaluador en la convocatoria (general, tecnología o innovación; la convocatoria declara qué categorías usa y cuántos evaluadores de cada una, lo normal con categorías es 2 de tecnología y 1 de innovación) | `EvaluatorCategory` (`GENERAL`, `TECHNOLOGY`, `INNOVATION`) | `evaluatorCategory`, `requiredEvaluators` | `convocatoria.tipo_evaluador` (`E`, o `I,T` en 7 convocatorias: 434, 442, 444, 449, 453, 464, 467); categoría de cada evaluador en `conv_evaluador.tipo_evaluador_conv`; SmartSIG no guarda la cantidad requerida (la deduce del máximo asignado). No confundir con `conv_panel_evaluador.tipo_evaluador` (`E` evaluador, `D` dirimente) ni con `evaluador_grupo` (red de origen: Red Iberoamericana, Colciencias, DINA) |
| Evaluador dirimente. Solo se evalúa cuando todas las evaluaciones asignadas y no reasignadas están en `SUBMITTED` (en todas las ramas; SmartSIG no lo exige en la rama tecnología contra innovación). Sin categorías: se pide si hay exactamente dos evaluadores que terminaron, uno aprueba y otro desaprueba, el promedio de ambos es menor que el puntaje mínimo y la diferencia de notas es mayor o igual al umbral. Con categorías (2 de tecnología y 1 de innovación): se pide si hay desacuerdo entre los dos de tecnología (su promedio menor que el mínimo y diferencia mayor o igual al umbral; se pide aunque el promedio con innovación apruebe, como en SmartSIG; el estudio PUCP no trata el dirimente) o entre tecnología e innovación (uno aprueba y otro desaprueba) y el promedio de ambos grupos, `(promedio tecnología + innovación) / 2`, es menor que el mínimo; en este último caso no se exige el umbral. En ambos casos la nota final es el promedio por criterio de todos los evaluadores, incluido el dirimente (ej. 2 + 1 + dirimente = promedio de las 4 notas) | `TiebreakerEvaluator` | `TiebreakerEvaluator` | detección completa (todas las categorías, umbral por convocatoria): `EvaluacionMapper.getPostulantesByCartillaDirimente`, que alimenta la pantalla «postulantes dirimente» donde se asigna el dirimente (la misma lógica marca la columna en `getMonitoreoEvaluadoresFromConvocatoria`); registro automático solo sin categorías y con la clave global: `buscarYRegistrarDirimentes` → `getPostulantesDirimentes` → `postulante_dirimente` (566 registros en 25 convocatorias sin categorías, 15 en 6 con categorías). SMR usa una sola detección para todos los casos con el umbral de la convocatoria. Dos innovadores solos nunca califican (se exige 2 generales o 2 de tecnología); nota: `generarNotasDeEvaluacionFinalDelPostulante` + `fnc_evaluacionFinalUpdate` (promedio de todos; así quedó en 76 de 82 casos y en todos los de categorías). `fnc_ponderarConDirimente` (promedio solo del lado del dirimente) solo corre si el dirimente es el último en enviar y se pisa al recalcular: no se replica. Las reglas se mantienen; el código se rehace con los estándares de SMR |
| Umbral para dirimente (diferencia de notas, ej. 1,7; se compara con mayor o igual; se configura por convocatoria) | `TiebreakerThreshold` | `tiebreakerThreshold` | `convocatoria.prom_dif_dirimente` (por convocatoria, 1,7 en todas; lo usa la detección con categorías) y clave global `sig.evaluacion.promedio.dirimente` (la usa la detección sin categorías) |
| Nota / Puntaje | `Score` | `score`, `finalScore` | `fnc_evaluacionFinalUpdate` |
| Puntaje adicional (bonificación de las bases) | `BonusScore` | `bonusScore` | `postulante_panel.bonificacion` |
| Criterio de puntaje adicional | `BonusCriterion` | `BonusCriterion` | `conv_criterio_adicional` |
| Forma de aplicar el puntaje adicional: simple (el primero que cumple) o acumulativa (suma todos) | `BonusApplicationMode` (`FIRST_MATCH`, `CUMULATIVE`) | `bonusApplicationMode` | funciones `fnc_get_bonificacion_postulante*` |
| Nota máxima (ej. 5; la nota final con puntaje adicional no la supera) | `MaxScore` | `maxScore` | tope fijo 5,00 en `fnc_evaluacionfinalupdate` |
| Resultado preliminar (nota final y aprobado o desaprobado, antes de selección) | `PreliminaryResult` | `PreliminaryResult` | `vw_postulante_panel.result_final` |
| Retroalimentación | `Feedback` | `Feedback` | `retroalimentacion` |
| Análisis de similitud (Turnitin; lo dispara una persona, no el envío de la postulación, y se registra quién lo hizo; requiere la conformidad EULA de ese usuario; los resultados se recogen cada 15 min) | `SimilarityCheck` | `SimilarityCheck`, `requestedBy` | `postulante_reporte_similitud` |
| Decisión (AP / DP / NE) | `FundingDecision` | `FundingDecision` | `updatePostulanteDecision` |
| Selección | `Selection` | `Selection` | `panel_seleccion` |
| Panel de selección | `SelectionPanel` | `SelectionPanel` | `panel_seleccion` |
| Panelista | `Panelist` | `Panelist`, `panelistId` | `panelista` |
| Criterio de selección (cumple o no cumple) | `SelectionCriterion` | `SelectionCriterion` | criterios del panel de selección |
| Evaluación del panelista (cumplimiento por criterio, voto y justificación) | `PanelistReview` | `PanelistReview` | `panel_seleccion_panel_prop` |
| Conflicto de interés (es lo primero que declara el evaluador al abrir la propuesta asignada, antes de evaluar. En evaluación: si lo declara, su evaluación pasa a `REASSIGNED`, ya no puede evaluarla y se asigna otro evaluador. En selección: el panelista lo marca solo para esa propuesta del panel, no califica ninguno de sus criterios (quedan en blanco) y sigue evaluando las demás propuestas del panel; no hay reasignación porque el panel tiene un número fijo de propuestas) | `ConflictOfInterest` | `conflictOfInterest`, `conflictOfInterestDeclaration` | evaluación: `postulante_evaluador.is_conflicto_interes` (`S`/`N`), `updatePostulanteEvaluadorConflictoInteres`; selección: `panel_seleccion_panel_prop.dj_coi`, `updatePanelistaPropuestaConflictoInteres` |
| Declaración jurada de conflictos de interés y confidencialidad (una por propuesta asignada, igual para evaluador y panelista: el mismo texto en tres partes, conflictos de interés personal, institucional y financiero y no ser postulante; confidencialidad y prohibiciones, incluido no usar IA para analizar ni comentar las propuestas; y reserva de la identidad del evaluador según el literal r) del art. 15 de la Ley 31250. Respuesta sí/no y una descripción opcional de otras relaciones, hasta 3 000 caracteres, que se puede llenar aunque responda que no. Guarda la versión del texto aceptado y la fecha. El número de documento y el domicilio no se copian: salen de `Person` en M01. Con «no» el evaluador pasa a evaluar y el panelista queda asignado a esa propuesta; con «sí», ver `ConflictOfInterest`) | `ConflictOfInterestDeclaration` | `ConflictOfInterestDeclaration`, `hasConflict`, `otherRelationshipsDescription`, `declarationTextVersion`, `declaredAt` | texto fijo en el frontend (`evaluacion/evaluador/postulante/edit/dj` y `seleccion/panelista/dj`, sin versión). Evaluación: `postulante_evaluador.is_conflicto_interes`, `conflicto_interes_descrip`, `numerodocumento`, `domicilio` (`S` → `R`). Selección: `panel_seleccion_panel_prop.dj_coi`, `comen_dj_coi`, `fecha_confirmacion`, `motivo_rechazo` = «Conflicto de interés» (`S` → `X` rechazo; `N` → `A` asignado) y `panelista.numero_documento`, `domicilio` (por panelista, no por propuesta). `id_doc_declaracionconf` solo lo usa el `sig.api` antiguo |
| Decisión de selección: seleccionada, no seleccionada o accesitaria (la del panelista y la final del panel) | `SelectionDecision` (`SELECTED`, `NOT_SELECTED`, `ALTERNATE`) | `selectionDecision` | `S`, `N`, `A` |
| Postulación asignada a un panel de selección | `PanelSubmission` | `PanelSubmission`, `submissionId` | `panel_seleccion_propuesta` |
| Accesitario | `Alternate` | `alternate` | `habilitarPropuestaAccesitaria` |
| Resolución (aprueba seleccionados y accesitarios; va antes del contrato; no existe en SmartSIG, requisito PUCP) | `Resolution` | `Resolution`, `resolutionId`, `/v1/resolutions` | Sin tabla (`negocio_contrato.resolucion_nro`, `fl_resolucion` en ITAP e ITC) |
| Acta | `Minutes` | `SelectionMinutes` | actas de selección |
| Negociación | `Negotiation` | `Negotiation` | estado `V` de `postulante` |
| Informe de levantamiento de observaciones (ILO): uno por propuesta seleccionada; el responsable técnico levanta las observaciones de evaluación y selección antes del contrato | `ObservationResolutionReport` | `ObservationResolutionReport`, `/v1/observation-resolution-reports` | `ilo` (`P`, `N`, `E`, `O`, `L`) |
| Pago a evaluadores | `EvaluatorPayment` | `EvaluatorPayment` | `conv_evaluador_pago` |
| Tarifa de pago a evaluadores (monto por evaluación y por panel) | `EvaluatorPaymentRate` | `ratePerEvaluation`, `ratePerPanel` | `monto_x_eval`, `monto_x_panel` |
| Listado de pago a evaluadores (se aprueba por BPM con firma digital del responsable; una observación rechaza todo el listado) | `EvaluatorPaymentList` | `EvaluatorPaymentList`, `evaluatorPaymentListId` | `conv_evaluador_pago.id_req_pago`, `pago_evaluador` |
| Encuesta | `Survey` | `Survey`, `/v1/surveys` | `encuesta` |

### 1.4 M03 · Proyectos y seguimiento

| Término de Negocio (Español) | Término Técnico (Inglés) | Ejemplos en Código / OpenAPI / BD | SmartSIG |
| :--------------------------- | :----------------------- | :-------------------------------- | :------- |
| Contrato de subvención | `GrantAgreement` | `GrantAgreement`, `grantAgreementId` | `contrato` |
| Proyecto | `Project` | `Project`, `ProjectId`, `/v1/projects` | `proyecto` (mismo id que `contrato`) |
| Subvención | `Grant` | `Grant`, `grantAmount` | — |
| Subvencionado | `Grantee` | `granteeId` | `id_subvencionado` |
| Entidad ejecutora (EE) | `ExecutingEntity` | `executingEntityId` | `proyecto_asoc` |
| Responsable técnico / Investigador principal (RT / IP) | `PrincipalInvestigator` | `principalInvestigatorId` | `id_coordinador` |
| Monitor técnico | `TechnicalMonitor` | `technicalMonitorId` | `id_monitor` |
| Monitor financiero | `FinancialMonitor` | `financialMonitorId` | `id_monitor_financiero` |
| Hito | `Milestone` | `Milestone`, `milestoneId` | `proyecto_hito` |
| Plan operativo del proyecto (POP / PO) | `OperationalPlan` | `OperationalPlan` | `proyecto.est_proy_po` |
| Programación técnica (PT) | `TechnicalSchedule` | `TechnicalSchedule` | `pt` |
| Programación técnica y financiera (PTF) | `FinancialSchedule` | `FinancialSchedule` | `ptf` |
| Ficha técnica | `TechnicalSheet` | `TechnicalSheet` | `fichatecnica` |
| Observación | `Observation` | `Observation` | `proyecto_historial_obs` |
| Cronograma de desembolsos | `DisbursementSchedule` | `DisbursementSchedule` | `contrato_progdes` (pantalla `cd`) |
| Cuota de desembolso | `DisbursementInstallment` | `DisbursementInstallment`, `disbursementInstallmentId` | fila de `contrato_progdes` |
| Solicitud (requerimiento) de desembolso: pide una o varias cuotas, o cuotas de varios proyectos de una convocatoria (masiva) | `DisbursementRequest` | `DisbursementRequest`, `/v1/disbursement-requests` | `memo_requerimiento` con `id_memo_tipo = 'DESEM'` |
| Desembolso (dinero entregado tras el CA, el devengado y el giro) | `Disbursement` | `Disbursement`, `/v1/disbursements` | `certificacion` con `id_certdoc = 'DESEM'`, `registro_fase` |
| Comprobante de gasto | `ExpenseReceipt` | `ExpenseReceipt` | `proyecto_comprobante` |
| ARAP (acta de acompañamiento y revisión de avances) | `ProgressReview` | `ProgressReview` | `arap` |
| Informe técnico financiero (ITF) | `TechnicalFinancialReport` | `TechnicalFinancialReport` | `proyecto_informe` |
| Reporte del ITF (RITF) | `TechnicalFinancialAssessment` | `TechnicalFinancialAssessment` | `proyecto_informe` (reporte) |
| Informe final de resultados (IFR) | `FinalResultsReport` | `FinalResultsReport` | `informefinal` |
| Reporte del IFR (RIFR) | `FinalResultsAssessment` | `FinalResultsAssessment` | `reportefinal` |
| Informe técnico de ampliación de plazos (ITAP) | `ExtensionRequest` | `ExtensionRequest` | `itap` |
| Informe técnico de cambios (ITC) | `ChangeRequest` | `ChangeRequest` | `itc` |
| Visita de supervisión | `SupervisionVisit` | `SupervisionVisit` | `proyecto_supervision` |
| Plan de adquisiciones (PAC) | `ProcurementPlan` | `ProcurementPlan` | `pac` |
| Plan de gestión de datos (PGD) | `DataManagementPlan` | `DataManagementPlan` | `pgd` |
| Salvaguarda (PGAS) | `Safeguard` | `Safeguard` | `pgas`, `proyecto_salvaguarda` |
| Indicador | `Indicator` | `Indicator` | `indicadorlogro` |
| Producción académica | `AcademicOutput` | `AcademicOutput` | `prodacademico` |
| Registro de no elegibles (RENOES) | `IneligibleRegistry` | `IneligibleRegistry` | `ren_proceso` |
| Carta fianza | `BankGuarantee` | `BankGuarantee` | `cartapagare` |
| Pagaré | `PromissoryNote` | `PromissoryNote` | `cartapagare` |
| Devolución | `Refund` | `Refund` | `proyecto_dev` |

### 1.5 M04 a M07 · Conciliación, planeamiento, gasto y SIAF

| Término de Negocio (Español) | Término Técnico (Inglés) | Ejemplos en Código / OpenAPI / BD | SmartSIG |
| :--------------------------- | :----------------------- | :-------------------------------- | :------- |
| Conciliación | `Reconciliation` | `Reconciliation` | `conciliacion` |
| Rebaja | `BalanceReduction` | `BalanceReduction` | `conciliacion` |
| Acta de conciliación | `ReconciliationMinutes` | `ReconciliationMinutes` | `conciliacion_acta` |
| Saldo por rendir | `OutstandingBalance` | `outstandingBalance` | `ReporteConciliacionSaldoHelper` |
| Rendición de saldos | `BalanceSettlement` | `BalanceSettlement` | `rendicion_saldo_hito` |
| Ajuste por diferencia de cambio | `ExchangeRateAdjustment` | `ExchangeRateAdjustment` | `proyecto_ajuste_diferencia_cambio` |
| Plan institucional (POI) | `InstitutionalPlan` | `InstitutionalPlan` | `plan*` |
| Plan operativo anual (POA) | `AnnualOperationalPlan` | `AnnualOperationalPlan` | `bytsscom_bytpoa.plan` |
| Ítem del plan operativo (nodo del árbol mixto: los de origen `MANUAL` se registran a mano; los de origen `SIAF` se eligen entre las metas sincronizadas, guardan su código y no se editan a mano) | `PlanItem` | `PlanItem`, `parentPlanItemId`, `source` | `plan_item` (`id_planitemsup`) |
| Tipo de ítem del plan (nivel fijo del árbol; cada tipo tiene un origen y un padre permitido) | `PlanItemType` | `planItemType` | `plan_item_tipo` (`FOLDER`, `OBJEST`, `ACC-EST`, `PPR-PROD`, `PPR-ACT`, `TAREA`; configurable por plan en SmartSIG) |
| Origen del ítem del plan | `PlanItemSource` (`MANUAL`, `SIAF`) | `source` | — |
| Programa presupuestal (PPR; no se registra a mano: se toma de la meta de SIAF Web) | `BudgetProgram` | `budgetProgramId`, `budgetProgramCode` | raíz `PPR` de `plan_item`, `id_estructura_funcional`; en SIAF, `programaPpto` de la meta |
| Objetivo estratégico institucional (OEI) | `StrategicObjective` | `strategicObjectiveId` | `plan_item` tipo `OBJEST` (ej. OEI.03) |
| Acción estratégica institucional (AEI) | `StrategicAction` | `strategicActionId` | `plan_item` tipo `ACC-EST` (ej. AEI.03.05) |
| Producto presupuestal (no se registra a mano: se toma de la meta de SIAF Web) | `BudgetProduct` | `budgetProductId`, `productCode` | `plan_item` tipo `PPR-PROD` (ej. 3000729); en SIAF, `actProy` de la meta |
| Actividad presupuestal (se repite por meta y año; no se registra a mano: se toma de la meta que devuelve SIAF Web al consumir `/interface/metas-lista`) | `BudgetActivity` | `budgetActivityId`, `activityCode` | `plan_item` tipo `PPR-ACT` (ej. 5005284); en SIAF, `componente` de la meta |
| Tarea (por convocatoria: evaluación y selección, o pago a los ganadores) | `PlanTask` | `PlanTask`, `planTaskId` | `plan_item` tipo `TAREA` (ej. RO.PRO.SB.21) |
| Meta presupuestal (viene de SIAF Web, no se registra a mano; clave año + secuencia funcional, con su cadena función, programa, subprograma, actividad/proyecto, componente y finalidad) | `BudgetTarget` | `BudgetTarget`, `budgetTargetId`, `functionalSequence` | `bytsscom_bytsiaf.meta` (`ano_eje`, `sec_func`, ej. 0030); vínculo propio en `bytcore.meta_institucional_siaf` y `tarea_meta` |
| Clasificador de gasto (catálogo por año aprobado por el MEF, guardado en el esquema de M05 con clave año + código presupuestal; SIAF Web usa además un `idClasificador` interno de 7 caracteres que la ACL de M07 traduce) | `ExpenditureClassifier` | `ExpenditureClassifier`, `fiscalYear`, `classifierCode` (ej. 2.3.2.9.1.1, 2.5.3.1.1.99), `siafClassifierId`, `level` (1 genérica a 5 detalle específica, como el MEF), `expenseCategory` (5 corriente, 6 capital), `active` | `bytsscom_bytcore.clasificador` (`cod_clasif`, `codigo_siaf`, `id_nivel`, `activo_clasif`; sin año: una fila sirve a todos los años y su `codigo_siaf` se sobrescribe; 876 filas en 5 niveles, solo la específica nivel 2 lleva `codigo_siaf`; `cod_clasif` en un formato antiguo con espacios (ej. `23 2 9 1 1` = 2.3.2.9.1.1, `25 3 1 199` = 2.5.3.1.1.99, `22 2 39999` = 2.2.2.3.99.99) o a medio convertir (`2.3. 2  4. 2  1`); SMR usa siempre el formato vigente con puntos. La conversión (primer token = dos segmentos; luego un dígito y pares de dígitos; el número de segmentos debe igualar el nivel) da 872 códigos sin repetidos y descarta 3 filas sin código) |
| Programación de gasto (tarea + meta + fuente + clasificador, con monto por mes del año) | `BudgetAllocation` | `BudgetAllocation`, `monthlyAmounts` | `plan_prog_gasto`, `plan_prog_gasto_anio` (`meta_finan_01` a `_12`) |
| Reprogramación (mueve montos entre meses de una programación) | `BudgetReprogramming` | `BudgetReprogramming` | `plan_item_bm_prog_mov` (solo POI BM; para RO por confirmar) |
| Nota modificatoria (anula monto en una tarea, meta y clasificador y lo habilita en otra; al aprobarse cambia el PIM) | `BudgetModificationNote` | `BudgetModificationNote`, `cancelledAmount`, `enabledAmount` | `notamodif`, `notamodif_meta` |
| Presupuesto institucional de apertura / modificado (PIA / PIM) | `OpeningBudget` / `ModifiedBudget` | `openingBudget`, `modifiedBudget` | `vw_pim`, `plan_item_bm_piapim` |
| Certificado de crédito presupuestario (CCP) | `BudgetCertification` | `BudgetCertification` | `certificacion` con `tipo_cert = 'DP'` |
| Compromiso anual (CA) | `AnnualCommitment` | `AnnualCommitment` | `certificacion` con `tipo_cert = 'CA'` |
| Compromiso mensual (CM) | `MonthlyCommitment` | `MonthlyCommitment` | `registro_fase` con `fase_reg = 'C'` |
| Devengado | `Accrual` | `Accrual` | `registro_fase` con `fase_reg = 'D'` |
| Giro | `Payment` | `Payment` | `registro_fase` con `fase_reg = 'G'` |
| Operación (ampliación, rebaja, anulación) | `Operation` (`INCREASE`, `DECREASE`, `CANCELLATION`) | `OperationType` | `*_sec.tipo_oper` (`M`, `R`, `A`) |
| SOE (Banco Mundial; M04 si se decide desarrollar el endeudamiento externo, pendiente en `adr-resumen.md`) | `StatementOfExpenditure` | `StatementOfExpenditure` | `ee/soe` |
| Expediente SIAF | `SiafRecord` | `SiafRecord` | `expediente*` |

### 1.6 M11 · `document-management`

Documentos, versiones, almacenamiento en S3 y firma digital salieron de M01 a esta API (ADR-028); esquema `ssg_documents`.

| Término de Negocio (Español) | Término Técnico (Inglés) | Ejemplos en Código / OpenAPI / BD | SmartSIG |
| :--------------------------- | :----------------------- | :-------------------------------- | :------- |
| Documento (un archivo con sus versiones; no una carpeta: los documentos de un agregado son los de su dueño, ADR-028 §3.5) | `Document` | `Document`, `DocumentId`, `/v1/documents`, `legacyFolderId` | cada `file_version` sin `id_file_prev`; la carpeta que los agrupa es `file_header` (en SMR la reemplaza el dueño) |
| Versión de documento | `DocumentVersion` | `DocumentVersion`, `documentVersionId` | `file_version` encadenado por `id_file_prev`/`id_file_next` (solo 16 casos, por la firma) |
| Tipo de documento (fija tamaño máximo y tipos de contenido permitidos) | `DocumentType` | `DocumentType`, `documentTypeId` | `file_type` |
| Estado de la versión del documento | `DocumentVersionStatus` (`PENDING_UPLOAD`, `SCANNING`, `AVAILABLE`, `REJECTED`, `DELETED`) | `status` | — |
| Dueño del documento (API, agregado e id de negocio al que pertenece; esa API decide quién lo ve, ADR-025) | `DocumentOwner` | `ownerApi`, `ownerType`, `ownerId`, `/v1/document-access-decisions` | `file_header` (carpeta) sin dueño explícito (`id_fileheader` en las tablas de cada módulo) |
| Enlace de documento (muestra una versión de un documento en otro agregado sin copiarla ni cambiar su dueño; es una foto de esa versión; el acceso por el enlace lo decide la API destino y crearlo requiere el permiso `LINK` de la dueña; ADR-028 §3.5) | `DocumentLink` | `DocumentLink`, `documentLinkId`, `targetApi`, `targetType`, `targetId`, `document_links`, `/v1/document-links/{documentLinkId}/download-url` | `file_link` (`id_fileheader` destino, `id_file`, `id_filetype` para mostrarlo con otro tipo) |
| Visibilidad del documento | `DocumentVisibility` (`PRIVATE`, `PUBLIC`) | `visibility`, `/v1/public-documents` | `file_version.is_public` (`S`/`N`) |
| Solicitud de firma digital | `SignatureRequest` | `SignatureRequest`, `SignatureRequestStatus`, `/v1/signature-requests`, `document.signed.v1` (ADR-018) | Sin equivalente (solo título « [F]» en `file_version`) |

## 2. Reglas del Glosario

- **Estados como `enum` en inglés:** cada estado es un `enum` `<Aggregate>Status` con valores en inglés. El código heredado de SmartSIG (letras o números) solo aparece en la migración de datos y nunca en la API, los eventos ni el dominio. Las mismas letras significan cosas distintas según la tabla heredada (`E` es «enviado» en `postulante` y «propuesto» en `conv_panel_evaluador`), así que la equivalencia se define por agregado:
  - `ContestStatus`: `DRAFT` (0), `INQUIRY` (2), `OPEN` (4), `SUBMISSION_CLOSED` (5), `UNDER_EVALUATION` (6), `CLOSED` (8).
  - `SubmissionStatus`: `DRAFT` (`R`), `SUBMITTED` (`E`), `CANCELLED` (`X`), `IN_NEGOTIATION` (`V`), `NEGOTIATED` (`N`), `ELIGIBLE` (`APTO`), `INELIGIBLE` (`NOAPTO`).
  - `EvaluationStatus`: `ASSIGNED` (`P`), `IN_PROGRESS` (`C`), `SUBMITTED` (`E`, y también `L` al migrar), `OBSERVED` (`O`), `REASSIGNED` (`R`; el evaluador declaró conflicto de interés o el especialista lo reasignó a mano antes de que envíe, porque no evaluó en el plazo o se retiró; guarda su `ReassignmentReason`; no cuenta y se asigna otro evaluador; no se puede reasignar una evaluación ya enviada). La exclusión por control de calidad no es un estado: la evaluación sigue `SUBMITTED` y se marca con `EvaluationQualityControl`, porque se paga aunque no cuente para la nota. SmartSIG trata `E` y `L` (observación levantada) como enviados válidos y consulta ambos en cada cálculo; SMR deja un solo estado válido (`SUBMITTED`) y guarda el levantamiento en `EvaluationObservation`. `A` (conforme, casi todo de 2019) se migra como `SUBMITTED`.
  - `BudgetModificationNoteStatus`: `DRAFT` (`R`), `SUBMITTED` (`E`), `REJECTED` (`X`), `APPROVED` (`A`, modifica el PIM).
- **Árbol mixto del plan operativo (M05):** `PlanItemType` es un `enum` fijo (no configurable por plan como en SmartSIG; los nodos `FOLDER` de SmartSIG se descartan en la migración) que define el origen y el padre de cada nivel:

  | `PlanItemType` | Origen | Padre | Código |
  | :-- | :-- | :-- | :-- |
  | `BUDGET_PROGRAM` | `SIAF` (`programaPpto`) | — (raíz) | `budgetProgramCode` |
  | `STRATEGIC_OBJECTIVE` | `MANUAL` | `BUDGET_PROGRAM` | ej. OEI.03 |
  | `STRATEGIC_ACTION` | `MANUAL` | `STRATEGIC_OBJECTIVE` | ej. AEI.03.05 |
  | `BUDGET_PRODUCT` | `SIAF` (`actProy`) | `STRATEGIC_ACTION` | `productCode` |
  | `BUDGET_ACTIVITY` | `SIAF` (`componente`, por meta y año) | `BUDGET_PRODUCT` | `activityCode` + `budgetTargetId` |
  | `TASK` | `MANUAL` | `BUDGET_ACTIVITY` | ej. RO.PRO.SB.21 |

  Reglas: un nodo `SIAF` solo se crea eligiendo una meta activa de la copia sincronizada, guarda su código y copia su nombre (no se edita a mano); la cadena de SIAF de la meta debe coincidir con la de sus ancestros (el producto bajo un programa presupuestal distinto se rechaza con `422`); si la sincronización desactiva la meta, sus nodos `SIAF` pasan a inactivos sin borrarse y la tarea con programación de gasto se conserva y se advierte; los nodos `MANUAL` no llevan código de SIAF.
- **Fuera del alcance de SMR:** los pedidos y requerimientos de compra, las adquisiciones, los viáticos y encargos y la caja chica de SmartSIG. No se crean términos ni agregados para ellos. El único requerimiento que maneja SMR es la solicitud de desembolso (`DisbursementRequest`), que nace de las cuotas del cronograma de desembolsos del proyecto.
- **Siglas de negocio con nombre completo:** en el código se usa el término inglés completo (`OperationalPlan`, no `Pop`; `BudgetCertification`, no `Ccp`). La sigla en español aparece solo en `summary`/`description` de OpenAPI, Javadoc y mensajes de error.
- **Nombres propios de sistemas externos** se mantienen como nombre propio en `PascalCase`: `Siaf`, `Reniec`, `Sunat`, `Sunarp`, `Renacyt`, `Dina`, `Turnitin`, `FirmaPeru`, `PeruCris`, `Scopus`, `Orcid`, `WebOfScience`, `Siga` (solo para la lectura del catálogo de clasificadores).

## 3. Regla de Mantenimiento del Glosario

- Antes de nombrar un nuevo agregado, endpoint o tabla, verifica si el término ya existe en esta tabla.
- **Los nombres de la base los decide el DBA:** el backend propone el nombre en `/solicitud-dba` y adopta el que queda en la base, aunque no sea el propuesto (por ejemplo, el singular `user_role` en vez de `user_roles`). En la columna de ejemplos va el nombre real de la base; el nombre del dominio no cambia y se traduce en el `<resultMap>`.
- Si introduces un nuevo concepto de negocio en el dominio, búscalo primero en la documentación de SmartSIG y agrégalo aquí, en la sección de su módulo, para mantener la consistencia en todo el código y con el equipo de DBA.
