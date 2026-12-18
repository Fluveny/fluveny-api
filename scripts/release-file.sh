#!/usr/bin/env bash
# Registro de uma versão promovida (AD-4, histórias 8.9 e 8.10): grava em <saída> o
# {unitKey, versionId, approval, canonicalJson} da resposta do export
# (GET .../versions/<versionId>/export, o .data). Usado pelo promote-content.yml, que
# grava content/releases/<unitKey>/<hex>.json, e pelo job "Publicação (API efêmera)" da
# CI, que confere o arquivo com o ContentReleasesTest.
#
#   scripts/release-file.sh <unitKey> <export.json> <saída>
set -euo pipefail
if [ "$#" -ne 3 ]; then
  echo "uso: scripts/release-file.sh <unitKey> <export.json> <saída>" >&2
  exit 1
fi
jq '{unitKey: $unit, versionId: .versionId, approval: .approval, canonicalJson: .canonicalJson}' \
  --arg unit "$1" "$2" > "$3"
