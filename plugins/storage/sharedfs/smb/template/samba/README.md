# Samba gateway template (Debian 13)

Recipe for the template behind `fileshares.samba.template` (Managed File Shares, flavour `samba`). A hand procedure; nothing builds it
automatically yet. The template is plain Debian + Samba + winbind + btrfs-progs + qemu-guest-agent: the in-guest agent `fsagent` is **not** baked
in, the plugin writes it through the guest agent at every bootstrap and converge, so the agent version always matches the plugin. Rebuild the
template only for a Debian or Samba major version.

## Build

1. Boot a fresh **Debian 13 genericcloud** image (4 GB root disk is enough; the QEMU guest agent is already in it) with working internet and DNS.
2. As root inside it: `provision.sh`, then `finalize.sh`, then power the VM off. Do not boot it again before exporting.
   `provision.sh` installs `samba winbind libnss-winbind libpam-winbind samba-vfs-modules python3-samba smbclient krb5-user btrfs-progs acl attr
   chrony qemu-guest-agent nftables sudo dnsutils ldap-utils unattended-upgrades`, removes cloud-init (the root partition still grows at first boot
   through `cloud-initramfs-growroot`), disables SSH and locks root (break-glass is the console plus the guest agent), masks `nmbd`, leaves `smbd` and
   `winbind` disabled until the agent has joined a directory, and enables security-only unattended upgrades without automatic reboot.
   `finalize.sh` removes machine id, host keys, logs, apt lists and every file the agent creates.
3. Export the disk (`qemu-img convert -c -O qcow2`) and register it as a template for the External (Proxmox) hypervisor in the zone, then set
   `fileshares.samba.template` to its id. The data disk is **not** in the template: CloudStack attaches it from the disk offering and the agent formats it
   (only when it is the single blank whole disk) on the first bootstrap.

## Notes from the lab (S1 and the template tests)

- Debian 13's own Samba is 4.22.11. trixie-backports has 4.24.8, which passed the same tests; the recipe does not use it (no automatic updates from backports).
- The built template is about 1 GB on a 4 GB root disk; a deployment with an 8 GB root booted with the root partition grown to 7.7 GB.
- The gateway has no SSH. To debug a guest use `qm guest exec` (Proxmox) or the console; the agent log is `/var/log/fsagent.log` (never holds a secret).
- Outbound access: DNS, Kerberos, LDAP, SMB and NTP to the domain controllers; Debian security mirrors if the network has internet. Without
  internet, security updates arrive with a template rebuild.
