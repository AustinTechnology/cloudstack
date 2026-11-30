#!/usr/bin/env python3
"""Disposable OpenBao lab API helper. Never prints credential or response bodies."""
import argparse
import json
import ssl
import urllib.error
import urllib.request
from pathlib import Path

ALLOWED = "hvmigrate/11111111-1111-4111-8111-111111111111/winrm"
ALLOWED_SMB = "hvmigrate/11111111-1111-4111-8111-111111111111/smb"
ALLOWED_TARGET_SSH = "hvmigrate/33333333-3333-4333-8333-333333333333/ssh"
DENIED = "hvmigrate/22222222-2222-4222-8222-222222222222/winrm"
SYNTHETIC = "SYNTHETIC-LAB-ONLY-not-a-real-password"


def request(addr, ca, method, path, token=None, payload=None, context=None):
    data = None if payload is None else json.dumps(payload).encode()
    req = urllib.request.Request(addr.rstrip("/") + "/v1/" + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("X-Vault-Token", token)
    ctx = context or ssl.create_default_context(cafile=ca)
    with urllib.request.urlopen(req, context=ctx, timeout=3) as response:
        return response.status, json.loads(response.read()) if response.status != 204 else {}


def expect_error(fn, label):
    try:
        fn()
    except urllib.error.HTTPError as exc:
        if label in ("sibling path read", "default-policy access", "wrong kind") and exc.code == 403:
            return
        raise AssertionError(label + " returned unexpected status") from None
    except urllib.error.URLError as exc:
        if label == "invalid issuer" and isinstance(exc.reason, ssl.SSLCertVerificationError):
            return
        if label == "transport failure" and isinstance(exc.reason, ConnectionRefusedError):
            return
        raise AssertionError(label + " returned unexpected transport error") from None
    raise AssertionError(label + " unexpectedly succeeded")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["unseal", "bootstrap", "seed", "verify", "seed-oversize"])
    parser.add_argument("--addr", required=True)
    parser.add_argument("--ca", required=True)
    parser.add_argument("--root-file")
    parser.add_argument("--unseal-file")
    parser.add_argument("--policy-file")
    parser.add_argument("--role-id-out")
    parser.add_argument("--secret-id-out")
    parser.add_argument("--role-id-file")
    parser.add_argument("--secret-id-file")
    args = parser.parse_args()
    if args.mode == "unseal":
        request(args.addr, args.ca, "POST", "sys/unseal", payload={"key": Path(args.unseal_file).read_text()})
    elif args.mode == "bootstrap":
        root = Path(args.root_file).read_text()
        request(args.addr, args.ca, "POST", "sys/mounts/kv", root, {"type": "kv", "options": {"version": "2"}})
        policy = Path(args.policy_file).read_text()
        request(args.addr, args.ca, "PUT", "sys/policies/acl/hvmig-read", root, {"policy": policy})
        request(args.addr, args.ca, "POST", "sys/auth/approle", root, {"type": "approle"})
        request(args.addr, args.ca, "POST", "auth/approle/role/hvmig-resolver", root,
                {"token_policies": ["hvmig-read"], "token_no_default_policy": True,
                "token_ttl": "5m", "token_max_ttl": "10m", "secret_id_ttl": "5m", "secret_id_num_uses": 0})
        _, role = request(args.addr, args.ca, "GET", "auth/approle/role/hvmig-resolver/role-id", root)
        _, secret = request(args.addr, args.ca, "POST", "auth/approle/role/hvmig-resolver/secret-id", root, {})
        Path(args.role_id_out).write_text(role["data"]["role_id"])
        Path(args.secret_id_out).write_text(secret["data"]["secret_id"])
    elif args.mode == "seed-oversize":
        # Exercise the actual byte limit on a successful read, not a mocked Content-Length.
        request(args.addr, args.ca, "POST", "kv/data/" + ALLOWED, Path(args.root_file).read_text(),
                {"data": {"username": "lab", "password": "synthetic", "padding": "x" * 65536}})
    elif args.mode == "seed":
        root = Path(args.root_file).read_text()
        request(args.addr, args.ca, "POST", "kv/data/" + ALLOWED, root,
                {"data": {"username": "LAB\\hvmig-synthetic", "password": SYNTHETIC}})
        request(args.addr, args.ca, "POST", "kv/data/" + ALLOWED_SMB, root,
                {"data": {"username": "LAB\\hvmig-smb-synthetic", "password": "SYNTHETIC-OPTIONAL-SMB"}})
        request(args.addr, args.ca, "POST", "kv/data/" + ALLOWED_TARGET_SSH, root,
                {"data": {"private_key": "SYNTHETIC-SSH-PRIVATE-KEY"}})
        request(args.addr, args.ca, "POST", "kv/data/" + DENIED, root,
                {"data": {"username": "LAB\\other-synthetic", "password": "SYNTHETIC-DENIED-PATH"}})
        request(args.addr, args.ca, "POST", "kv/data/" + ALLOWED.rsplit("/", 1)[0] + "/ssh", root,
                {"data": {"private_key": "SYNTHETIC-DENIED"}})
    else:
        role_id = Path(args.role_id_file).read_text()
        secret_id = Path(args.secret_id_file).read_text()
        _, login = request(args.addr, args.ca, "POST", "auth/approle/login", payload={"role_id": role_id, "secret_id": secret_id})
        token = login["auth"]["client_token"]
        status, got = request(args.addr, args.ca, "GET", "kv/data/" + ALLOWED, token)
        assert status == 200 and got["data"]["data"]["password"] == SYNTHETIC
        expect_error(lambda: request(args.addr, args.ca, "GET", "kv/data/" + ALLOWED.rsplit("/", 1)[0] + "/ssh", token), "wrong kind")
        _, smb = request(args.addr, args.ca, "GET", "kv/data/" + ALLOWED_SMB, token)
        _, ssh = request(args.addr, args.ca, "GET", "kv/data/" + ALLOWED_TARGET_SSH, token)
        assert smb["data"]["data"]["username"] == "LAB\\hvmig-smb-synthetic"
        assert ssh["data"]["data"]["private_key"] == "SYNTHETIC-SSH-PRIVATE-KEY"
        expect_error(lambda: request(args.addr, args.ca, "GET", "kv/data/" + DENIED, token), "sibling path read")
        expect_error(lambda: request(args.addr, args.ca, "GET", "auth/token/lookup-self", token), "default-policy access")
        wrong_ca = ssl.create_default_context()
        expect_error(lambda: request(args.addr, args.ca, "GET", "kv/data/" + ALLOWED, token, context=wrong_ca), "invalid issuer")
        expect_error(lambda: request("https://127.0.0.1:18201", args.ca, "GET", "kv/data/" + ALLOWED, token), "transport failure")
        print("PASS: scoped synthetic WinRM and optional SMB credentials, target SSH key, sibling path denial, default-policy denial, invalid CA and transport failure.")


if __name__ == "__main__":
    main()
