#!/usr/bin/env bash
# Despliega el proxy pedidos-v1 y crea las API keys.
# Uso: bash scripts/deploy-apigee.sh
set -euo pipefail

cd "$(dirname "$0")/.."
ORG=${PROJECT_ID:?Falta PROJECT_ID}
ENV=eval
DEV_EMAIL=${ALERT_EMAIL:?Falta ALERT_EMAIL}
ORDERS_URL=$(cd infra && terraform output -raw orders_url)
APIGEE_SA=$(cd infra && terraform output -raw apigee_sa)
API=https://apigee.googleapis.com/v1/organizations/$ORG
TOKEN=$(gcloud auth print-access-token)
H=(-H "Authorization: Bearer $TOKEN")

WORK=$(mktemp -d)
cp -r apigee/pedidos-v1/apiproxy "$WORK/"
sed -i "s#__ORDERS_URL__#$ORDERS_URL#g" "$WORK/apiproxy/targets/default.xml"

# Con OIDC_ISSUER, Apigee valida el JWT y el token de Cloud Run va en X-Serverless-Authorization.
if [[ -n "${OIDC_ISSUER:-}" ]]; then
  : "${OIDC_JWKS:?Falta OIDC_JWKS}" "${OIDC_AUDIENCE:?Falta OIDC_AUDIENCE}"
  sed -i -e "s#__OIDC_ISSUER__#$OIDC_ISSUER#" -e "s#__OIDC_JWKS__#$OIDC_JWKS#" -e "s#__OIDC_AUDIENCE__#$OIDC_AUDIENCE#" \
    "$WORK/apiproxy/policies/VJ-Token.xml"
  sed -i "s#<GoogleIDToken>#<HeaderName>X-Serverless-Authorization</HeaderName>\n      <GoogleIDToken>#" \
    "$WORK/apiproxy/targets/default.xml"
  echo "oidc_habilitado=true" > "$WORK/apiproxy/resources/properties/seguridad.properties"
  echo "OIDC activo en Apigee: emisor $OIDC_ISSUER"
else
  rm "$WORK/apiproxy/policies/VJ-Token.xml"
  sed -i '/VJ-Token/d' "$WORK/apiproxy/proxies/default.xml"
fi
(cd "$WORK" && zip -qr proxy.zip apiproxy)

RESP=$(curl -sS "${H[@]}" -X POST "$API/apis?name=pedidos-v1&action=import" -F "file=@$WORK/proxy.zip")
REV=$(echo "$RESP" | jq -r '.revision // empty')
[[ -n "$REV" ]] || { echo "Error al importar el proxy:"; echo "$RESP" | jq .; exit 1; }
echo "Revisión importada: $REV"
RESP=$(curl -sS "${H[@]}" -X POST \
  "$API/environments/$ENV/apis/pedidos-v1/revisions/$REV/deployments?override=true&serviceAccount=$APIGEE_SA")
echo "$RESP" | jq -e '.error' >/dev/null && { echo "Error al desplegar:"; echo "$RESP" | jq .; exit 1; }
echo "Desplegando... revisa el estado en la consola de Apigee (tarda 1 o 2 minutos)."

curl -s "${H[@]}" -X POST "$API/apiproducts" -H 'Content-Type: application/json' -d "{
  \"name\": \"pedidos\", \"displayName\": \"Pedidos\", \"approvalType\": \"auto\",
  \"environments\": [\"$ENV\"], \"proxies\": [\"pedidos-v1\"],
  \"quota\": \"10000\", \"quotaInterval\": \"1\", \"quotaTimeUnit\": \"minute\" }" >/dev/null
curl -s "${H[@]}" -X POST "$API/developers" -H 'Content-Type: application/json' -d "{
  \"email\": \"$DEV_EMAIL\", \"firstName\": \"Equipo\", \"lastName\": \"Pedidos\", \"userName\": \"pedidos\" }" >/dev/null

for APP in frontend-operacion pos-webhook loadtest; do
  curl -s "${H[@]}" -X POST "$API/developers/$DEV_EMAIL/apps" -H 'Content-Type: application/json' \
    -d "{\"name\": \"$APP\", \"apiProducts\": [\"pedidos\"]}" >/dev/null
  KEY=$(curl -sS "${H[@]}" "$API/developers/$DEV_EMAIL/apps/$APP" | jq -r '.credentials[0].consumerKey // "no disponible"')
  echo "API key de $APP: $KEY"
done
rm -rf "$WORK"
