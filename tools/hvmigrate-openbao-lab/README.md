# Disposable OpenBao lab

Run `./run.sh` from this directory (Docker and OpenSSL required). It starts pinned `openbao/openbao:2.2.0` in file-backed, TLS-only non-dev mode on `127.0.0.1:18200`, initializes one unseal share, enables KV v2 and AppRole, installs `policy.hcl`, and seeds synthetic values for one allowed and one denied UUID namespace. `lab.py verify` authenticates with the restricted AppRole and checks allowed read, sibling denial, untrusted CA, and unavailable transport.

The harness creates its TLS key, root token, unseal key, AppRole SecretID, and data beneath a mode-0700 temporary directory inside this workspace. An EXIT/INT/TERM trap removes the container, named volumes, and that directory. Do not interrupt with SIGKILL or retain/copy its temporary files. The AppRole identity has read only on two explicit synthetic UUID subtrees (one Hyper-V source and one target cluster); a sibling UUID is denied, and its default token policy is disabled. No production endpoint, account, extension mapping, or credential is accessed.

This is lab evidence for OpenBao TLS and policy behavior, not proof of CloudStack integration, production credential custody, renewals, recovery, or rotation readiness. Open production gates in `docs/development/hvmigrate-vault-contract.md` before rollout.
