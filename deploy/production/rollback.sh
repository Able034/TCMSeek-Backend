#!/usr/bin/env bash
set -Eeuo pipefail
exec "${TCMSEEK_DEPLOY_DIR:-/opt/tcmseek/production}/deploy.sh" "${1:-backend}" "${2:-}"
