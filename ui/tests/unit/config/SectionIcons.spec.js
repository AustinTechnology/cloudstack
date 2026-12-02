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

// A section or action icon is a string that RenderIcon resolves as a globally
// registered component. A name that src/core/lazy_lib/icons_use.js does not
// register renders blank (no error), so every string icon in the section
// configs must be registered there.
import fs from 'fs'
import path from 'path'

const root = path.resolve(__dirname, '../../../src')

// Upstream names that are already unregistered in Apache CloudStack itself.
const KNOWN_UPSTREAM = new Set(['drag'])

function registered () {
  const text = fs.readFileSync(path.join(root, 'core/lazy_lib/icons_use.js'), 'utf8')
  return new Set([...text.matchAll(/app\.component\('([A-Za-z0-9]+)'/g)].map(m => m[1]))
}

function sectionFiles (dir) {
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap(e => {
    const p = path.join(dir, e.name)
    if (e.isDirectory()) return sectionFiles(p)
    return e.name.endsWith('.js') ? [p] : []
  })
}

function pascal (name) {
  return name.split('-').map(p => p.charAt(0).toUpperCase() + p.slice(1)).join('')
}

describe('section icons', () => {
  const known = registered()
  const files = sectionFiles(path.join(root, 'config/section'))

  it('finds the icon registry and the section configs', () => {
    expect(known.has('SecurityScanOutlined')).toBe(true)
    expect(files.length).toBeGreaterThan(20)
  })

  it('registers every string icon used in a section config', () => {
    const missing = []
    for (const f of files) {
      const text = fs.readFileSync(f, 'utf8')
      for (const m of text.matchAll(/\bicon:\s*['"]([a-z0-9-]+)['"]/g)) {
        if (!known.has(pascal(m[1])) && !KNOWN_UPSTREAM.has(m[1])) {
          missing.push(path.relative(root, f) + ': ' + m[1])
        }
      }
    }
    expect(missing).toEqual([])
  })
})
