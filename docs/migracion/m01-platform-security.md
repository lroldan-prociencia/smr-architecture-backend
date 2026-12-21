# M01 `platform-security`: especificación de migración

- **Estado:** Borrador
- **Destino:** esquema `ssg_security` (ADR-017), con sus módulos internos `access`, `person`, `catalog` y `notification` (`document` pasó a M11, ADR-028).
- **Origen:** principalmente `bytsscom_bytcore`; algunas tablas de `bytsscom_bytsig`, `bytsscom_fondos` y `bytsscom_perucris`.
- **Filas:** conteos de la copia local de SmartSIG, diciembre de 2026.
- **Orden:** M01 es la primera ola que se migra (ADR-020 §3.3). Las demás APIs traducen `id_persona`, `id_user_auth` e `id_area` con los `legacy_id` de esta migración, e `id_fileheader` con los de M11.

Las tablas de `bytsscom_bytcore` que pertenecen a otros módulos se listan en §7, para que ninguna quede sin decisión.

## 1. `person`: personas e instituciones

`persona` mezcla personas naturales (`tipo_per = 'N'`) y jurídicas (`'J'`). Se separan:

| Origen | Filas | Decisión | Destino |
| :-- | --: | :-- | :-- |
| `persona` con `tipo_per = 'N'` | 35 031 | Transformar | `Person` |
| `persona` con `tipo_per = 'J'` | 12 759 | Transformar | `Institution` |
| `persona_contacto` | 73 293 | Transformar | Contactos de `Person` (correo, teléfonos) según `id_tipo_contacto` |
| `persona_otro_docu` | 346 | Transformar | Otros documentos de identidad de `Person` |
| `persona_cta_bco` | 4 347 | Transformar | Datos bancarios (`BankAccountDetails`) de `Person` o `Institution` (ver «Reglas de los datos bancarios») |
| `persona_xrole` | 13 024 | Descartar | Marca qué «es» la persona (`USUARIO`, `EVALUADOR`, `COORDINADOR`, `SUBVENCIONADO`, `PROVEEDOR`, `PANELISTA`, `MONITOR`, `TRABAJADOR`). En SMR eso lo dicen los roles (§2) y los datos de cada módulo |
| `persona_integrante` | 135 | Por revisar | Contacto de una institución (cargo y correo) |
| `persona_estudio`, `persona_cargo`, `persona_familia`, `employee` | 125, 6, 38, 1 857 | Archivar | Datos de recursos humanos del personal de PROCIENCIA: remuneración, AFP, salud, alergias, grupo sanguíneo y familiares. Están fuera del alcance y son datos sensibles: no se migran, ni siquiera para consulta. De `employee` solo se toma el área y la condición de activo del personal que tiene usuario (§2) |
| `persona_cta_bco_bk`, `persosna_bk`, `persona_tmp`, `persona_general_tmp` | 415, 14 223, 852, 3 783 | Descartar | Respaldos y tablas temporales |
| `persona_skill`, `persona_role`, `persona_discapacidad`, `skill` | pocas o vacías | Descartar | Sin uso de negocio en el alcance |

### Reglas de `Person`

- **Referencias desde otras tablas:** el `id_persona` se guarda en 211 columnas de todos los esquemas, con nombres distintos y casi siempre sin llave foránea. El inventario y las reglas de traducción están en [referencias-persona.md](referencias-persona.md).
- **Duplicados:** las personas con `id_padre_persona` (483 naturales y 224 jurídicas, todas inactivas) son duplicados fusionados en su persona padre. No se migran como personas: sus referencias en otras tablas se traducen al `legacy_id` del padre.
- **Campos:**

  | Origen | Destino | Regla |
  | :-- | :-- | :-- |
  | `id_persona` | `legacy_id` | — |
  | `tipo_doc_per`, `nro_doc_per` | `documentType`, `documentNumber` | Tipo de documento por catálogo (`CatalogType`); el número se normaliza (sin espacios) |
  | `ape_pat_per`, `ape_mat_per`, `nomb_per` | `paternalSurname`, `maternalSurname`, `givenNames` | — |
  | `sex_per`, `fech_nac_per`, `id_pais_nac`, `id_ubigeo_nac` | `sex`, `birthDate`, `birthCountry`, `birthUbigeo` | Por catálogo |
  | `direc_per`, `id_ubigeo_dir`, `fg_domiciliado` | `address`, `addressUbigeo`, `domiciled` | — |
  | `nro_ruc` | `taxId` | Solo si tiene RUC propio |
  | `is_extranjero` | `foreign` | — |
  | `id_investigador`, `ti_doc_dina` | `dinaResearcherId` | — |
  | `cod_orcid`, `id_perfil_scopus` | `orcid`, `scopusAuthorId` | Se descartan los valores vacíos de SmartSIG (`https://orcid.org/0`, `authorId=0`) |
  | `fl_regina`, `flg_renacyt`, `fech_upd_renacyt` | `renacytQualified`, `renacytCheckedAt` | — |
  | `estado` | `status` | `1` → `ACTIVE`, `0` → `INACTIVE` |
  | `aud_fech_crea` | `createdAt` | — |
  | `full_name_per`, `fts_persona`, `link_orcid` | — | Se descartan: son derivados |
  | `est_civil_per`, `id_regimen`, `siaf_sec_ejec`, `siga_proveedor`, `fl_upd_bl`, `fech_upd_bl`, `fl_use_ws_sunat`, `fl_ins`, `type_reg`, `ids_persona_hijos`, `nombre_spa`, `nombre_eng`, `id_fileheader` | — | Por revisar uno por uno al pedir las tablas al DBA; en principio se descartan |

### Reglas de `Institution`

- Se toman de `persona` con `tipo_per = 'J'`: `nomb_razon_per` → `legalName`, `sigla_per` → `acronym`, `nro_doc_per` o `nro_ruc` → `taxId`, `id_tipoentidad` → `institutionType` (catálogo `TIPO_ENTIDAD`), `id_ubigeo_dir` → `ubigeo`.
- `org` (161, entidades públicas con su tipo: universidades nacionales, gobiernos regionales y locales, ministerios) y `org_tipo` (27): **por revisar** si son las mismas instituciones que `persona` jurídica o un catálogo aparte. No tienen RUC, así que no pueden unirse automáticamente.
- `bytsscom_fondos.institucion` (2): instituciones del portal de concursos. Se unen con las de `persona` por nombre, con revisión manual.

### Reglas de los datos bancarios

Las cuentas siguen siendo de la persona o la institución, como en `persona_cta_bco`, pero su dueño en SMR es `person` de M01 y no M02: son datos personales (ADR-017), y no solo las usan los evaluadores. De las 3 772 personas con cuenta, 1 987 son evaluadores y 174 son instituciones. Hoy las escriben directo `core.api`, `sig.api` y `convocatoria.api`; en SMR solo M01 las escribe, por su API, y los demás módulos las consultan.

- **Varias cuentas por titular**, cada una con su estado y su moneda. `id_corr` sirve solo para el `legacy_id` (`id_persona` + `id_corr`).
- **Campos:**

  | Origen | Destino | Regla |
  | :-- | :-- | :-- |
  | `id_persona`, `id_corr` | titular (`Person` o `Institution`), `legacy_id` | Si el titular es un duplicado (`id_padre_persona`), la cuenta pasa a su persona padre (85 cuentas) |
  | `id_banco`, `id_pais`, `ciudad_bco`, `direc_bco`, `num_suc_bco`, `plaza_bco` | `bank`, `country`, `bankCity`, `bankAddress`, `branchNumber`, `bankLocation` | Banco por catálogo |
  | `id_moneda` | `currency` | Código ISO 4217 |
  | `nro_cta`, `nro_cci` | `accountNumber`, `interbankCode` (CCI) | Se normalizan (sin espacios ni guiones) |
  | `codigo_swift`, `iban_bco`, `aba_bco`, `bsb_bco`, `clave_bco`, `nro_cbu`, `tran_num_bco` | `swiftCode`, `iban`, `abaRoutingNumber`, `bsbCode`, `clabe`, `cbu`, `transitNumber` | Campos por país; se guardan solo los que vienen con valor |
  | `tiene_banin`, `banin_id_ban`, `banin_ciudad`, `banin_direc_bco`, `banin_aba`, `banin_swift`, `banin_swift_acred` | `intermediaryBank` (banco, ciudad, dirección, ABA, SWIFT y SWIFT de la cuenta acreditada) | Solo si `tiene_banin` lo indica |
  | `est_cta_bco` | `status` | `1` → `ACTIVE`, otro → `INACTIVE` |

- **Filas que no se migran:** las 1 149 sin banco ni número de cuenta, CCI o IBAN, que no permiten pagar. Las 22 que tienen banco pero no número van a la lista de observados del informe de conciliación, y PROCIENCIA decide si se descartan.
- **Repetidas:** las cuentas con el mismo número normalizado en el mismo titular (31 casos) se unen en una; si una está activa, queda activa.
- **Instituciones con muchas cuentas:** una tiene 139 y otras cinco más de 20. Se migran todas; la conciliación las lista para que PROCIENCIA confirme si siguen vigentes.
- **Cuentas declaradas en la postulación** (`persona_postulante`: `id_entidad_bancaria`, `nro_cta_bancaria`, `codigo_cci`): si el titular no tiene esa cuenta, se agrega a sus cuentas; si ya la tiene, no se duplica.
- **Copia congelada:** `conv_evaluador_pago_cta_bco` no viene a M01. Es la cuenta validada de cada pago y se migra con el pago a evaluadores (especificación de M02), para que un cambio posterior de la cuenta no altere un pago ya validado. Los desembolsos de M03 y M06 siguen la misma regla.
- **En SMR** (no es migración, se registra para el diseño de M01): la API devuelve el número enmascarado (por ejemplo, últimos 4 dígitos) salvo a quien tenga el permiso de pagos, y cada cambio de cuenta queda registrado con quién y cuándo, porque un cambio de cuenta es un riesgo de fraude. La auditoría la define ADR-024: `BankAccountDetails` es agregado auditado y el número queda enmascarado en `audit_records`.

### Datos personales que llegan de otros módulos

Las copias de datos personales en tablas de otros módulos no se migran a esos módulos (ADR-020 §3.4). Si la persona no existe en `persona`, se crea en M01 con esos datos:

- `bytsscom_bytsig.persona_postulante` (10 989): datos declarados en la postulación (documento, nombres, nacimiento, correo, teléfono, cuenta bancaria). Su especificación va en la de M02; la cuenta bancaria se une a las cuentas del titular (ver «Reglas de los datos bancarios»).
- `postulante_evaluador.numerodocumento` y `domicilio`, y `panelista.numero_documento` y `domicilio`: se descartan; salen de `Person`.

## 2. `access`: usuarios, roles y unidades orgánicas

| Origen | Filas | Decisión | Destino |
| :-- | --: | :-- | :-- |
| `user_auth` | 26 819 | Transformar | `User`, enlazado a `Person`; **solo los usuarios activos** (ADR-029 §3.6, ver «Reglas de `User`») |
| `user_auth_alias` | 816 | Por revisar | Usuario que actúa en nombre de otra persona |
| `role` | 234 | Descartar | Los roles de SMR parten de los 10 del estudio PUCP y se guardan en `Role` de M01 (ADR-029 §3.1 n.º 8); no hay tabla de equivalencias |
| `user_role` | 67 259 | Descartar | Los roles de los usuarios migrados se asignan al corte según lo que hacen en SMR (responsable técnico, evaluador, panelista, personal), con la lista de PROCIENCIA (ADR-029 §3.6); `user_roles` de M01 es la fuente de verdad |
| `area` | 49 | Transformar | `OrganizationalUnit` (jerarquía por `id_parent_area`, responsable `id_user_boss`) |
| `org_position` | 90 | Por revisar | Cargos de la estructura orgánica |
| `application`, `application_config` | 4, 31 | Descartar | SMR es una sola aplicación. `application_config` puede tener credenciales: no se copia; la configuración va en `backend-config` |
| `menu`, `menu_role` | 347, 547 | Descartar | Son de tres aplicaciones históricas (SIG, SMARTSIG, PGSIGG-FONDECYT). SMR es una sola aplicación y su menú (`MenuItem` por rol) se arma de nuevo con las pantallas de SMR (ADR-029 §3.1 n.º 5 y 7) |
| `user_menu`, `*_backup` | 446 450, … | Descartar | Menú asignado directo al usuario: se elimina, el acceso sale solo de los roles (ADR-029 §3.1 n.º 6) |
| `app_role*`, `app_permission`, `seg_authorization`, `seg_userxauthorization`, `process_auth` | 0 a 2 | Descartar | Prácticamente vacías; en SMR no hay permisos por acción en la primera versión: se autoriza por rol (ADR-029 §3.1 n.º 4) |
| `user_auth_passhis`, `user_recovery`, `user_log_recovery`, `user_sesion`, `user_dispositivo_seguro`, `user_favs`, `authlog`, `authenticationtype`, `autheventtype`, `autheventsubtype`, `authoption` | — | Descartar | Contraseñas anteriores, recuperación, sesiones, equipos confiables y registros de acceso. M01 los vuelve a manejar (ADR-029 §3.3, §3.5 y §3.7), pero no se migran: el usuario valida el código de nuevo en su primer ingreso |
| `user_auth_siafweb` | 3 | Descartar | Desarrollo de prueba que quedó en la base: guardaba usuario y contraseña de SIAF Web. No se lee ni se migra (ADR-019) |
| `bytsscom_bytsig.usuario` | 154 | Descartar | Tabla antigua de usuarios con contraseña |

### Reglas de `User`

- **Qué usuarios se migran:** solo los activos: responsables técnicos de proyectos vigentes, evaluadores, panelistas y personal de PROCIENCIA (ADR-029 §3.1 n.º 10). Las cifras de `user_auth` no son fiables: SmartSIG crea un usuario `DINA` por cada visita a la postulación y muchos entraron una sola vez. El criterio exacto se define con consultas a la base (§8) y se aplica al corte.
- **Contraseñas:** los usuarios y sus credenciales viven en M01, no en Cognito (ADR-029). SmartSIG guarda HMAC-SHA512 con 1 000 iteraciones y *salt* (`password` = `hash:salt`). Se decide al migrar entre (ADR-029 §3.6): a) migrar el hash con prefijo `{legacy}` y volver a calcularlo con Argon2 en el primer ingreso correcto, o b) no migrarlo y pedir una contraseña nueva por correo. No se migran preguntas secretas, códigos de verificación (`codigo_verificacion`, `codigo_verificacion_login`) ni tickets de inicio de sesión.
- Las cuentas `DINA:%` (inicio de sesión con CTI Vitae) no se migran como cuentas con contraseña: SmartSIG acepta cualquier contraseña para ellas (`BytssPasswordEncoder`, tipo 3) y esa regla nunca pasa a SMR. Su persona sí se migra.
- `locked`, `expired`, `last_logon_date`, `failed_login_attempts`: solo se usan para decidir qué usuarios se migran (§8). No se guardan en SMR.
- `email_auth` → correo de la cuenta, verificado contra `persona_contacto`.

## 3. `catalog`: catálogos

| Origen | Filas | Decisión | Destino |
| :-- | --: | :-- | :-- |
| `lista` | 3 048 | Transformar | `CatalogItem`; `entidad` → `CatalogType`. Las entidades que son listas de formularios de convocatorias van a `FormOptionList` de M02, y las de dominio de otro módulo van a ese módulo (por ejemplo `SIAF-TIPO-OPER` a M07 y `PAC-METODO-SELECCION` a M03). La clasificación por entidad (más de 100 entidades) se completa al pedir las tablas al DBA |
| `ubigeo` | 6 442 | Migrar | Catálogo de ubigeo, con su año |
| `paises_registro` (`bytsig`) y `lista` `PAIS` | 246, 203 | Unificar | Un solo catálogo de países con nombre en español e inglés y código ISO |
| `idioma` | 199 | Migrar | Catálogo de idiomas |
| `unidad_medida` | 243 | Migrar | Catálogo de unidades de medida |
| `anio`, `mes` | 19, 12 | Descartar | Se calculan |
| `bytsscom_perucris.lista_perucris`, `areas_tematicas` | 383, 13 838 | Por revisar | Vocabulario controlado de PeruCRIS; depende de qué API expone PeruCRIS (pendiente) |
| `origen`, `entidad_clasificador`, `tipo_subvencio_maestro` | 2, 30, 3 555 | Por revisar | — |

## 4. `document`: documentos (pasa a M11)

Los documentos salieron de M01 a M11 `document-management` (ADR-028). Su inventario y sus reglas están en [m11-document-management.md](m11-document-management.md). M01 sigue siendo la primera ola: M11 se migra junto con ella, porque las demás APIs traducen `id_fileheader` con el `legacy_id` de `Document`.

## 5. `notification`: notificaciones

| Origen | Filas | Decisión | Destino |
| :-- | --: | :-- | :-- |
| `message_template` | 523 | Transformar | `MessageTemplate`; los textos se revisan, porque cambian los enlaces y los nombres de las pantallas |
| `message_template_recipient`, `message_field`, `message_attachment` | 0, 160, 12 | Por revisar | Destinatarios, campos y adjuntos de las plantillas |
| `notification`, `notification_app` | 3, 3 | Descartar | Avisos en pantalla vigentes; se vuelven a crear si siguen vigentes al corte |
| `bytsig.sig_notificacion`, `sig_notificacion_lectura` | 1, 526 | Descartar | Avisos en pantalla y sus lecturas |
| `message`, `message_recipient`, `message_log`, `mails`, `message_template_backup_urls` | 30, 46, 0, 3, 11 | Descartar | Envíos ya hechos y respaldos |

## 6. Tablas técnicas que no se migran

| Origen | Motivo |
| :-- | :-- |
| Las 39 tablas `act_*` del Camunda antiguo: `act_ge_*` (2), `act_hi_*` (15), `act_id_*` (4), `act_re_*` (4) y `act_ru_*` (14), incluida `act_ru_meter_log` con 3,2 millones de filas | **Ninguna se migra ni se usa como fuente** (ADR-020): son el motor BPM antiguo, igual que el esquema `bytsscom_bpm`. Las especificaciones de los demás módulos tampoco las leen |
| `qrtz_*` (Quartz) | Los JOBs no se migran (ADR-012) |
| `configuration`, `parametro`, `correlativo`, `errors`, `help`, `query`, `calendar*`, `process_metadata_act` | Configuración, numeración y registros técnicos del legado |
| `org_location`, `org_mision`, `org_mision_etiqueta` | Vacías o sin uso de negocio |

## 7. Tablas de `bytsscom_bytcore` que van a otros módulos

| Origen | Filas | Módulo destino |
| :-- | --: | :-- |
| `clasificador`, `clasificador_nivel` | 876, 6 | M05 (`ExpenditureClassifier`; conversión de códigos en `glosario.md`) |
| `meta_institucional`, `meta_institucional_siaf` (y sus copias `_20230110`, que se descartan) | 218, 383 | M05 |
| `fuente`, `fuente_cab` | 7, 6 | M05 (`FundingSource`) |
| `tipo_cambio` | 5 528 | M04 o M06 (`ExchangeRate`); por definir al hacer su especificación |

## 8. Por definir

1. **Lista de roles de SMR:** parte de los 10 roles del estudio PUCP («07. Reglas de Negocio» §2) y se ajusta en el desarrollo; la entrega PROCIENCIA. No hay equivalencia con los 234 de SmartSIG (ADR-029 §3.1 n.º 8).
2. **Usuarios activos que se migran:** criterio exacto con consultas a la base (proyectos vigentes, evaluaciones y paneles en curso, personal con usuario) y opción a) o b) para las contraseñas (ADR-029 §3.6). Infraestructura pidió el número de usuarios activos para dimensionar M01.
3. **`org` frente a `persona` jurídica:** si son las mismas instituciones.
4. **Tablas por revisar:** `persona_integrante`, `user_auth_alias`, `org_position`, `message_field`, `message_attachment`, `origen`, `entidad_clasificador`, `tipo_subvencio_maestro` y el vocabulario de PeruCRIS.
5. **Roles, permisos y menús:** decididos en la reunión del 17/12/2026 (ADR-029, propuesto): usuarios, credenciales, segundo factor, roles y menús por rol en M01; Cognito solo para aplicaciones; sin permisos por acción ni `user_menu`; una sola aplicación; roles globales (SMR solo atiende a PROCIENCIA). La solicitud al DBA de `ssg_security` se prepara con ADR-029 §3.2, §3.3 y §3.5.

## 9. Validaciones

Además de las de ADR-020 §3.6:

- `Person` + duplicados fusionados = filas de `persona` naturales; `Institution` + duplicados fusionados = filas jurídicas.
- Cero documentos de identidad repetidos entre personas activas.
- Todo `User` tiene `Person` y al menos un rol de SMR; todo usuario de SmartSIG que cumple el criterio de activo está migrado o en la lista de excluidos con su motivo.
- Ningún campo de contraseña, pregunta secreta o código de verificación aparece en el destino.
- Cuentas bancarias: migradas + vacías descartadas + repetidas unidas = filas de `persona_cta_bco`; toda cuenta tiene titular activo o inactivo en `Person` o `Institution`; ninguna cuenta queda a nombre de un duplicado; las 22 sin número aparecen en la lista de observados.
