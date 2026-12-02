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
# Generalise the provisioned VM before it is shut down and exported as the template: no machine identity, no host keys, no logs, no
# domain state. Run once, last; the VM must be shut down right afterwards and never booted again before the export.
set -eu
[ "$(id -u)" = 0 ] || { echo "run as root" >&2; exit 1; }
systemctl stop smbd winbind chrony 2>/dev/null || true
apt-get clean
rm -rf /var/lib/apt/lists/* /var/cache/apt/archives/*.deb /tmp/* /var/tmp/*
rm -f /etc/ssh/ssh_host_* /root/.bash_history /root/.ssh/authorized_keys /var/lib/fsagent/* /etc/krb5.keytab /etc/krb5.conf
rm -f /var/lib/samba/private/* /var/lib/samba/*.tdb /var/cache/samba/* /etc/samba/smb.conf /usr/local/sbin/fsagent /usr/local/sbin/fileshare-agent
rm -f /etc/systemd/network/*.network  /etc/sudoers.d/fsagent-dfree
find /var/log -type f -exec truncate -s 0 {} \;
: > /etc/machine-id
rm -f /var/lib/dbus/machine-id
hostnamectl set-hostname localhost 2>/dev/null || echo localhost > /etc/hostname
sed -i '/fsagent/d;/^127.0.1.1/d' /etc/hosts
fstrim -av 2>/dev/null || true
sync
echo "ok: generalised; shut the VM down now"
