#!/usr/bin/env bash
# Applies the UniFi OS platform manifests (registry, updater, ingress) to a CKS cluster. Operator tool: nothing in the
# plugin runs it. The ServiceAccount, ClusterRole and admission policy are NOT here: the plugin applies
# ../bootstrap-rbac.json itself at registerUniFiOSCluster.
#
# usage: apply-platform.sh --context <kubectl context> [--dry-run[=server|client]] [--only registry,updater,ingress]
#
#   --context   required, no default, so a wrong current-context can never be hit by accident
#   --dry-run   write nothing. "server" (the default for --dry-run) asks the apiserver to validate and reports what
#               would change; "client" only renders locally
#   --only      comma list of parts to apply (default: registry,updater,ingress)
#
# The ConfigMaps uos-updater and uos-ingress are built from uos-updater.py and haproxy.cfg. Each file's sha256 is
# stamped on the Deployment's pod template, so a changed file rolls the pods (the files are read only at start).
# uos-ingress is replaced, not merged, so the retired tenants.map key disappears (P1).
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KUBECTL="${KUBECTL:-kubectl}"
ctx=""; dry=""; only="registry,updater,ingress"

while [ $# -gt 0 ]; do
  case "$1" in
    --context) ctx="${2:?--context needs a value}"; shift 2 ;;
    --context=*) ctx="${1#*=}"; shift ;;
    --dry-run) dry="server"; shift ;;
    --dry-run=server|--dry-run=client) dry="${1#*=}"; shift ;;
    --only) only="${2:?--only needs a value}"; shift 2 ;;
    --only=*) only="${1#*=}"; shift ;;
    -h|--help) sed -n '2,17p' "$0"; exit 0 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done
[ -n "$ctx" ] || { echo "--context is required" >&2; exit 2; }
for part in ${only//,/ }; do
  case "$part" in registry|updater|ingress) ;; *) echo "unknown part: $part" >&2; exit 2 ;; esac
done

k() { "$KUBECTL" --context "$ctx" "$@"; }
dryflag=(); [ -z "$dry" ] || dryflag=("--dry-run=$dry")
wants() { case ",$only," in *",$1,"*) return 0 ;; *) return 1 ;; esac; }
sha() { shasum -a 256 "$1" | cut -d' ' -f1; }
say() { echo "== $*"; }

# Applies a manifest, with __CONFIG_SHA256__ replaced.
apply_manifest() { # file sha
  sed "s/__CONFIG_SHA256__/$2/" "$here/$1" | k apply ${dryflag[@]+"${dryflag[@]}"} -f -
}

# Builds a one-key ConfigMap and replaces it in full (created when absent).
put_configmap() { # name key file
  local manifest
  manifest="$(k create configmap "$1" -n uos-system --from-file="$2=$3" --dry-run=client -o yaml)"
  if k get configmap "$1" -n uos-system >/dev/null 2>&1; then
    printf '%s\n' "$manifest" | k replace ${dryflag[@]+"${dryflag[@]}"} -f -
  else
    printf '%s\n' "$manifest" | k create ${dryflag[@]+"${dryflag[@]}"} -f -
  fi
}

say "context $ctx${dry:+ (dry-run=$dry: nothing is written)}"
k apply ${dryflag[@]+"${dryflag[@]}"} -f - <<<'{"apiVersion":"v1","kind":"Namespace","metadata":{"name":"uos-system"}}'

if wants registry; then
  say registry
  k apply ${dryflag[@]+"${dryflag[@]}"} -f "$here/registry.yaml"
fi
if wants updater; then
  say updater
  put_configmap uos-updater uos-updater.py "$here/uos-updater.py"
  apply_manifest updater.yaml "$(sha "$here/uos-updater.py")"
fi
if wants ingress; then
  say ingress
  put_configmap uos-ingress haproxy.cfg "$here/haproxy.cfg"
  apply_manifest ingress.yaml "$(sha "$here/haproxy.cfg")"
fi

if [ -z "$dry" ]; then
  say "waiting for rollouts"
  wants registry && k -n uos-system rollout status deployment/uos-registry --timeout=300s
  wants updater && k -n uos-system rollout status deployment/uos-updater --timeout=300s
  wants ingress && k -n uos-system rollout status deployment/uos-ingress --timeout=300s
fi
say done
