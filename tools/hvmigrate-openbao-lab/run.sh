#!/usr/bin/env bash
# Isolated synthetic OpenBao TLS lab. Always destroys state and ephemeral keys.
set -Eeuo pipefail
umask 077
ROOT="$(cd "$(dirname "$0")" && pwd)"
RUN_DIR="$(mktemp -d "$ROOT/.lab-tmp.XXXXXX")"
PROJECT="hvmig-bao-$$"
cleanup() {
  docker compose -p "$PROJECT" -f "$ROOT/compose.yaml" down --volumes --remove-orphans >/dev/null 2>&1 || true
  rm -rf "$RUN_DIR"
}
trap cleanup EXIT INT TERM
mkdir -p "$RUN_DIR/tls"
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -keyout "$RUN_DIR/tls/server.key" \
  -out "$RUN_DIR/tls/ca.crt" -subj '/CN=localhost' -addext 'subjectAltName=DNS:localhost,IP:127.0.0.1' >/dev/null 2>&1
cp "$RUN_DIR/tls/ca.crt" "$RUN_DIR/tls/server.crt"
chmod 600 "$RUN_DIR/tls/server.key"
export HVMIG_BAO_LAB_DATA="$RUN_DIR/data"
export HVMIG_BAO_LAB_TLS="$RUN_DIR/tls"
mkdir -p "$HVMIG_BAO_LAB_DATA"
docker compose -p "$PROJECT" -f "$ROOT/compose.yaml" up -d
sleep 3
if ! docker compose -p "$PROJECT" -f "$ROOT/compose.yaml" ps --status running --services | grep -qx bao; then
  docker compose -p "$PROJECT" -f "$ROOT/compose.yaml" logs bao >&2
  docker compose -p "$PROJECT" -f "$ROOT/compose.yaml" ps -a >&2
  docker inspect "${PROJECT}-bao-1" --format '{{json .Mounts}}' >&2
  exit 1
fi
# Init material is written to protected transient files and removed by trap.
docker compose -p "$PROJECT" -f "$ROOT/compose.yaml" exec -T -e BAO_ADDR=https://localhost:8200 -e BAO_CACERT=/bao/tls/ca.crt bao bao operator init -key-shares=1 -key-threshold=1 -format=json >"$RUN_DIR/init.json"
python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); open(sys.argv[2],"w").write(d["unseal_keys_b64"][0]); open(sys.argv[3],"w").write(d["root_token"])' "$RUN_DIR/init.json" "$RUN_DIR/unseal" "$RUN_DIR/root"
export BAO_ADDR=https://localhost:18200 BAO_CACERT="$RUN_DIR/tls/ca.crt"
python3 "$ROOT/lab.py" unseal --addr "$BAO_ADDR" --ca "$BAO_CACERT" --unseal-file "$RUN_DIR/unseal"
python3 "$ROOT/lab.py" bootstrap --addr "$BAO_ADDR" --ca "$BAO_CACERT" --root-file "$RUN_DIR/root" --policy-file "$ROOT/policy.hcl" --role-id-out "$RUN_DIR/role-id" --secret-id-out "$RUN_DIR/secret-id"
python3 "$ROOT/lab.py" seed --addr "$BAO_ADDR" --ca "$BAO_CACERT" --root-file "$RUN_DIR/root"
python3 "$ROOT/lab.py" verify --addr "$BAO_ADDR" --ca "$BAO_CACERT" --role-id-file "$RUN_DIR/role-id" --secret-id-file "$RUN_DIR/secret-id"
printf '%s\n' 'PASS: scoped synthetic read, denied sibling path, invalid-CA rejection, TLS transport failure.' 'Lab containers, volumes and ephemeral credentials are being removed by trap.'
