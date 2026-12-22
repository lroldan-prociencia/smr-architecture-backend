#!/usr/bin/env bash
# PostToolUse (Edit|Write): valida mappers MyBatis y compila el módulo Maven afectado.
set -euo pipefail

INPUT=$(cat)
FILE_PATH=$(echo "$INPUT" | jq -r '.tool_input.file_path // empty')

# Si no hay ruta de archivo, salir sin hacer nada
if [[ -z "$FILE_PATH" ]]; then
  exit 0
fi

# Normaliza separadores de Windows (d:\x\y -> d:/x/y)
FILE_PATH="${FILE_PATH//\\//}"

TMP_DIR="${TMPDIR:-${TEMP:-/tmp}}"

is_mapper_xml() { [[ "$1" == */mapper/*.xml ]]; }

# 1. Si se editó o creó un Mapper XML de MyBatis, validar que el XML esté bien formado
if is_mapper_xml "$FILE_PATH" && command -v xmllint >/dev/null 2>&1 && [[ -f "$FILE_PATH" ]]; then
  if ! xmllint --noout "$FILE_PATH" 2>"$TMP_DIR/claude_xml_err.log"; then
    echo "Error de sintaxis XML en el mapper de MyBatis ($FILE_PATH):" >&2
    cat "$TMP_DIR/claude_xml_err.log" >&2
    exit 2
  fi
fi

# 2. Solo se compila ante cambios en Java, pom.xml o mappers XML
if [[ "$FILE_PATH" != *.java && "$FILE_PATH" != */pom.xml ]] && ! is_mapper_xml "$FILE_PATH"; then
  exit 0
fi

# 3. Localiza el módulo (pom.xml más cercano) y el pom padre del microservicio (pom.xml con <modules>)
dir=$(dirname "$FILE_PATH")
MODULE_DIR=""
ROOT_DIR=""
while [[ -n "$dir" && "$dir" != "/" && "$dir" != "." && ! "$dir" =~ ^[A-Za-z]:/?$ ]]; do
  if [[ -f "$dir/pom.xml" ]]; then
    [[ -z "$MODULE_DIR" ]] && MODULE_DIR="$dir"
    if grep -q '<modules>' "$dir/pom.xml"; then
      ROOT_DIR="$dir"
      break
    fi
  fi
  dir=$(dirname "$dir")
done

# Archivo fuera de un proyecto Maven: nada que compilar
if [[ -z "$MODULE_DIR" ]]; then
  exit 0
fi
[[ -z "$ROOT_DIR" ]] && ROOT_DIR="$MODULE_DIR"

if [[ -x "$ROOT_DIR/mvnw" ]]; then
  MVN_CMD="$ROOT_DIR/mvnw"
elif [[ -n "${MAVEN_HOME:-}" && -x "$MAVEN_HOME/bin/mvn" ]]; then
  MVN_CMD="$MAVEN_HOME/bin/mvn"
else
  MVN_CMD="mvn"
fi

MVN_ARGS=(-q -o -f "$ROOT_DIR/pom.xml")
if [[ "$MODULE_DIR" != "$ROOT_DIR" ]]; then
  MVN_ARGS+=(-pl "$(basename "$MODULE_DIR")" -am)
fi

if ! "$MVN_CMD" "${MVN_ARGS[@]}" test-compile >"$TMP_DIR/claude_mvn_err.log" 2>&1; then
  echo "Error de compilación tras modificar $FILE_PATH (módulo $(basename "$MODULE_DIR")):" >&2
  grep -E '^\[ERROR\]' "$TMP_DIR/claude_mvn_err.log" | head -n 30 >&2 || tail -n 30 "$TMP_DIR/claude_mvn_err.log" >&2
  exit 2
fi

exit 0
