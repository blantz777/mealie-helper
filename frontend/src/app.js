// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

// Recipe Helper page: three ways in (a video, a recipe website or a PDF of one, a description), a
// review form, and saving to the Mealie cookbook. The Share shortcut is a fourth: it sends a page
// to /api/import-page itself and opens this page with ?job=<id> to wait for the recipe. Every call goes to this service's own /api; the page never talks
// to the router or Mealie directly (the "Open in Mealie" link is a plain link).

// Saved in the browser so a locked phone or reloaded page can carry on.
export const PENDING_KEY = 'mealie.pendingJob'
export const DRAFT_KEY = 'mealie.draft'
// Fields the review form doesn't show and that shouldn't be saved as fact.
const DROP_FIELDS = ['nutrition', 'tags', 'recipeCategory']
const PANELS = ['idle', 'generating', 'importing', 'reading', 'transcribing', 'review', 'saved']
const SAVE_LABEL = '✓ Save to my cookbook'
const IMAGE_LABEL = '🎨 Add a picture'
const IMPORT_LABEL = 'Save to my cookbook'
const PDF_LABEL = 'Get the recipe'
// Polling: every 3 s; give up after 10 failed polls in a row while the page is visible.
export const POLL_MS = 3000
const MAX_FAILURES = 10

const blankState = () => ({ recipe: null, savedSlug: '', savedName: '', originalPrompt: '' })
let state = blankState()
let mealieUrl = ''
let wakePoll = null

// ── Helpers ──────────────────────────────────────────────────────────────────

const el = id => document.getElementById(id)
const show = id => el(id).classList.remove('hidden')
const hide = id => el(id).classList.add('hidden')
const isHidden = id => el(id).classList.contains('hidden')

export function isValidUrl(s) {
  try {
    const u = new URL(s)
    return u.protocol === 'http:' || u.protocol === 'https:'
  } catch {
    return false
  }
}

export function escHtml(s) {
  return String(s)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;')
    .replace(/>/g, '&gt;').replace(/"/g, '&quot;')
}

export function formatDuration(iso) {
  if (!iso) return ''
  const m = String(iso).match(/PT(?:(\d+)H)?(?:(\d+)M)?/)
  if (!m || (!m[1] && !m[2])) return ''
  return ((m[1] ? `${m[1]}h ` : '') + (m[2] ? `${m[2]}m` : '')).trim()
}

export function store(key, value) {
  try {
    if (value === null) localStorage.removeItem(key)
    else localStorage.setItem(key, JSON.stringify(value))
  } catch { /* private browsing: resume just won't work */ }
}

export function load(key) {
  try { return JSON.parse(localStorage.getItem(key)) } catch { return null }
}

/** Error from a failed API response: plain message plus technical detail for "Details". */
export async function apiError(res, fallback) {
  try {
    const body = await res.json()
    const err = new Error(body.error || fallback)
    err.detail = body.detail
    return err
  } catch {
    return new Error(fallback)
  }
}

function showError(boxId, e) {
  const box = el(boxId)
  box.innerHTML = '⚠ ' + escHtml(e.message || 'Something went wrong. Please try again.')
  if (e.detail) {
    box.innerHTML += `<details><summary>Details</summary><pre>${escHtml(e.detail)}</pre></details>`
  }
  show(boxId)
}

function postJson(path, body) {
  return fetch(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
}

// ── Panels and tabs ──────────────────────────────────────────────────────────

function showPanel(name) {
  PANELS.forEach(p => hide(`panel-${p}`))
  show(`panel-${name}`)
  window.scrollTo(0, 0)
}

export function setMode(mode) {
  ['video', 'url', 'ai'].forEach(m => {
    el(`tab-${m}`).classList.toggle('active', m === mode)
    el(`mode-${m}`).classList.toggle('hidden', m !== mode)
  })
}

function failToStart(e) {
  showPanel('idle')
  showError('error-box', e)
}

// ── Describe one ─────────────────────────────────────────────────────────────

export async function generate() {
  const prompt = el('prompt-input').value.trim()
  if (!prompt) return
  state.originalPrompt = prompt
  hide('error-box')
  showPanel('generating')
  try {
    const res = await postJson('/api/generate', { prompt })
    if (!res.ok) throw await apiError(res, "We couldn't create that recipe. Please try again.")
    openReview(await res.json())
  } catch (e) {
    failToStart(e)
  }
}

// ── From a website ───────────────────────────────────────────────────────────

export async function importUrl() {
  if (el('pdf-input').files[0]) return importPdf()
  const url = el('url-input').value.trim()
  if (!isValidUrl(url)) return
  hide('error-box')
  showPanel('importing')
  try {
    const res = await postJson('/api/import-url', { url })
    if (!res.ok) throw await apiError(res, "Your cookbook couldn't read a recipe from that page.")
    const data = await res.json()
    state.savedSlug = data.slug
    state.recipe = null
    renderSaved('', data.slug)
    showPanel('saved')
  } catch (e) {
    failToStart(e)
  }
}

// A PDF of the page (for sites that need a sign-in): the server reads it as a job, then review.
async function importPdf() {
  hide('error-box')
  showPanel('reading')
  try {
    const formData = new FormData()
    formData.append('file', el('pdf-input').files[0])
    const res = await fetch('/api/import-pdf', { method: 'POST', body: formData })
    if (!res.ok) throw await apiError(res, "We couldn't start on that PDF. Please try again.")
    const { jobId } = await res.json()
    const pending = { id: jobId, started: Date.now(), kind: 'doc' }
    store(PENDING_KEY, pending)
    await finishJob(pending)
  } catch (e) {
    failToStart(e)
  }
}

// ── From a video ─────────────────────────────────────────────────────────────

export async function transcribeVideo() {
  const videoUrl = el('video-url-input').value.trim()
  const file = el('video-input').files[0]
  if (!file && !isValidUrl(videoUrl)) {
    showError('error-box', new Error('Paste a video link, or choose a video, first.'))
    return
  }
  hide('error-box')
  showPanel('transcribing')
  try {
    let res
    if (file) {
      const formData = new FormData()
      formData.append('file', file)
      res = await fetch('/api/transcribe', { method: 'POST', body: formData })
    } else {
      res = await postJson('/api/transcribe-url', { url: videoUrl })
    }
    if (!res.ok) throw await apiError(res, "We couldn't start on that video. Please try again.")
    const { jobId } = await res.json()
    const pending = { id: jobId, started: Date.now() }
    store(PENDING_KEY, pending)
    await finishJob(pending)
  } catch (e) {
    failToStart(e)
  }
}

async function finishJob(pending) {
  try {
    const recipe = await waitForJob(pending)
    store(PENDING_KEY, null)
    openReview(recipe)
  } catch (e) {
    if (!e.keepPending) store(PENDING_KEY, null)
    failToStart(e)
  }
}

// A job is a video ('transcribing' panel) or a PDF or shared page (kind 'doc', 'reading' panel).
const jobPanel = pending => (pending.kind === 'doc' ? 'reading' : 'transcribing')

// The server runs videos, PDFs and shared pages as a job; poll it. While the phone is locked the browser pauses us, so
// failures only count while the page is visible, and coming back polls straight away.
function onVisible() {
  if (!document.hidden && wakePoll) wakePoll()
}

function sleep(ms) {
  return new Promise(resolve => {
    const t = setTimeout(resolve, ms)
    wakePoll = () => { clearTimeout(t); resolve() }
  })
}

async function waitForJob(pending) {
  let failures = 0
  const tick = () => {
    const secs = Math.max(0, Math.round((Date.now() - pending.started) / 1000))
    el(`${jobPanel(pending)}-elapsed`).textContent =
      `${Math.floor(secs / 60)}:${String(secs % 60).padStart(2, '0')} so far`
  }
  tick()
  const timer = setInterval(tick, 1000)
  try {
    while (true) {
      await sleep(POLL_MS)
      let res
      try {
        res = await fetch(`/api/jobs/${pending.id}`, { cache: 'no-store' })
      } catch {
        if (!document.hidden && ++failures >= MAX_FAILURES) {
          const err = new Error(
            'We lost touch with the recipe helper. Check your Wi-Fi, then reload this page. ' +
            'Your recipe will carry on where it left off.')
          err.keepPending = true
          throw err
        }
        continue
      }
      failures = 0
      if (res.status === 404) {
        throw new Error('That recipe was lost (the helper may have restarted). Please try again.')
      }
      if (!res.ok) continue
      const job = await res.json()
      if (job.status === 'done') return job.recipe
      if (job.status === 'error') {
        const err = new Error(job.error)
        err.detail = job.detail
        throw err
      }
    }
  } finally {
    clearInterval(timer)
    wakePoll = null
  }
}

// ── Review form ──────────────────────────────────────────────────────────────

export function openReview(recipe) {
  if (!recipe || typeof recipe !== 'object' || Array.isArray(recipe)) recipe = { name: '' }
  DROP_FIELDS.forEach(f => delete recipe[f])
  if (!Array.isArray(recipe.recipeIngredient)) recipe.recipeIngredient = []
  if (!Array.isArray(recipe.recipeInstructions)) recipe.recipeInstructions = []
  recipe.recipeInstructions = recipe.recipeInstructions.map(s =>
    s && typeof s === 'object' ? s : { type: 'HowToStep', text: String(s ?? '') })
  state.recipe = recipe
  saveDraft()
  hide('review-error')
  el('btn-save').disabled = false
  el('btn-reset-review').disabled = false
  el('btn-save').textContent = SAVE_LABEL
  renderForm()
  showPanel('review')
}

function saveDraft() {
  store(DRAFT_KEY, state.recipe)
  if (!isHidden('advanced')) syncJson()
}

function setField(key, value) {
  state.recipe[key] = value
  saveDraft()
}

function renderForm() {
  const r = state.recipe
  el('rv-name').value = r.name || ''
  el('rv-desc').value = r.description || ''
  el('rv-yield').value = r.recipeYield || ''

  const chips = []
  if (formatDuration(r.prepTime)) chips.push(`⏱ Prep ${formatDuration(r.prepTime)}`)
  if (formatDuration(r.performTime)) chips.push(`🔥 Cook ${formatDuration(r.performTime)}`)
  if (formatDuration(r.totalTime)) chips.push(`⏰ Total ${formatDuration(r.totalTime)}`)
  el('rv-chips').innerHTML = chips.map(c => `<span class="chip">${c}</span>`).join('')

  if (r.orgURL && isValidUrl(r.orgURL)) {
    const host = new URL(r.orgURL).hostname.replace(/^(www|m)\./, '')
    el('rv-source').innerHTML =
      `From: <a href="${escHtml(r.orgURL)}" target="_blank" rel="noreferrer">${escHtml(host)}</a>`
    show('rv-source')
  } else {
    hide('rv-source')
  }

  renderIngredients()
  renderSteps()
  renderNotes()
}

function removeButton(field, i, label) {
  return `<button class="remove" aria-label="Remove ${label}" data-remove="${field}" data-index="${i}">✕</button>`
}

function renderIngredients() {
  el('rv-ingredients').innerHTML = state.recipe.recipeIngredient.map((ing, i) => `
    <div class="row">
      <input type="text" value="${escHtml(ing)}" aria-label="Ingredient ${i + 1}" data-index="${i}" />
      ${removeButton('recipeIngredient', i, 'ingredient')}
    </div>`).join('')
}

function renderSteps() {
  el('rv-steps').innerHTML = state.recipe.recipeInstructions.map((step, i) => `
    <div class="row">
      <div class="num">${i + 1}</div>
      <textarea aria-label="Step ${i + 1}" data-index="${i}">${escHtml(step.text || '')}</textarea>
      ${removeButton('recipeInstructions', i, 'step')}
    </div>`).join('')
}

function renderNotes() {
  const notes = Array.isArray(state.recipe.notes) ? state.recipe.notes : []
  if (!notes.length) { hide('rv-notes-card'); return }
  el('rv-notes').innerHTML = notes.map((n, i) => `
    <div class="note">
      ${n.title ? `<div class="note-title">${escHtml(n.title)}</div>` : ''}
      <div class="row">
        <textarea aria-label="Tip ${i + 1}" data-index="${i}">${escHtml(n.text || '')}</textarea>
        ${removeButton('notes', i, 'tip')}
      </div>
    </div>`).join('')
  show('rv-notes-card')
}

function removeAt(field, i) {
  state.recipe[field].splice(i, 1)
  saveDraft()
  renderForm()
}

function addIngredient() {
  state.recipe.recipeIngredient.push('')
  saveDraft()
  renderIngredients()
  const inputs = el('rv-ingredients').querySelectorAll('input')
  inputs[inputs.length - 1].focus()
}

function addStep() {
  state.recipe.recipeInstructions.push({ type: 'HowToStep', text: '' })
  saveDraft()
  renderSteps()
  const boxes = el('rv-steps').querySelectorAll('textarea')
  boxes[boxes.length - 1].focus()
}

// One delegated listener per list: typing edits the item, ✕ removes it.
function wireList(id, onEdit) {
  el(id).addEventListener('input', e => {
    onEdit(Number(e.target.dataset.index), e.target.value)
    saveDraft()
  })
  el(id).addEventListener('click', e => {
    const btn = e.target.closest('[data-remove]')
    if (btn) removeAt(btn.dataset.remove, Number(btn.dataset.index))
  })
}

// ── Advanced (raw JSON) ──────────────────────────────────────────────────────

function toggleAdvanced() {
  const open = el('advanced').classList.toggle('hidden') === false
  el('btn-advanced').textContent = open ? 'Advanced ▴' : 'Advanced ▾'
  if (open) syncJson()
}

function syncJson() {
  if (document.activeElement !== el('json-editor')) {
    el('json-editor').value = JSON.stringify(state.recipe, null, 2)
  }
}

function onJsonInput() {
  try {
    const parsed = JSON.parse(el('json-editor').value)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return
    if (!Array.isArray(parsed.recipeIngredient)) parsed.recipeIngredient = []
    if (!Array.isArray(parsed.recipeInstructions)) parsed.recipeInstructions = []
    state.recipe = parsed
    store(DRAFT_KEY, parsed)
    renderForm()
  } catch { /* ignore invalid JSON while typing */ }
}

// ── Save ─────────────────────────────────────────────────────────────────────

export function cleanedRecipe(recipe) {
  const r = JSON.parse(JSON.stringify(recipe))
  r.name = (r.name || '').trim()
  r.recipeIngredient = r.recipeIngredient.map(s => String(s).trim()).filter(Boolean)
  r.recipeInstructions = r.recipeInstructions
    .filter(s => s && String(s.text || '').trim())
    .map((s, i) => ({ ...s, id: String(i + 1), type: 'HowToStep', text: String(s.text).trim() }))
  if (Array.isArray(r.notes)) r.notes = r.notes.filter(n => n && String(n.text || '').trim())
  return r
}

function setSaving(saving) {
  el('btn-save').textContent = saving ? 'Saving…' : SAVE_LABEL
  el('btn-save').disabled = saving
  el('btn-reset-review').disabled = saving
}

export async function save() {
  hide('review-error')
  if (!isHidden('advanced')) {
    try { JSON.parse(el('json-editor').value) } catch {
      showError('review-error', new Error('The Advanced JSON has a typo, so nothing was saved.'))
      return
    }
  }
  const recipe = cleanedRecipe(state.recipe)
  if (!recipe.name) {
    showError('review-error', new Error('Please give the recipe a name before saving.'))
    el('rv-name').focus()
    return
  }
  setSaving(true)
  try {
    const res = await postJson('/api/save', recipe)
    if (!res.ok) throw await apiError(res, "We couldn't save to your cookbook. Please try again.")
    const data = await res.json()
    state.recipe = recipe
    state.savedSlug = data.slug
    state.savedName = data.name || recipe.name
    store(DRAFT_KEY, null)
    renderSaved(recipe.name, data.slug, state.savedName)
    showPanel('saved')
  } catch (e) {
    setSaving(false)
    showError('review-error', e)
    window.scrollTo(0, 0)
  }
}

function renderSaved(requestedName, slug, savedName) {
  hide('image-error')
  if (savedName && savedName !== requestedName) {
    el('saved-sub').innerHTML =
      `You already had a recipe called <strong>${escHtml(requestedName)}</strong>, so this one was ` +
      `saved as <strong>${escHtml(savedName)}</strong>. Your old one wasn't changed.`
  } else if (requestedName) {
    el('saved-sub').innerHTML = `<strong>${escHtml(requestedName)}</strong> is now in your cookbook.`
  } else {
    el('saved-sub').textContent = 'The recipe is now in your cookbook.'
  }
  if (slug) {
    if (mealieUrl) {
      el('saved-link').href = `${mealieUrl}/g/home/r/${encodeURIComponent(slug)}`
      show('saved-link')
    } else {
      hide('saved-link')
    }
    el('btn-gen-image').disabled = false
    el('btn-gen-image').textContent = IMAGE_LABEL
    show('btn-gen-image')
  } else {
    hide('saved-link')
    hide('btn-gen-image')
  }
}

export async function generateImage() {
  const btn = el('btn-gen-image')
  btn.disabled = true
  btn.textContent = 'Drawing… (about a minute)'
  hide('image-error')
  try {
    const res = await postJson('/api/image', {
      slug: state.savedSlug,
      name: state.savedName || state.recipe?.name || '',
      description: state.recipe?.description || '',
    })
    if (!res.ok) throw await apiError(res, "We couldn't make a picture this time. You can try again.")
    btn.textContent = '✓ Picture added'
  } catch (e) {
    btn.disabled = false
    btn.textContent = IMAGE_LABEL
    showError('image-error', e)
  }
}

// ── Start over ───────────────────────────────────────────────────────────────

export function startOver() {
  if (!isHidden('panel-review') && !window.confirm('Throw away this recipe and start over?')) {
    return
  }
  store(DRAFT_KEY, null)
  const prevPrompt = state.originalPrompt
  state = blankState()
  el('prompt-input').value = prevPrompt
  el('url-input').value = ''
  el('video-url-input').value = ''
  el('video-input').value = ''
  el('pdf-input').value = ''
  updateFilePick()
  updatePdfPick()
  hide('error-box')
  if (!isHidden('advanced')) toggleAdvanced()
  showPanel('idle')
}

// ── Inputs ───────────────────────────────────────────────────────────────────

function updateFilePick() {
  const file = el('video-input').files[0]
  el('file-pick').classList.toggle('chosen', !!file)
  el('file-pick-label').textContent = file ? `🎥 ${file.name}` : '📁 Choose a video from this device'
}

function updatePdfPick() {
  const file = el('pdf-input').files[0]
  el('pdf-pick').classList.toggle('chosen', !!file)
  el('pdf-pick-label').textContent = file ? `📄 ${file.name}` : '📄 Choose a PDF of the recipe'
  el('btn-import').textContent = file ? PDF_LABEL : IMPORT_LABEL
  el('btn-import').disabled = !file && !isValidUrl(el('url-input').value.trim())
}

function watchUrl(id, onEnter) {
  el(id).addEventListener('input', () => {
    const v = el(id).value.trim()
    el(id).classList.toggle('invalid', !!v && !isValidUrl(v))
    if (id === 'video-url-input' && v) { el('video-input').value = ''; updateFilePick() }
    if (id === 'url-input') {
      if (v) el('pdf-input').value = ''
      updatePdfPick()
    }
  })
  el(id).addEventListener('keydown', e => {
    if (e.key === 'Enter' && isValidUrl(el(id).value.trim())) onEnter()
  })
}

/** Reads the Mealie address for the "Open in Mealie" link; the link is hidden without it. */
async function loadConfig() {
  try {
    const res = await fetch('/api/config')
    if (res.ok) mealieUrl = ((await res.json()).mealieUrl || '').replace(/\/+$/, '')
  } catch { /* no link, everything else still works */ }
}

function wire() {
  ['video', 'url', 'ai'].forEach(m => el(`tab-${m}`).addEventListener('click', () => setMode(m)))
  el('btn-transcribe').addEventListener('click', transcribeVideo)
  el('btn-import').addEventListener('click', importUrl)
  el('btn-generate').addEventListener('click', generate)
  el('btn-add-ingredient').addEventListener('click', addIngredient)
  el('btn-add-step').addEventListener('click', addStep)
  el('btn-reset-review').addEventListener('click', startOver)
  el('btn-add-another').addEventListener('click', startOver)
  el('btn-save').addEventListener('click', save)
  el('btn-advanced').addEventListener('click', toggleAdvanced)
  el('btn-gen-image').addEventListener('click', generateImage)

  el('rv-name').addEventListener('keydown', e => { if (e.key === 'Enter') e.preventDefault() })
  el('rv-name').addEventListener('input', () => {
    el('rv-name').value = el('rv-name').value.replace(/\n/g, ' ')
    setField('name', el('rv-name').value)
  })
  el('rv-desc').addEventListener('input', () => setField('description', el('rv-desc').value))
  el('rv-yield').addEventListener('input', () => setField('recipeYield', el('rv-yield').value))
  wireList('rv-ingredients', (i, v) => { state.recipe.recipeIngredient[i] = v })
  wireList('rv-steps', (i, v) => { state.recipe.recipeInstructions[i].text = v })
  wireList('rv-notes', (i, v) => { state.recipe.notes[i].text = v })
  el('json-editor').addEventListener('input', onJsonInput)

  el('video-input').addEventListener('change', () => {
    updateFilePick()
    if (el('video-input').files[0]) el('video-url-input').value = ''
  })
  el('pdf-input').addEventListener('change', () => {
    if (el('pdf-input').files[0]) {
      el('url-input').value = ''
      el('url-input').classList.remove('invalid')
    }
    updatePdfPick()
  })
  watchUrl('video-url-input', transcribeVideo)
  watchUrl('url-input', importUrl)
  el('prompt-input').addEventListener('keydown', e => {
    if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) generate()
  })
  document.addEventListener('visibilitychange', onVisible)
}

/**
 * The job named in the address (?job=<id>, how a Share shortcut hands over what it sent), as a
 * pending job; the address is tidied so a reload doesn't start waiting on it again.
 */
function jobFromAddress() {
  const params = new URLSearchParams(window.location.search)
  const id = params.get('job')
  if (!id || !/^[\w-]{1,64}$/.test(id)) return null
  window.history.replaceState(null, '', window.location.pathname)
  // &kind=video: a video the shortcut shared, which waits on the video panel.
  const pending = { id, started: Date.now(), kind: params.get('kind') === 'video' ? 'video' : 'doc' }
  store(PENDING_KEY, pending)
  return pending
}

/**
 * Wires the page, then carries on with a running job or an unsaved draft.
 *
 * @returns {Promise<void>} resolves once the config is loaded (a resumed job keeps running)
 */
export async function start() {
  wire()
  el('btn-import').disabled = true
  const pending = jobFromAddress() || load(PENDING_KEY)
  const draft = load(DRAFT_KEY)
  if (pending && pending.id) {
    showPanel(jobPanel(pending))
    finishJob(pending)
  } else if (draft && typeof draft === 'object') {
    openReview(draft)
  }
  await loadConfig()
}

/** For tests: the current recipe state. */
export const currentState = () => state
