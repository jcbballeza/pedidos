#!/usr/bin/env bash
set -euo pipefail

SERVICIO=$1
IMAGEN=$2
REGION=$3
PASOS=${PASOS:-"10 50 100"}
ESPERA=${ESPERA_SEGUNDOS:-180}
MAX_5XX=${MAX_ERRORES_5XX:-0}

revision_estable() {
  gcloud run services describe "$SERVICIO" --region "$REGION" --format=json \
    | jq -r '[.status.traffic[] | select(.percent != null and .percent > 0)] | max_by(.percent) | .revisionName // empty'
}

ANTERIOR=$(revision_estable)
if [ -z "$ANTERIOR" ]; then
  ANTERIOR=$(gcloud run services describe "$SERVICIO" --region "$REGION" --format='value(status.latestReadyRevisionName)')
fi
echo "Revisión estable: $ANTERIOR"

regresar() {
  gcloud run services update-traffic "$SERVICIO" --region "$REGION" --to-revisions "$ANTERIOR=100" --quiet || true
  gcloud run services update-traffic "$SERVICIO" --region "$REGION" --remove-tags canario --quiet || true
}

al_fallar() {
  trap - ERR
  echo "::error::La liberación falló en la línea $1. Regresando el 100% a $ANTERIOR"
  regresar
  exit 1
}

gcloud run deploy "$SERVICIO" --image "$IMAGEN" --region "$REGION" --no-traffic --tag canario --quiet
trap 'al_fallar $LINENO' ERR

NUEVA=$(gcloud run services describe "$SERVICIO" --region "$REGION" --format='value(status.latestReadyRevisionName)')
echo "Revisión candidata: $NUEVA"

if [ "$NUEVA" = "$ANTERIOR" ]; then
  echo "La revisión candidata es la misma que la estable; no hay nada que liberar"
  trap - ERR
  regresar
  exit 0
fi

errores_5xx() {
  local desde
  desde=$(date -u -d "-$1 seconds" +%Y-%m-%dT%H:%M:%SZ)
  gcloud logging read \
    "resource.type=\"cloud_run_revision\" AND resource.labels.service_name=\"$SERVICIO\" AND resource.labels.revision_name=\"$NUEVA\" AND httpRequest.status>=500 AND timestamp>=\"$desde\"" \
    --limit 1000 --format='value(timestamp)' | wc -l
}

for PORCENTAJE in $PASOS; do
  if [ "$PORCENTAJE" -ge 100 ]; then
    gcloud run services update-traffic "$SERVICIO" --region "$REGION" --to-latest --quiet
    break
  fi
  echo "Enviando $PORCENTAJE% a $NUEVA"
  gcloud run services update-traffic "$SERVICIO" --region "$REGION" \
    --to-revisions "$NUEVA=$PORCENTAJE,$ANTERIOR=$((100 - PORCENTAJE))" --quiet
  sleep "$ESPERA"
  ERRORES=$(errores_5xx "$ESPERA")
  echo "Respuestas 5xx de $NUEVA en ${ESPERA}s: $ERRORES"
  if [ "$ERRORES" -gt "$MAX_5XX" ]; then
    trap - ERR
    echo "::error::$ERRORES respuestas 5xx con $PORCENTAJE% de tráfico. Regresando el 100% a $ANTERIOR"
    regresar
    exit 1
  fi
done

trap - ERR
gcloud run services update-traffic "$SERVICIO" --region "$REGION" --remove-tags canario --quiet
echo "$SERVICIO quedó al 100% en $NUEVA (rollback: gcloud run services update-traffic $SERVICIO --region $REGION --to-revisions $ANTERIOR=100)"
