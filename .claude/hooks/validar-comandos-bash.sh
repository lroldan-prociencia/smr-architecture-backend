#!/usr/bin/env bash
# PreToolUse (Bash): bloquea DDL, migraciones, acceso remoto, despliegues y operaciones destructivas.
set -euo pipefail

INPUT=$(cat)
CMD=$(echo "$INPUT" | jq -r '.tool_input.command // empty')

# Si no hay comando, permitir
if [[ -z "$CMD" ]]; then
  exit 0
fi

# Inicio de un comando: principio de línea o tras ; & | o salto de línea
START='(^|[;&|]\s*|\n\s*)'

block() {
  echo "Bloqueado por hook: $1" >&2
  exit 2
}

# 1. Gobierno de BD (rol exclusivo del DBA).
#    Solo se analiza el DDL cuando el comando EJECUTA SQL (cliente de BD). Así no se bloquean
#    búsquedas de auditoría (grep "DROP"), mensajes de commit ni términos de negocio como "Grant".
SQL_CLIENT='(psql|pgcli|sqlplus|sqlcmd|mysql|mariadb|sqlite3|duckdb)'
DDL='\b(CREATE|ALTER|DROP|TRUNCATE|GRANT|REVOKE|COMMENT\s+ON|REINDEX|VACUUM)\b'

if echo "$CMD" | grep -qiE "${START}(\S*/)?(flyway|liquibase)\b|${START}(\S*/)?(mvnw?|gradlew?)(\.cmd)?\b[^;&|]*\b(flyway|liquibase):[a-z]"; then
  block "Flyway/Liquibase no están permitidos en Backend; el esquema lo administra el DBA (/solicitud-dba)."
fi

if echo "$CMD" | grep -qiE "${START}(\S*/)?${SQL_CLIENT}\b" && echo "$CMD" | grep -qiE "$DDL"; then
  block "el Backend no tiene permisos DDL (CREATE/ALTER/DROP/TRUNCATE/GRANT/REVOKE). Genera la especificación con /solicitud-dba."
fi

if echo "$CMD" | grep -qiE "${START}(\S*/)?${SQL_CLIENT}\b.*\s-f\s"; then
  block "no se permite ejecutar scripts SQL desde archivo; los cambios estructurales los aplica el DBA."
fi

# Crear scripts .sql (redirección, tee, cp/mv) contradice la regla "cero DDL en el repositorio"
if echo "$CMD" | grep -qiE '(>>?|\btee(\s+-a)?)\s*\S+\.sql\b|\b(cp|mv)\s+.*\S+\.sql\s*$'; then
  block "no se permite crear archivos .sql en el repositorio; usa /solicitud-dba para entregar la especificación al DBA."
fi

# 2. Acceso o transferencia remota
if echo "$CMD" | grep -qiE "${START}(sudo|ssh|scp|sftp|rsync)\b"; then
  block "comando de acceso o transferencia remota (ssh/scp/sftp/rsync/sudo) no permitido."
fi

# 3. Publicación o despliegue de artefactos
if echo "$CMD" | grep -qiE "${START}(npm\s+publish|(\S*/)?mvnw?(\.cmd)?\b.*\bdeploy\b)"; then
  block "publicación o despliegue de paquetes (npm publish / mvn deploy) no permitido."
fi

# 4. git push forzado en cualquiera de sus variantes (--force, --force-with-lease, -f, +refspec)
if echo "$CMD" | grep -qiE '\bgit\s+push\b.*(\s--force(-with-lease|-if-includes)?\b|\s-[a-zA-Z]*f\b|\s\+\S+)'; then
  block "git push forzado no permitido."
fi

# 5. Borrado recursivo forzado (rm -rf / rm -fr / rm -r -f)
if echo "$CMD" | grep -qiE "${START}rm\s+(.*\s)?(-[a-zA-Z]*r[a-zA-Z]*f|-[a-zA-Z]*f[a-zA-Z]*r|-r\s+-f|-f\s+-r|--recursive\s+--force|--force\s+--recursive)\b"; then
  block "rm -rf no permitido."
fi

exit 0
