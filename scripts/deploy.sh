#!/usr/bin/env bash
# Deploy one GHCR image on this VM. Called by .github/workflows/deploy.yml
# on the self-hosted runner, after the "production" environment is approved.
#
# Required env: IMAGE, TAG, DEPLOY_PATH, SERVICE, HEALTH_URL, GH_USER, GH_TOKEN
# Optional env: HEALTH_RETRIES (default 20), HEALTH_INTERVAL (seconds, default 6)
#
# Steps: pull image:TAG -> tag as :latest -> docker compose up the service
#        -> health check -> roll back to the previous :latest if unhealthy.
set -euo pipefail

die() {
  echo "::error::$*" >&2
  exit 1
}

for v in IMAGE TAG DEPLOY_PATH SERVICE HEALTH_URL GH_USER GH_TOKEN; do
  [[ -n "${!v:-}" ]] || die "$v is not set"
done
HEALTH_RETRIES="${HEALTH_RETRIES:-20}"
HEALTH_INTERVAL="${HEALTH_INTERVAL:-6}"

# Validate every input before it reaches docker or the shell.
[[ "$IMAGE" =~ ^ghcr\.io/[a-z0-9._-]+/[a-z0-9._-]+$ ]] || die "invalid IMAGE: $IMAGE"
[[ "$TAG" =~ ^[A-Za-z0-9._-]{1,128}$ ]] || die "invalid TAG: $TAG"
[[ "$SERVICE" =~ ^[A-Za-z0-9._-]+$ ]] || die "invalid SERVICE: $SERVICE"
[[ "$DEPLOY_PATH" == /* && -d "$DEPLOY_PATH" ]] || die "DEPLOY_PATH must be an existing absolute directory"
[[ "$HEALTH_URL" =~ ^https?:// ]] || die "HEALTH_URL must start with http:// or https://"
[[ "$HEALTH_RETRIES" =~ ^[0-9]+$ && "$HEALTH_INTERVAL" =~ ^[0-9]+$ ]] || die "HEALTH_RETRIES/HEALTH_INTERVAL must be integers"

# Log in with a throwaway Docker config, so the registry token never stays on the VM.
docker_cfg="$(mktemp -d)"
trap 'rm -rf "$docker_cfg"' EXIT
printf '%s' "$GH_TOKEN" |
  DOCKER_CONFIG="$docker_cfg" docker login ghcr.io -u "$GH_USER" --password-stdin >/dev/null
DOCKER_CONFIG="$docker_cfg" docker pull "$IMAGE:$TAG"

prev="$(docker image inspect "$IMAGE:latest" --format '{{.Id}}' 2>/dev/null || true)"

restart() {
  (cd "$DEPLOY_PATH" && docker compose up -d --no-deps --no-build "$SERVICE")
}

healthy() {
  local i
  for ((i = 1; i <= HEALTH_RETRIES; i++)); do
    if curl -fsS --max-time 10 "$HEALTH_URL" >/dev/null 2>&1; then
      return 0
    fi
    sleep "$HEALTH_INTERVAL"
  done
  return 1
}

docker tag "$IMAGE:$TAG" "$IMAGE:latest"
restart

if healthy; then
  echo "Deployed $IMAGE:$TAG"
  docker image prune -f >/dev/null || true
  exit 0
fi

echo "::error::health check failed for $IMAGE:$TAG" >&2
if [[ -n "$prev" ]]; then
  docker tag "$prev" "$IMAGE:latest"
  restart
  echo "::warning::rolled back to previous image $prev"
else
  echo "::warning::no previous image to roll back to"
fi
exit 1
