#!/bin/sh
# Licensed to the Apache Software Foundation (ASF) under one
# or more contributor license agreements.  See the NOTICE file
# distributed with this work for additional information
# regarding copyright ownership.  The ASF licenses this file
# to you under the Apache License, Version 2.0 (the
# "License"); you may not use this file except in compliance
# with the License.  You may obtain a copy of the License at
#
#   http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing,
# software distributed under the License is distributed on an
# "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
# KIND, either express or implied.  See the License for the
# specific language governing permissions and limitations
# under the License.
#
# Managed File Shares, samba flavour: provision a Debian 13 (trixie) VM into the gateway template. Run as root inside a fresh Debian 13
# generic cloud image (the guest-agent image, 4 GB root disk is enough), then run finalize.sh and shut the VM down. See README.md.
#
# The template is deliberately plain: Debian + Samba + winbind + btrfs-progs + qemu-guest-agent. The in-guest agent (fsagent.py) is NOT baked
# in: the plugin writes it through the guest agent on every bootstrap and converge, so its version always matches the plugin.
# Samba is Debian's own 4.22 (security-supported). trixie-backports 4.24 passed the same S1 tests and is a drop-in if ever needed.
set -eu
[ "$(id -u)" = 0 ] || { echo "run as root" >&2; exit 1; }
. /etc/os-release
[ "${VERSION_ID:-}" = 13 ] || { echo "this recipe is for Debian 13" >&2; exit 1; }
export DEBIAN_FRONTEND=noninteractive

apt-get update -qq
# samba + winbind + the glue the agent needs; python3-samba brings samba-tool (writes NT ACLs); dnsutils/ldap-utils are the preflight probes;
# sudo only for the dfree wrapper (the agent's own sudoers rule), nftables for the firewall
apt-get install -y -qq --no-install-recommends \
    samba winbind libnss-winbind libpam-winbind samba-vfs-modules python3-samba smbclient krb5-user \
    btrfs-progs acl attr chrony qemu-guest-agent nftables sudo dnsutils ldap-utils \
    python3 iproute2 jq unattended-upgrades ca-certificates

# no cloud-init: the agent configures network, hostname and time from the desired state. The root partition and file system still grow to the
# root disk of the offering at first boot (cloud-initramfs-growroot + systemd-growfs), which do not need cloud-init.
apt-mark manual cloud-initramfs-growroot cloud-guest-utils >/dev/null
apt-get purge -y -qq cloud-init 2>/dev/null || true
rm -rf /etc/cloud /var/lib/cloud

# no interactive access: no SSH daemon, locked root password. Break-glass is the console plus the guest agent (root admin only).
systemctl disable --now ssh ssh.socket 2>/dev/null || true
systemctl mask ssh ssh.socket 2>/dev/null || true
passwd -l root >/dev/null

# Samba is started by the agent only once the directory is joined; NetBIOS name service is never used (SMB over TCP 445 only)
systemctl disable smbd winbind nmbd samba-ad-dc 2>/dev/null || true
systemctl mask nmbd samba-ad-dc 2>/dev/null || true
rm -f /etc/samba/smb.conf
# the agent writes smb.conf, krb5.conf, the network file, the firewall and the chrony source list itself
systemctl enable systemd-networkd systemd-resolved chrony qemu-guest-agent nftables
ln -sf /run/systemd/resolve/stub-resolv.conf /etc/resolv.conf
rm -f /etc/network/interfaces.d/* /etc/systemd/network/*.network 2>/dev/null || true

# security updates only, no automatic reboot (Samba restarts in seconds; a kernel update waits for the next maintenance restart)
cat > /etc/apt/apt.conf.d/52fileshares-unattended <<'CFG'
Unattended-Upgrade::Origins-Pattern { "origin=Debian,codename=${distro_codename}-security"; };
Unattended-Upgrade::Automatic-Reboot "false";
CFG
cat > /etc/apt/apt.conf.d/20auto-upgrades <<'CFG'
APT::Periodic::Update-Package-Lists "1";
APT::Periodic::Unattended-Upgrade "1";
CFG

# keep logs small on a 10 GB root disk
mkdir -p /etc/systemd/journald.conf.d
printf '[Journal]\nSystemMaxUse=100M\n' > /etc/systemd/journald.conf.d/fileshares.conf

# directories the agent uses; /srv/shares is the mount point of the data disk (btrfs label "fsdata", formatted by the agent on first boot)
mkdir -p /var/lib/fsagent /srv/shares
chmod 700 /var/lib/fsagent
echo "ok: template provisioned (samba $(smbd -V | cut -d' ' -f2))"
