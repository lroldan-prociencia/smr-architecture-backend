#!/usr/bin/env bash
# Emite un JWT firmado (RS256) para probar la API en local con el perfil local-jwt (ADR-029 §3.4).
# La primera vez genera el par de llaves en backend/backend-config/local-jwt/ (fuera del repositorio).
#
# Uso (desde service-template/):
#   tools/local-jwt/generate-local-token.sh                                   # usuario con rol smr-catalog-manager
#   tools/local-jwt/generate-local-token.sh user "smr-evaluator"             # usuario con otros roles
#   tools/local-jwt/generate-local-token.sh application                       # aplicación con scopes de lectura y escritura
#   tools/local-jwt/generate-local-token.sh application "smr-service-template/catalog-items:read"
#
# user: forma del token de M01 (iss de usuarios, aud de una sola API, roles, sid, token_use=access, client_id).
# application: forma del token client_credentials de Cognito (iss de aplicaciones, sub = client_id, scope,
#   token_use=access, sin aud).
# Variables opcionales: BACKEND_CONFIG_DIR, TOKEN_TTL_SECONDS (por defecto 900),
#   USERS_ISSUER (por defecto http://localhost:9000/platform-security),
#   APPLICATIONS_ISSUER (por defecto http://localhost:9000/cognito),
#   TOKEN_AUDIENCE (por defecto smr-service-template; vacío para probar el rechazo sin aud),
#   TOKEN_SUBJECT (por defecto local-user), TOKEN_CLIENT_ID (por defecto smr-local-web para user y
#   smr-local-client para application; debe estar en allowed-client-ids del emisor),
#   TOKEN_USE (por defecto access; usa id para probar el rechazo de un ID token).
set -euo pipefail

KIND="${1:-user}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONFIG_DIR="${BACKEND_CONFIG_DIR:-$SCRIPT_DIR/../../../../backend-config}"
KEY_DIR="$CONFIG_DIR/local-jwt"
PRIVATE_KEY="$KEY_DIR/private.pem"
PUBLIC_KEY="$KEY_DIR/public.pem"
TTL="${TOKEN_TTL_SECONDS:-900}"
TOKEN_USE="${TOKEN_USE:-access}"

if [[ ! -d "$CONFIG_DIR" ]]; then
  echo "No existe la carpeta de configuración: $CONFIG_DIR (define BACKEND_CONFIG_DIR)" >&2
  exit 1
fi

if [[ ! -f "$PRIVATE_KEY" ]]; then
  mkdir -p "$KEY_DIR"
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$PRIVATE_KEY" 2>/dev/null
  openssl pkey -in "$PRIVATE_KEY" -pubout -out "$PUBLIC_KEY"
  echo "Llaves generadas en $KEY_DIR (reinicia la aplicación si ya estaba levantada)." >&2
fi

b64url() { openssl base64 -e -A | tr '+/' '-_' | tr -d '='; }
json_list() { local out; out=$(printf '"%s",' "$@"); printf '[%s]' "${out%,}"; }

NOW=$(date +%s)
EXP=$((NOW + TTL))

case "$KIND" in
  user)
    ROLES="${2:-smr-catalog-manager}"
    ISSUER="${USERS_ISSUER:-http://localhost:9000/platform-security}"
    AUDIENCE="${TOKEN_AUDIENCE-smr-service-template}"
    SUBJECT="${TOKEN_SUBJECT:-local-user}"
    CLIENT_ID="${TOKEN_CLIENT_ID:-smr-local-web}"
    SESSION_ID="$(openssl rand -hex 16)"
    # shellcheck disable=SC2086
    ROLES_JSON=$(json_list $ROLES)
    AUD_CLAIM=""
    if [[ -n "$AUDIENCE" ]]; then
      AUD_CLAIM=$(printf ',"aud":"%s"' "$AUDIENCE")
    fi
    PAYLOAD_JSON=$(printf '{"iss":"%s","sub":"%s"%s,"token_use":"%s","client_id":"%s","roles":%s,"sid":"%s","iat":%d,"exp":%d}' \
      "$ISSUER" "$SUBJECT" "$AUD_CLAIM" "$TOKEN_USE" "$CLIENT_ID" "$ROLES_JSON" "$SESSION_ID" "$NOW" "$EXP")
    ;;
  application)
    SCOPES="${2:-smr-service-template/catalog-items:read smr-service-template/catalog-items:write}"
    ISSUER="${APPLICATIONS_ISSUER:-http://localhost:9000/cognito}"
    CLIENT_ID="${TOKEN_CLIENT_ID:-smr-local-client}"
    PAYLOAD_JSON=$(printf '{"iss":"%s","sub":"%s","token_use":"%s","client_id":"%s","scope":"%s","iat":%d,"exp":%d}' \
      "$ISSUER" "$CLIENT_ID" "$TOKEN_USE" "$CLIENT_ID" "$SCOPES" "$NOW" "$EXP")
    ;;
  *)
    echo "Tipo de token desconocido: $KIND (usa user o application)" >&2
    exit 1
    ;;
esac

HEADER=$(printf '{"alg":"RS256","typ":"JWT"}' | b64url)
PAYLOAD=$(printf '%s' "$PAYLOAD_JSON" | b64url)
SIGNATURE=$(printf '%s.%s' "$HEADER" "$PAYLOAD" | openssl dgst -sha256 -sign "$PRIVATE_KEY" | b64url)

printf '%s.%s.%s\n' "$HEADER" "$PAYLOAD" "$SIGNATURE"
