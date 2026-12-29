#!/usr/bin/env bash
set -euo pipefail
: "${IMAGE_OWNER:?}" "${DEPLOY_SHA:?}" "${AUTH_FINGERPRINT:?}" "${CATALOG_FINGERPRINT:?}" "${MEDIA_FINGERPRINT:?}" "${MINIO_FINGERPRINT:?}" "${MEDIA_STACK_B64:?}" "${COMMERCE_FINGERPRINT:?}" "${COMMERCE_STACK_B64:?}" "${GATEWAY_FINGERPRINT:?}" "${GATEWAY_STACK_B64:?}"
[[ "$IMAGE_OWNER" =~ ^[a-z0-9][a-z0-9-]*$ && "$DEPLOY_SHA" =~ ^[0-9a-f]{40}$ ]]
for fp in "$AUTH_FINGERPRINT" "$CATALOG_FINGERPRINT" "$MEDIA_FINGERPRINT" "$MINIO_FINGERPRINT" "$COMMERCE_FINGERPRINT" "$GATEWAY_FINGERPRINT"; do [[ "$fp" =~ ^[0-9a-f]{64}$ ]]; done
cd -- "${DEPLOY_PATH:-/opt/marketplace}"
exec 9>.frontend-deploy.lock
flock -w 300 9
mkdir -p .backend-deploy-state
: "${RUNTIME_CONFIG_B64:?Missing runtime configuration}" "${RUNTIME_HELPER_B64:?Missing runtime helper}"
umask 077
runtime_helper=$(mktemp .runtime-config.XXXXXX.py)
stack_tmp=
commerce_stack_tmp=
gateway_stack_tmp=
cleanup() {
  rm -f "$runtime_helper"
  if [[ -n "$commerce_stack_tmp" ]]; then rm -f "$commerce_stack_tmp"; fi
  if [[ -n "$gateway_stack_tmp" ]]; then rm -f "$gateway_stack_tmp"; fi
  if [[ -n "$stack_tmp" ]]; then rm -f "$stack_tmp"; fi
}
trap cleanup EXIT
printf '%s' "$RUNTIME_HELPER_B64" | base64 --decode > "$runtime_helper"
python3 "$runtime_helper" stage
set -a
source .env
set +a
: "${APP_DOMAIN:?}" "${POSTGRES_USER:?}" "${POSTGRES_PASSWORD:?}" "${POSTGRES_DB:?}" "${AUTH_JWT_SECRET:?}"

# GitHub Secrets supply stable storage credentials and the internal token.
set -a
source .media.env
set +a
: "${MINIO_ROOT_USER:?}" "${MINIO_ROOT_PASSWORD:?}" "${MEDIA_CATALOG_INTERNAL_TOKEN:?}"

fingerprint_for() {
  case "$1" in auth) echo "$AUTH_FINGERPRINT";; catalog) echo "$CATALOG_FINGERPRINT";; media) echo "$MEDIA_FINGERPRINT";; minio) echo "$MINIO_FINGERPRINT";; commerce) echo "$COMMERCE_FINGERPRINT";; gateway) echo "$GATEWAY_FINGERPRINT";; esac
}
changed=()
for service in auth catalog minio media commerce gateway; do
  fingerprint=$(fingerprint_for "$service")
  state=".backend-deploy-state/$service"
  if [[ -f "$state" ]] && current=$(docker service inspect "marketplace_$service" --format '{{.Spec.TaskTemplate.ContainerSpec.Image}}' 2>/dev/null); then
    if [[ "$(sed -n '1p' "$state")" == "$fingerprint" && "$(sed -n '2p' "$state")" == "$current" ]]; then
      echo "$service: unchanged"
      continue
    fi
  fi
  changed+=("$service")
done

# Pull every required image before updating or creating any services.
for service in "${changed[@]}"; do
  image="ghcr.io/$IMAGE_OWNER/marketplace-$service:$DEPLOY_SHA"
  pulled=false
  for attempt in 1 2 3; do
    if timeout 120 docker pull "$image"; then pulled=true; break; fi
    echo "$service: pull failed ($attempt/3)" >&2
  done
  "$pulled" || exit 1
  digest=$(docker image inspect "$image" --format '{{index .RepoDigests 0}}')
  [[ "$digest" == *@sha256:* ]]
  printf -v "${service}_ref" '%s' "$image@${digest##*@}"
done

wait_healthy() {
  local name=$1 container
  for attempt in {1..48}; do
    container=$(docker ps -q --filter "label=com.docker.swarm.service.name=$name" | head -n 1)
    if [[ -n "$container" ]] && [[ "$(docker inspect "$container" --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}')" == healthy ]]; then return 0; fi
    sleep 5
  done
  echo "$name: health check timed out" >&2
  return 1
}
record_release() {
  local service=$1 ref=$2 temp
  temp=$(mktemp ".backend-deploy-state/$service.XXXXXX")
  printf '%s\n%s\n' "$(fingerprint_for "$service")" "$ref" > "$temp"
  mv "$temp" ".backend-deploy-state/$service"
}

# Bootstrap only the two new services; no other stack services are reapplied.
minio_exists=false; media_exists=false
docker service inspect marketplace_minio >/dev/null 2>&1 && minio_exists=true
docker service inspect marketplace_media >/dev/null 2>&1 && media_exists=true
if ! "$minio_exists" || ! "$media_exists"; then
  if "$minio_exists" || "$media_exists"; then echo 'Incomplete media stack; repair it before deploying' >&2; exit 1; fi
  export MINIO_IMAGE=$minio_ref MEDIA_IMAGE=$media_ref
  stack_tmp=$(mktemp .media-stack.XXXXXX)
  printf '%s' "$MEDIA_STACK_B64" | base64 --decode > "$stack_tmp"
  docker stack deploy --with-registry-auth --resolve-image never -c "$stack_tmp" marketplace
  wait_healthy marketplace_minio
  wait_healthy marketplace_media
  record_release minio "$minio_ref"
  record_release media "$media_ref"
fi

# Apply only Commerce's definition, preserving all other services and their networks.
if [[ -n "${commerce_ref:-}" ]]; then
  export COMMERCE_IMAGE=$commerce_ref
else
  export COMMERCE_IMAGE=$(docker service inspect marketplace_commerce --format '{{.Spec.TaskTemplate.ContainerSpec.Image}}')
fi
commerce_stack_tmp=$(mktemp .commerce-stack.XXXXXX)
printf '%s' "$COMMERCE_STACK_B64" | base64 --decode > "$commerce_stack_tmp"
docker stack deploy --with-registry-auth --resolve-image never --detach=false -c "$commerce_stack_tmp" marketplace
actual=$(docker service inspect marketplace_commerce --format '{{.Spec.TaskTemplate.ContainerSpec.Image}}')
[[ "$actual" == "$COMMERCE_IMAGE" ]] || { echo 'marketplace_commerce: update rolled back' >&2; exit 1; }
if ! wait_healthy marketplace_commerce; then
  docker service rollback --detach=false marketplace_commerce || true
  exit 1
fi
record_release commerce "$COMMERCE_IMAGE"

# Apply only Gateway's definition, preserving all other services and their networks.
if [[ -n "${gateway_ref:-}" ]]; then
  export GATEWAY_IMAGE=$gateway_ref
else
  export GATEWAY_IMAGE=$(docker service inspect marketplace_gateway --format '{{.Spec.TaskTemplate.ContainerSpec.Image}}')
fi
gateway_stack_tmp=$(mktemp .gateway-stack.XXXXXX)
printf '%s' "$GATEWAY_STACK_B64" | base64 --decode > "$gateway_stack_tmp"
docker stack deploy --with-registry-auth --resolve-image never --detach=false -c "$gateway_stack_tmp" marketplace
actual=$(docker service inspect marketplace_gateway --format '{{.Spec.TaskTemplate.ContainerSpec.Image}}')
[[ "$actual" == "$GATEWAY_IMAGE" ]] || { echo 'marketplace_gateway: update rolled back' >&2; exit 1; }
if ! wait_healthy marketplace_gateway; then
  docker service rollback --detach=false marketplace_gateway || true
  exit 1
fi
record_release gateway "$GATEWAY_IMAGE"

for service in "${changed[@]}"; do
  [[ "$service" == commerce || "$service" == gateway ]] && continue
  # Newly created media services are already at the required release.
  if [[ "$service" == minio ]] && ! "$minio_exists"; then continue; fi
  if [[ "$service" == media ]] && ! "$media_exists"; then continue; fi
  name="marketplace_$service"
  ref_var="${service}_ref"; ref=${!ref_var}
  previous=$(docker service inspect "$name" --format '{{.Spec.TaskTemplate.ContainerSpec.Image}}')
  if ! docker service update --with-registry-auth --no-resolve-image --image "$ref" --detach=false "$name"; then
    echo "$name: update failed; restoring previous image" >&2
    docker service update --no-resolve-image --image "$previous" --detach=false "$name" || true
    exit 1
  fi
  actual=$(docker service inspect "$name" --format '{{.Spec.TaskTemplate.ContainerSpec.Image}}')
  [[ "$actual" == "$ref" ]] || { echo "$name: update rolled back" >&2; exit 1; }
  if ! wait_healthy "$name"; then
    docker service update --no-resolve-image --image "$previous" --detach=false "$name" || true
    exit 1
  fi
  record_release "$service" "$ref"
done

# Apply configuration independently of image/source fingerprints.
python3 "$runtime_helper" sync

# Container health alone does not prove that Traefik accepted the router.
python3 "$runtime_helper" verify-routing
