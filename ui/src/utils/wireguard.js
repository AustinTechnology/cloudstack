// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.

// WireGuard keys are made in the browser: CloudStack only ever gets the public key.

import { getAPI } from '@/api'

function toBase64 (bytes) {
  return btoa(String.fromCharCode(...new Uint8Array(bytes)))
}

/** Whether this browser can make WireGuard (X25519) keys: needs a secure context and WebCrypto X25519. */
export async function wireGuardSupported () {
  if (!(window.isSecureContext && window.crypto && window.crypto.subtle)) {
    return false
  }
  try {
    await window.crypto.subtle.generateKey({ name: 'X25519' }, true, ['deriveBits'])
    return true
  } catch (e) {
    return false
  }
}

/** A new X25519 key pair as base64 strings: { privateKey, publicKey }. */
export async function generateWireGuardKeyPair () {
  const pair = await window.crypto.subtle.generateKey({ name: 'X25519' }, true, ['deriveBits'])
  const publicKey = toBase64(await window.crypto.subtle.exportKey('raw', pair.publicKey))
  // PKCS#8 for X25519 is a fixed 16-byte header followed by the 32-byte key
  const pkcs8 = new Uint8Array(await window.crypto.subtle.exportKey('pkcs8', pair.privateKey))
  return { privateKey: toBase64(pkcs8.slice(pkcs8.length - 32)), publicKey }
}

/** The client configuration of a VPN user for each running WireGuard VPN of their account: [{ vpn, config }]. */
export async function fetchWireGuardConfigs (user) {
  const vpns = await getAPI('listRemoteAccessVpns', { account: user.account, domainid: user.domainid, listAll: true })
  const wireGuard = (vpns.listremoteaccessvpnsresponse.remoteaccessvpn || []).filter(v => v.type === 'wireguard' && v.state === 'Running')
  const out = []
  for (const vpn of wireGuard) {
    const response = await getAPI('getVpnUserConfig', { id: user.id, remoteaccessvpnid: vpn.id })
    out.push({ vpn, config: response.getvpnuserconfigresponse.vpnuserconfig.wireguardconfig })
  }
  return out
}

/** Puts the private key into a configuration CloudStack returned with a placeholder. */
export function withPrivateKey (config, privateKey) {
  return config.split('\n')
    .filter(line => !line.startsWith('# Replace with the private key'))
    .map(line => line.startsWith('PrivateKey = ') ? 'PrivateKey = ' + privateKey : line)
    .join('\n')
}

export function downloadText (text, filename) {
  const elem = window.document.createElement('a')
  elem.href = window.URL.createObjectURL(new Blob([text], { type: 'text/plain' }))
  elem.download = filename
  document.body.appendChild(elem)
  elem.click()
  document.body.removeChild(elem)
}

export function configFileName (user, vpn) {
  return `${user.username}-${vpn.publicip}.conf`.replace(/[^A-Za-z0-9@._-]/g, '_')
}
