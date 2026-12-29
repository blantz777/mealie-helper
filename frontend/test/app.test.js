// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { $, boot, flush, key, reply, type, visible } from './helpers.js'

const RECIPE = {
  name: 'Pasta',
  description: 'Creamy',
  recipeYield: '4 servings',
  prepTime: 'PT10M',
  performTime: 'PT1H',
  totalTime: 'PT1H10M',
  recipeIngredient: ['1 lb pasta', '<b>salt</b>'],
  recipeInstructions: [{ type: 'HowToStep', text: 'Boil' }, 'Drain'],
  notes: [{ title: 'Tip', text: 'Salt the water' }, { text: 'No title' }],
  nutrition: { calories: 1 },
  tags: ['x'],
  orgURL: 'https://www.facebook.com/reel/1',
}

const bodyOf = (fetchMock, path) => {
  const call = fetchMock.mock.calls.find(([url]) => url === path)
  return call && JSON.parse(call[1].body)
}

beforeEach(() => {
  localStorage.clear()
})

afterEach(() => {
  window.history.replaceState(null, '', '/')
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('helpers', () => {
  it('isValidUrl, escHtml, formatDuration', async () => {
    const { app } = await boot()
    expect(app.isValidUrl('https://a.b')).toBe(true)
    expect(app.isValidUrl('ftp://a.b')).toBe(false)
    expect(app.isValidUrl('nope')).toBe(false)
    expect(app.escHtml('<a href="x">&</a>')).toBe('&lt;a href=&quot;x&quot;&gt;&amp;&lt;/a&gt;')
    expect(app.formatDuration('PT1H30M')).toBe('1h 30m')
    expect(app.formatDuration('PT2H')).toBe('2h')
    expect(app.formatDuration('PT5M')).toBe('5m')
    expect(app.formatDuration('PT')).toBe('')
    expect(app.formatDuration('later')).toBe('')
    expect(app.formatDuration(null)).toBe('')
  })

  it('store/load survive storage failures', async () => {
    const { app } = await boot()
    app.store('k', { a: 1 })
    expect(app.load('k')).toEqual({ a: 1 })
    app.store('k', null)
    expect(app.load('k')).toBeNull()
    localStorage.setItem('bad', '{')
    expect(app.load('bad')).toBeNull()
    const spy = vi.spyOn(localStorage, 'setItem').mockImplementation(() => {
      throw new Error('private')
    })
    expect(() => app.store('k', 1)).not.toThrow()
    spy.mockRestore()
  })

  it('apiError uses the body error and detail, else the fallback', async () => {
    const { app } = await boot()
    const e = await app.apiError(reply({ error: 'Plain', detail: 'tech' }), 'fb')
    expect([e.message, e.detail]).toEqual(['Plain', 'tech'])
    expect((await app.apiError(reply({}), 'fb')).message).toBe('fb')
    expect((await app.apiError(reply(new Error('not json')), 'fb')).message).toBe('fb')
  })

  it('cleanedRecipe trims, drops empties and numbers the steps', async () => {
    const { app } = await boot()
    const r = app.cleanedRecipe({
      name: '  Soup ',
      recipeIngredient: [' a ', '', 'b'],
      recipeInstructions: [{ text: ' one ', id: 'x' }, { text: ' ' }, null, { type: 'HowToStep', text: 'two' }],
      notes: [{ text: 'keep' }, { text: '' }, null],
    })
    expect(r.name).toBe('Soup')
    expect(r.recipeIngredient).toEqual(['a', 'b'])
    expect(r.recipeInstructions).toEqual([
      { id: '1', type: 'HowToStep', text: 'one' },
      { id: '2', type: 'HowToStep', text: 'two' },
    ])
    expect(r.notes).toEqual([{ text: 'keep' }])
    expect(app.cleanedRecipe({ recipeIngredient: [], recipeInstructions: [] }).name).toBe('')
  })
})

describe('tabs and inputs', () => {
  it('switches modes', async () => {
    await boot()
    $('tab-url').click()
    expect(visible('mode-url')).toBe(true)
    expect(visible('mode-video')).toBe(false)
    expect($('tab-url').classList.contains('active')).toBe(true)
    $('tab-ai').click()
    expect(visible('mode-ai')).toBe(true)
    $('tab-video').click()
    expect(visible('mode-video')).toBe(true)
  })

  it('marks bad links and enables import only for a valid one', async () => {
    await boot()
    expect($('btn-import').disabled).toBe(true)
    type('url-input', 'nope')
    expect($('url-input').classList.contains('invalid')).toBe(true)
    expect($('btn-import').disabled).toBe(true)
    type('url-input', 'https://site/recipe')
    expect($('url-input').classList.contains('invalid')).toBe(false)
    expect($('btn-import').disabled).toBe(false)
    type('url-input', '')
    expect($('url-input').classList.contains('invalid')).toBe(false)
  })

  it('choosing a file clears the link, typing a link clears the file', async () => {
    await boot()
    const file = new File(['x'], 'reel.mp4')
    $('video-url-input').value = 'https://x'
    Object.defineProperty($('video-input'), 'files', { value: [file], configurable: true })
    $('video-input').dispatchEvent(new Event('change'))
    expect($('video-url-input').value).toBe('')
    expect($('file-pick-label').textContent).toBe('🎥 reel.mp4')
    expect($('file-pick').classList.contains('chosen')).toBe(true)

    Object.defineProperty($('video-input'), 'files', { value: [], configurable: true })
    type('video-url-input', 'https://fb/reel')
    expect($('file-pick-label').textContent).toContain('Choose a video')
    type('video-url-input', '')
    $('video-input').dispatchEvent(new Event('change'))
    expect($('video-url-input').value).toBe('')
  })
})

describe('describe one', () => {
  it('generates and opens the review form', async () => {
    const { fetchMock } = await boot({ 'POST /api/generate': reply(structuredClone(RECIPE)) })
    $('btn-generate').click() // empty prompt: nothing happens
    expect(fetchMock).toHaveBeenCalledTimes(1)
    $('prompt-input').value = 'pasta'
    key('prompt-input', 'Enter') // no modifier: nothing happens
    key('prompt-input', 'Enter', { metaKey: true })
    await flush()
    expect(bodyOf(fetchMock, '/api/generate')).toEqual({ prompt: 'pasta' })
    expect(visible('panel-review')).toBe(true)
    expect($('rv-name').value).toBe('Pasta')
    expect($('rv-desc').value).toBe('Creamy')
    expect($('rv-yield').value).toBe('4 servings')
    expect($('rv-chips').textContent).toContain('Prep 10m')
    expect($('rv-chips').textContent).toContain('Cook 1h')
    expect($('rv-chips').textContent).toContain('Total 1h 10m')
    expect($('rv-source').textContent).toBe('From: facebook.com')
    expect($('rv-ingredients').querySelectorAll('input')[1].value).toBe('<b>salt</b>')
    expect($('rv-steps').querySelectorAll('textarea')[1].value).toBe('Drain')
    expect($('rv-notes').querySelectorAll('.note-title')).toHaveLength(1)
    expect(visible('rv-notes-card')).toBe(true)
    const draft = JSON.parse(localStorage.getItem('mealie.draft'))
    expect(draft.nutrition).toBeUndefined()
    expect(draft.tags).toBeUndefined()
  })

  it('ctrl+enter works too; a failure goes back to the start with the message', async () => {
    await boot({
      'POST /api/generate': reply({ error: 'Nope', detail: '<trace>' }, { status: 500 }),
    })
    $('prompt-input').value = 'pasta'
    key('prompt-input', 'Enter', { ctrlKey: true })
    await flush()
    expect(visible('panel-idle')).toBe(true)
    expect(visible('error-box')).toBe(true)
    expect($('error-box').textContent).toContain('Nope')
    expect($('error-box').innerHTML).toContain('&lt;trace&gt;')
  })

  it('a network failure without a message shows the generic one', async () => {
    await boot({ 'POST /api/generate': [Object.assign(new Error(''), { message: '' })] })
    $('prompt-input').value = 'pasta'
    $('btn-generate').click()
    await flush()
    expect($('error-box').textContent).toContain('Something went wrong')
    expect($('error-box').querySelector('details')).toBeNull()
  })

  it('a non-object reply opens an empty form', async () => {
    await boot({ 'POST /api/generate': reply(['not', 'a', 'recipe']) })
    $('prompt-input').value = 'x'
    $('btn-generate').click()
    await flush()
    expect($('rv-name').value).toBe('')
    expect(visible('rv-source')).toBe(false)
    expect(visible('rv-notes-card')).toBe(false)
    expect($('rv-chips').innerHTML).toBe('')
  })
})

describe('from a website', () => {
  it('imports straight into the cookbook', async () => {
    const { fetchMock } = await boot({ 'POST /api/import-url': reply({ slug: 'soup' }) })
    $('btn-import').disabled = false
    $('btn-import').click() // empty link: nothing happens
    type('url-input', 'https://site/soup')
    key('url-input', 'Escape')
    key('url-input', 'Enter')
    await flush()
    expect(bodyOf(fetchMock, '/api/import-url')).toEqual({ url: 'https://site/soup' })
    expect(visible('panel-saved')).toBe(true)
    expect($('saved-sub').textContent).toBe('The recipe is now in your cookbook.')
    expect($('saved-link').href).toBe('http://mealie:9925/g/home/r/soup')
    expect(visible('btn-gen-image')).toBe(true)
  })

  it('Enter on an invalid link does nothing; a failure shows the fallback', async () => {
    const { fetchMock } = await boot({ 'POST /api/import-url': reply(null, { status: 500 }) })
    type('url-input', 'nope')
    key('url-input', 'Enter')
    expect(fetchMock).toHaveBeenCalledTimes(1)
    type('url-input', 'https://site/soup')
    $('btn-import').click()
    await flush()
    expect($('error-box').textContent).toContain("couldn't read a recipe")
  })

  it('without a Mealie address there is no link, but a picture can still be added', async () => {
    await boot({ 'POST /api/import-url': reply({ slug: 'soup' }) }, { config: { mealieUrl: '' } })
    type('url-input', 'https://site/soup')
    $('btn-import').click()
    await flush()
    expect(visible('saved-link')).toBe(false)
    expect(visible('btn-gen-image')).toBe(true)
  })

  it('a missing slug hides the link and picture button; config errors are ignored', async () => {
    await boot({ 'POST /api/import-url': reply({}) }, { config: new Error('down') })
    type('url-input', 'https://site/soup')
    $('btn-import').click()
    await flush()
    expect(visible('saved-link')).toBe(false)
    expect(visible('btn-gen-image')).toBe(false)
  })

  it('a failed config reply leaves the link out', async () => {
    await boot(
      { '/api/config': reply({}, { status: 500 }), 'POST /api/import-url': reply({ slug: 's' }) },
    )
    type('url-input', 'https://site/s')
    $('btn-import').click()
    await flush()
    expect(visible('saved-link')).toBe(false)
  })

  it('a config reply without mealieUrl leaves the link out', async () => {
    await boot({ 'POST /api/import-url': reply({ slug: 's' }) }, { config: {} })
    type('url-input', 'https://site/s')
    $('btn-import').click()
    await flush()
    expect(visible('saved-link')).toBe(false)
  })
})

describe('from a PDF', () => {
  const choosePdf = (files = [new File(['%PDF'], 'soup.pdf')]) => {
    Object.defineProperty($('pdf-input'), 'files', { value: files, configurable: true })
    $('pdf-input').dispatchEvent(new Event('change'))
  }

  it('choosing a PDF clears the link and changes the button; typing a link changes it back', async () => {
    await boot()
    expect($('btn-import').disabled).toBe(true)
    type('url-input', 'nope')
    expect($('url-input').classList.contains('invalid')).toBe(true)
    choosePdf()
    expect($('url-input').value).toBe('')
    expect($('url-input').classList.contains('invalid')).toBe(false)
    expect($('pdf-pick-label').textContent).toBe('📄 soup.pdf')
    expect($('pdf-pick').classList.contains('chosen')).toBe(true)
    expect($('btn-import').textContent).toBe('Get the recipe')
    expect($('btn-import').disabled).toBe(false)

    choosePdf([])
    expect($('pdf-pick-label').textContent).toContain('Choose a PDF')
    expect($('pdf-pick').classList.contains('chosen')).toBe(false)
    expect($('btn-import').textContent).toBe('Save to my cookbook')
    expect($('btn-import').disabled).toBe(true)
    type('url-input', 'https://site/soup')
    expect($('btn-import').disabled).toBe(false)
    type('url-input', '')
    expect($('btn-import').disabled).toBe(true)
  })

  it('uploads the PDF, waits on the reading panel and opens the recipe', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] })
    const { fetchMock } = await boot({
      'POST /api/import-pdf': reply({ jobId: 'p1' }),
      'POST /api/import-url': reply({ slug: 'wrong' }),
      '/api/jobs/p1': reply({ status: 'done', recipe: { name: 'Soup' } }),
    })
    choosePdf()
    $('btn-import').click()
    await vi.advanceTimersByTimeAsync(0)
    expect(visible('panel-reading')).toBe(true)
    expect(visible('panel-transcribing')).toBe(false)
    expect($('reading-elapsed').textContent).toBe('0:00 so far')
    expect($('transcribing-elapsed').textContent).toBe('')
    const pending = JSON.parse(localStorage.getItem('mealie.pendingJob'))
    expect([pending.id, pending.kind]).toEqual(['p1', 'doc'])
    const call = fetchMock.mock.calls.find(([u]) => u === '/api/import-pdf')
    expect(call[1].method).toBe('POST')
    expect(call[1].body.get('file').name).toBe('soup.pdf')
    expect(fetchMock.mock.calls.some(([u]) => u === '/api/import-url')).toBe(false)
    await vi.advanceTimersByTimeAsync(3000)
    expect(visible('panel-review')).toBe(true)
    expect($('rv-name').value).toBe('Soup')
    expect(localStorage.getItem('mealie.pendingJob')).toBeNull()
  })

  it('a refused PDF goes back to the start with a message', async () => {
    await boot({ 'POST /api/import-pdf': reply(null, { status: 500 }) })
    choosePdf()
    $('btn-import').click()
    await flush()
    expect(visible('panel-idle')).toBe(true)
    expect($('error-box').textContent).toContain("couldn't start on that PDF")
  })

  it('starting over forgets the chosen PDF', async () => {
    await boot({ 'POST /api/import-pdf': reply(null, { status: 500 }) })
    choosePdf()
    Object.defineProperty($('pdf-input'), 'files', { value: [], configurable: true })
    $('btn-add-another').click()
    expect($('pdf-pick-label').textContent).toContain('Choose a PDF')
    expect($('btn-import').textContent).toBe('Save to my cookbook')
  })
})

describe('from the Share shortcut', () => {
  it('?job= in the address waits for that job on the reading panel and tidies the address', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] })
    localStorage.setItem('mealie.pendingJob', JSON.stringify({ id: 'old', started: 1 }))
    window.history.replaceState(null, '', '/?job=3f2a-9c_1')
    await boot({ '/api/jobs/3f2a-9c_1': reply({ status: 'done', recipe: { name: 'Shared' } }) })
    expect(window.location.search).toBe('')
    expect(visible('panel-reading')).toBe(true)
    const pending = JSON.parse(localStorage.getItem('mealie.pendingJob'))
    expect([pending.id, pending.kind]).toEqual(['3f2a-9c_1', 'doc'])
    await vi.advanceTimersByTimeAsync(3000)
    expect($('rv-name').value).toBe('Shared')
  })

  it('?job= with kind=video waits on the video panel', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] })
    window.history.replaceState(null, '', '/?job=v1&kind=video')
    await boot({ '/api/jobs/v1': reply({ status: 'done', recipe: { name: 'Reel' } }) })
    expect(window.location.search).toBe('')
    expect(visible('panel-transcribing')).toBe(true)
    expect(visible('panel-reading')).toBe(false)
    expect(JSON.parse(localStorage.getItem('mealie.pendingJob')).kind).toBe('video')
    await vi.advanceTimersByTimeAsync(3000)
    expect($('rv-name').value).toBe('Reel')
  })

  it('an unknown kind in the address is treated as a page', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] })
    window.history.replaceState(null, '', '/?job=v2&kind=other')
    await boot({ '/api/jobs/v2': reply({ status: 'running' }) })
    expect(visible('panel-reading')).toBe(true)
    expect(JSON.parse(localStorage.getItem('mealie.pendingJob')).kind).toBe('doc')
  })

  it('a resumed PDF or shared-page job comes back on the reading panel', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] })
    localStorage.setItem('mealie.pendingJob', JSON.stringify({ id: 'd1', started: Date.now(), kind: 'doc' }))
    await boot({ '/api/jobs/d1': reply({ status: 'running' }) })
    expect(visible('panel-reading')).toBe(true)
    expect(visible('panel-transcribing')).toBe(false)
  })

  it('an odd or empty job id in the address is ignored', async () => {
    for (const search of ['/?job=a/b', '/?job=', `/?job=${'x'.repeat(65)}`]) {
      window.history.replaceState(null, '', search)
      const { fetchMock } = await boot()
      expect(visible('panel-idle')).toBe(true)
      expect(localStorage.getItem('mealie.pendingJob')).toBeNull()
      expect(fetchMock.mock.calls.every(([u]) => u === '/api/config')).toBe(true)
    }
  })
})

describe('from a video', () => {
  it('asks for a link or file first', async () => {
    const { fetchMock } = await boot()
    $('btn-transcribe').click()
    expect($('error-box').textContent).toContain('Paste a video link')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('uploads a file, polls the job and opens the recipe', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    const { fetchMock } = await boot({
      'POST /api/transcribe': reply({ jobId: 'j1' }),
      '/api/jobs/j1': [
        reply({ status: 'running' }),
        reply(null, { status: 503 }),
        reply({ status: 'odd' }),
        reply({ status: 'done', recipe: { name: 'Reel', recipeInstructions: ['a', null] } }),
      ],
    })
    Object.defineProperty($('video-input'), 'files', {
      value: [new File(['x'], 'v.mp4')],
      configurable: true,
    })
    $('btn-transcribe').click()
    await vi.advanceTimersByTimeAsync(0)
    expect(visible('panel-transcribing')).toBe(true)
    expect(JSON.parse(localStorage.getItem('mealie.pendingJob')).id).toBe('j1')
    expect(fetchMock.mock.calls.find(([u]) => u === '/api/transcribe')[1].body).toBeInstanceOf(FormData)
    await vi.advanceTimersByTimeAsync(65000)
    expect(visible('panel-review')).toBe(true)
    expect($('rv-name').value).toBe('Reel')
    expect($('rv-steps').querySelectorAll('textarea')[1].value).toBe('')
    expect(localStorage.getItem('mealie.pendingJob')).toBeNull()
  })

  it('posts a link, and a job error shows its message and detail', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] })
    const { fetchMock } = await boot({
      'POST /api/transcribe-url': reply({ jobId: 'j2' }),
      '/api/jobs/j2': reply({ status: 'error', error: 'Private post', detail: 'yt-dlp: login' }),
    })
    type('video-url-input', 'https://fb/reel')
    key('video-url-input', 'Enter')
    await vi.advanceTimersByTimeAsync(3000)
    expect(bodyOf(fetchMock, '/api/transcribe-url')).toEqual({ url: 'https://fb/reel' })
    expect(visible('panel-idle')).toBe(true)
    expect($('error-box').textContent).toContain('Private post')
    expect($('error-box').textContent).toContain('yt-dlp: login')
    expect(localStorage.getItem('mealie.pendingJob')).toBeNull()
  })

  it('a refused start shows the fallback', async () => {
    await boot({ 'POST /api/transcribe-url': reply(new Error('x'), { status: 500 }) })
    type('video-url-input', 'https://fb/reel')
    $('btn-transcribe').click()
    await flush()
    expect($('error-box').textContent).toContain("couldn't start on that video")
  })

  it('a lost job (404) gives up and forgets it', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] })
    await boot({
      'POST /api/transcribe-url': reply({ jobId: 'j3' }),
      '/api/jobs/j3': reply(null, { status: 404 }),
    })
    type('video-url-input', 'https://fb/reel')
    $('btn-transcribe').click()
    await vi.advanceTimersByTimeAsync(3000)
    expect($('error-box').textContent).toContain('That recipe was lost')
    expect(localStorage.getItem('mealie.pendingJob')).toBeNull()
  })

  it('ten failed polls while visible keep the job for a reload; hidden failures do not count', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] })
    let hidden = true
    Object.defineProperty(document, 'hidden', { get: () => hidden, configurable: true })
    await boot({
      'POST /api/transcribe-url': reply({ jobId: 'j4' }),
      '/api/jobs/j4': [new Error('offline')],
    })
    type('video-url-input', 'https://fb/reel')
    $('btn-transcribe').click()
    await vi.advanceTimersByTimeAsync(3000 * 12)
    expect(visible('panel-transcribing')).toBe(true) // hidden: never gives up
    hidden = false
    document.dispatchEvent(new Event('visibilitychange')) // polls at once
    await vi.advanceTimersByTimeAsync(3000 * 10)
    expect(visible('panel-idle')).toBe(true)
    expect($('error-box').textContent).toContain('lost touch')
    expect(JSON.parse(localStorage.getItem('mealie.pendingJob')).id).toBe('j4')
    document.dispatchEvent(new Event('visibilitychange')) // no poll running: nothing happens
    delete document.hidden
  })

  it('resumes a pending job on load', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] })
    localStorage.setItem('mealie.pendingJob', JSON.stringify({ id: 'j5', started: Date.now() + 5000 }))
    await boot({ '/api/jobs/j5': reply({ status: 'done', recipe: { name: 'Back' } }) })
    expect(visible('panel-transcribing')).toBe(true)
    expect($('transcribing-elapsed').textContent).toBe('0:00 so far')
    await vi.advanceTimersByTimeAsync(3000)
    expect($('rv-name').value).toBe('Back')
  })
})

describe('review form', () => {
  async function review(recipe = RECIPE, routes = {}) {
    localStorage.setItem('mealie.draft', JSON.stringify(recipe))
    const booted = await boot(routes)
    expect(visible('panel-review')).toBe(true)
    return booted
  }
  const draft = () => JSON.parse(localStorage.getItem('mealie.draft'))

  it('edits fields, ingredients, steps and tips into the draft', async () => {
    const { app } = await review()
    type('rv-name', 'New\nname')
    expect($('rv-name').value).toBe('New name')
    expect(key('rv-name', 'Enter').defaultPrevented).toBe(true)
    expect(key('rv-name', 'a').defaultPrevented).toBe(false)
    type('rv-desc', 'd')
    type('rv-yield', '2')
    const ing = $('rv-ingredients').querySelector('input')
    ing.value = '2 lb pasta'
    ing.dispatchEvent(new Event('input', { bubbles: true }))
    const step = $('rv-steps').querySelector('textarea')
    step.value = 'Boil hard'
    step.dispatchEvent(new Event('input', { bubbles: true }))
    const tip = $('rv-notes').querySelector('textarea')
    tip.value = 'More salt'
    tip.dispatchEvent(new Event('input', { bubbles: true }))
    expect(draft()).toMatchObject({
      name: 'New name',
      description: 'd',
      recipeYield: '2',
      recipeIngredient: ['2 lb pasta', '<b>salt</b>'],
    })
    expect(draft().recipeInstructions[0].text).toBe('Boil hard')
    expect(app.currentState().recipe.notes[0].text).toBe('More salt')
  })

  it('adds and removes rows', async () => {
    await review()
    $('btn-add-ingredient').click()
    expect(document.activeElement).toBe($('rv-ingredients').querySelectorAll('input')[2])
    $('btn-add-step').click()
    expect(document.activeElement).toBe($('rv-steps').querySelectorAll('textarea')[2])
    $('rv-ingredients').querySelector('[data-remove]').click()
    expect(draft().recipeIngredient).toEqual(['<b>salt</b>', ''])
    $('rv-steps').querySelectorAll('[data-remove]')[2].click()
    expect(draft().recipeInstructions).toHaveLength(2)
    $('rv-notes').querySelector('[data-remove]').click()
    $('rv-notes').querySelector('[data-remove]').click()
    expect(visible('rv-notes-card')).toBe(false)
    $('rv-steps').querySelector('.num').click() // not a remove button: nothing happens
    expect(draft().recipeInstructions).toHaveLength(2)
  })

  it('Advanced shows the JSON, applies valid edits and ignores bad ones', async () => {
    await review()
    $('btn-advanced').click()
    expect(visible('advanced')).toBe(true)
    expect($('btn-advanced').textContent).toBe('Advanced ▴')
    expect(JSON.parse($('json-editor').value).name).toBe('Pasta')
    type('rv-desc', 'synced') // form edits update the JSON while it is open
    expect(JSON.parse($('json-editor').value).description).toBe('synced')

    $('json-editor').focus()
    type('json-editor', '{"name":"From JSON"}')
    expect($('rv-name').value).toBe('From JSON')
    expect(draft().recipeIngredient).toEqual([])
    type('rv-yield', '3') // editor focused: its text is left alone
    expect($('json-editor').value).toBe('{"name":"From JSON"}')
    type('json-editor', '[1]')
    type('json-editor', 'null')
    type('json-editor', '{oops')
    expect($('rv-name').value).toBe('From JSON')

    $('btn-advanced').click()
    expect(visible('advanced')).toBe(false)
    expect($('btn-advanced').textContent).toBe('Advanced ▾')
  })

  it('save refuses a JSON typo and a missing name', async () => {
    const { fetchMock } = await review()
    $('btn-advanced').click()
    $('json-editor').value = '{oops'
    $('btn-save').click()
    expect($('review-error').textContent).toContain('typo')
    $('btn-advanced').click()
    type('rv-name', '  ')
    $('btn-save').click()
    expect($('review-error').textContent).toContain('give the recipe a name')
    expect(document.activeElement).toBe($('rv-name'))
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('saves (with the Advanced view open) and reports a renamed recipe', async () => {
    const { fetchMock } = await review(RECIPE, {
      'POST /api/save': reply({ slug: 'pasta-2', name: 'Pasta (2)' }),
    })
    $('btn-advanced').click()
    $('btn-save').click()
    expect($('btn-save').textContent).toBe('Saving…')
    expect($('btn-save').disabled).toBe(true)
    await flush()
    const sent = bodyOf(fetchMock, '/api/save')
    expect(sent.recipeInstructions.map(s => s.id)).toEqual(['1', '2'])
    expect(visible('panel-saved')).toBe(true)
    expect($('saved-sub').textContent).toContain('saved as Pasta (2)')
    expect($('saved-sub').innerHTML).toContain('<strong>Pasta</strong>')
    expect(localStorage.getItem('mealie.draft')).toBeNull()
  })

  it('a save under the asked-for name says so', async () => {
    await review(RECIPE, { 'POST /api/save': reply({ slug: 'pasta' }) })
    $('btn-save').click()
    await flush()
    expect($('saved-sub').textContent).toBe('Pasta is now in your cookbook.')
  })

  it('a failed save keeps the form and re-enables the buttons', async () => {
    await review(RECIPE, { 'POST /api/save': reply({ error: 'Cookbook down' }, { status: 500 }) })
    $('btn-save').click()
    await flush()
    expect(visible('panel-review')).toBe(true)
    expect($('review-error').textContent).toContain('Cookbook down')
    expect($('btn-save').disabled).toBe(false)
    expect($('btn-save').textContent).toBe('✓ Save to my cookbook')
    expect($('btn-reset-review').disabled).toBe(false)
  })

  it('a non-object draft is ignored on load', async () => {
    localStorage.setItem('mealie.draft', '"text"')
    await boot()
    expect(visible('panel-idle')).toBe(true)
  })
})

describe('pictures and starting over', () => {
  async function saved(imageReply, recipe = RECIPE) {
    localStorage.setItem('mealie.draft', JSON.stringify(recipe))
    const booted = await boot({ 'POST /api/save': reply({ slug: 'pasta' }), 'POST /api/image': imageReply })
    $('btn-save').click()
    await flush()
    return booted
  }

  it('adds a picture', async () => {
    const { fetchMock } = await saved(reply({ success: true }))
    $('btn-gen-image').click()
    expect($('btn-gen-image').disabled).toBe(true)
    await flush()
    expect(bodyOf(fetchMock, '/api/image')).toEqual({ slug: 'pasta', name: 'Pasta', description: 'Creamy' })
    expect($('btn-gen-image').textContent).toBe('✓ Picture added')
  })

  it('a failed picture can be retried', async () => {
    await saved(reply({ error: 'Flux down' }, { status: 500 }), { name: 'Plain' })
    $('btn-gen-image').click()
    await flush()
    expect($('btn-gen-image').disabled).toBe(false)
    expect($('image-error').textContent).toContain('Flux down')
  })

  it('a picture after a website import sends empty name and description', async () => {
    const { fetchMock } = await boot({
      'POST /api/import-url': reply({ slug: 'soup' }),
      'POST /api/image': reply({}),
    })
    type('url-input', 'https://site/soup')
    $('btn-import').click()
    await flush()
    $('btn-gen-image').click()
    await flush()
    expect(bodyOf(fetchMock, '/api/image')).toEqual({ slug: 'soup', name: '', description: '' })
  })

  it('start over from the review asks first, then clears everything but the prompt', async () => {
    await boot({ 'POST /api/generate': reply({ name: 'P' }) })
    $('prompt-input').value = 'pasta'
    $('btn-generate').click()
    await flush()
    $('btn-advanced').click()
    vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    $('btn-reset-review').click()
    expect(visible('panel-review')).toBe(true)
    $('btn-reset-review').click()
    expect(visible('panel-idle')).toBe(true)
    expect(visible('advanced')).toBe(false)
    expect($('prompt-input').value).toBe('pasta')
    expect(localStorage.getItem('mealie.draft')).toBeNull()
  })

  it('"Add another" after saving starts over without asking', async () => {
    await saved(reply({}))
    const confirm = vi.spyOn(window, 'confirm')
    $('btn-add-another').click()
    expect(confirm).not.toHaveBeenCalled()
    expect(visible('panel-idle')).toBe(true)
    expect($('prompt-input').value).toBe('')
  })
})
