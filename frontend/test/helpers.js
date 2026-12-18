// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { vi } from 'vitest'

const html = readFileSync(resolve(__dirname, '../index.html'), 'utf8')
const markup = html.slice(html.indexOf('<body>') + 6, html.indexOf('<script'))

/** A fetch Response stand-in. */
export function reply(body, { status = 200 } = {}) {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: () => (body instanceof Error ? Promise.reject(body) : Promise.resolve(body)),
  }
}

/**
 * Fresh page + fresh module state. `routes` maps "METHOD path" (or a path prefix) to a reply, an
 * array of replies used in turn, or a function (url, init) => reply.
 */
export async function boot(routes = {}, { config = { mealieUrl: 'http://mealie:9925/' } } = {}) {
  document.body.innerHTML = markup
  const queues = {}
  const fetchMock = vi.fn(async (url, init = {}) => {
    const method = init.method || 'GET'
    const key = Object.keys(routes).find(k => k === `${method} ${url}` || url.startsWith(k))
    if (key === undefined) {
      if (url === '/api/config') {
        if (config instanceof Error) throw config
        return reply(config)
      }
      throw new Error(`unexpected fetch ${method} ${url}`)
    }
    const r = routes[key]
    if (typeof r === 'function') return r(url, init)
    if (Array.isArray(r)) {
      queues[key] = queues[key] ?? 0
      const next = r[Math.min(queues[key]++, r.length - 1)]
      if (next instanceof Error) throw next
      return typeof next === 'function' ? next(url, init) : next
    }
    return r
  })
  vi.stubGlobal('fetch', fetchMock)
  window.scrollTo = vi.fn()
  vi.resetModules()
  const app = await import('../src/app.js')
  await app.start()
  return { app, fetchMock }
}

export const $ = id => document.getElementById(id)
export const visible = id => !$(id).classList.contains('hidden')

export function type(id, value) {
  $(id).value = value
  $(id).dispatchEvent(new Event('input', { bubbles: true }))
}

export function key(id, k, extra = {}) {
  const e = new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true, ...extra })
  $(id).dispatchEvent(e)
  return e
}

/** Lets pending promise callbacks run. */
export const flush = () => new Promise(r => setTimeout(r, 0))
