#!/usr/bin/env bash
set -Eeuo pipefail
component="${1:-}"
root="${TCMSEEK_DEPLOY_DIR:-/opt/tcmseek/production}"
site=https://tcmseek.ai-tcm.cn
# Read-only probe. The calling deploy process already holds the exclusive lock.
case "$component" in
  backend) services=(admin ai agent gateway) ;;
  ai) services=(ai) ;;
  frontend) services=(frontend) ;;
  *) echo "usage: $0 backend|frontend" >&2; exit 64 ;;
esac
compose=(docker compose --env-file "$root/images.env" -f "$root/compose.yml")
for service in "${services[@]}"; do
  id=$("${compose[@]}" ps -q "$service")
  [[ -n "$id" && "$(docker inspect -f '{{.State.Health.Status}}' "$id")" == healthy ]] || {
    echo "unhealthy $service" >&2; exit 1;
  }
done
html=$(curl -fsS --max-time 12 "$site/")
asset=$(printf '%s' "$html" | grep -oE '/assets/index-[0-9a-zA-Z_-]+\.js')
[[ "$asset" =~ ^/assets/index-[a-zA-Z0-9_-]+\.js$ ]]
curl -fsS --max-time 10 "http://127.0.0.1:3000/" | grep -Fq "$asset"
curl -fsSI --max-time 10 "$site$asset" | grep -qi '^content-type:.*javascript'
curl -fsS --max-time 10 "$site/api/web/tcmseek/auth/validate" | grep -Eq '"code"[[:space:]]*:[[:space:]]*401'
if [[ "$component" != ai ]]; then
  [[ $(curl -sS --max-time 10 -o /dev/null -w '%{http_code}' "$site/api/ai/research/agents") == 401 ]]
fi
printf 'smoke checks passed for %s\n' "$component"
