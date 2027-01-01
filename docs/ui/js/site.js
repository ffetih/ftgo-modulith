// on a phone the list of pages would be in front of every text
const menu = document.querySelector('.menu')
if (menu && matchMedia('(max-width: 60rem)').matches) menu.open = false

/** A diagram is text in the page: [.mermaid] before a literal block. */
function drawDiagrams() {
  document.querySelectorAll('.literalblock.mermaid').forEach((block) => {
    const figure = document.createElement('div')
    figure.className = 'diagram'
    figure.textContent = block.querySelector('pre').textContent
    block.replaceWith(figure)
  })
  const dark = matchMedia('(prefers-color-scheme: dark)').matches
  mermaid.initialize({ startOnLoad: false, securityLevel: 'strict', theme: dark ? 'dark' : 'neutral' })
  mermaid.run({ querySelector: '.diagram' })
}

// a wide table scrolls, and not the page
document.querySelectorAll('.doc table.tableblock').forEach((table) => {
  const box = document.createElement('div')
  box.className = 'scroll'
  table.replaceWith(box)
  box.append(table)
})

// On this page: only when there are at least three h2 headings
;(function buildToc() {
  const aside = document.querySelector('.toc')
  const nav = aside?.querySelector('nav')
  const columns = document.querySelector('.columns')
  const headings = [...document.querySelectorAll('.doc h2[id]')]
  if (!aside || !nav || !columns || headings.length < 3) return

  const title = document.createElement('p')
  title.className = 'toc-title'
  title.textContent = 'On this page'

  const list = document.createElement('ul')
  const linksById = new Map()

  let lockedId = null
  const mark = (id) => {
    for (const [key, link] of linksById) {
      if (key === id) link.setAttribute('aria-current', 'location')
      else link.removeAttribute('aria-current')
    }
  }

  for (const heading of headings) {
    // remove the # anchor link before reading text
    const clone = heading.cloneNode(true)
    clone.querySelectorAll('.anchor').forEach((node) => node.remove())

    const item = document.createElement('li')
    const link = document.createElement('a')
    link.href = `#${heading.id}`
    link.textContent = clone.textContent.trim()
    link.addEventListener('click', () => {
      lockedId = heading.id
      mark(heading.id)
    })
    item.append(link)
    list.append(item)
    linksById.set(heading.id, link)
  }

  nav.append(title, list)
  aside.hidden = false
  columns.classList.add('has-toc')

  const updateFromScroll = () => {
    if (lockedId) return
    const atBottom =
      window.scrollY > 0 &&
      window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 4
    if (atBottom) {
      mark(headings[headings.length - 1].id)
      return
    }
    const passed = headings.filter((h) => h.getBoundingClientRect().top <= 120)
    mark(passed.length ? passed[passed.length - 1].id : headings[0].id)
  }

  const releaseLock = () => {
    lockedId = null
  }
  window.addEventListener('wheel', releaseLock, { passive: true })
  window.addEventListener('touchmove', releaseLock, { passive: true })
  window.addEventListener('keydown', (event) => {
    if (['ArrowDown', 'ArrowUp', 'PageDown', 'PageUp', 'Home', 'End', ' '].includes(event.key)) {
      releaseLock()
    }
  })
  window.addEventListener('scroll', updateFromScroll, { passive: true })
  window.addEventListener('hashchange', () => {
    const id = decodeURIComponent(window.location.hash.slice(1))
    if (linksById.has(id)) {
      lockedId = id
      mark(id)
    }
  })

  const initialHash = decodeURIComponent(window.location.hash.slice(1))
  if (linksById.has(initialHash)) {
    lockedId = initialHash
    mark(initialHash)
  } else {
    updateFromScroll()
  }
})()

// Run after buildToc so .columns.has-toc has already set the final menu width
;(function scrollActiveMenu() {
  if (!menu || !menu.open || matchMedia('(max-width: 60rem)').matches) return
  const active = menu.querySelector('a[aria-current="page"]')
  if (!active || menu.scrollHeight <= menu.clientHeight) return
  const menuRect = menu.getBoundingClientRect()
  const activeRect = active.getBoundingClientRect()
  const relativeTop = activeRect.top - menuRect.top + menu.scrollTop
  menu.scrollTop = Math.max(0, relativeTop - menu.clientHeight / 2 + activeRect.height / 2)
})()

// Full-size picture dialog (also intercepts images that already have link=)
;(function buildLightbox() {
  const images = [...document.querySelectorAll('.doc .imageblock img')]
  if (!images.length) return

  const dialog = document.createElement('dialog')
  dialog.className = 'lightbox'
  dialog.setAttribute('aria-label', 'Full-size picture')

  const bar = document.createElement('div')
  bar.className = 'lightbox-bar'

  const caption = document.createElement('p')
  caption.className = 'lightbox-caption'

  const actions = document.createElement('div')
  actions.className = 'lightbox-actions'

  const zoomBtn = document.createElement('button')
  zoomBtn.type = 'button'
  zoomBtn.className = 'lightbox-btn'
  zoomBtn.hidden = true

  const closeBtn = document.createElement('button')
  closeBtn.type = 'button'
  closeBtn.className = 'lightbox-btn'
  closeBtn.textContent = 'Close'

  const stage = document.createElement('div')
  stage.className = 'lightbox-stage'

  const fullImg = document.createElement('img')
  stage.append(fullImg)
  actions.append(zoomBtn, closeBtn)
  bar.append(caption, actions)
  dialog.append(bar, stage)
  document.body.append(dialog)

  const phoneQuery = matchMedia('(max-width: 60rem)')
  let invoker = null
  let fitMode = true

  const applyMode = () => {
    dialog.classList.toggle('is-fit', fitMode)
    zoomBtn.textContent = fitMode ? 'Actual size' : 'Fit'
    stage.scrollTo(0, 0)
  }

  const updateZoomVisibility = () => {
    if (!dialog.open || !fullImg.naturalWidth) return
    const maxW = window.innerWidth - 48
    const maxH = window.innerHeight - 110
    const overflows = fullImg.naturalWidth > maxW || fullImg.naturalHeight > maxH
    zoomBtn.hidden = !overflows
  }

  fullImg.addEventListener('load', updateZoomVisibility)
  window.addEventListener('resize', updateZoomVisibility)

  zoomBtn.addEventListener('click', () => {
    fitMode = !fitMode
    applyMode()
  })

  const openDialog = (trigger, src, alt) => {
    invoker = trigger
    fitMode = !phoneQuery.matches
    zoomBtn.hidden = true
    fullImg.src = src
    fullImg.alt = alt
    caption.textContent = alt
    applyMode()
    dialog.showModal()
    if (fullImg.complete && fullImg.naturalWidth) updateZoomVisibility()
    closeBtn.focus()
  }

  closeBtn.addEventListener('click', () => dialog.close())

  // close when pressing and releasing outside the dialog box (safe while scrolling)
  let pressedOutside = false
  const isOutside = (event) => {
    const rect = dialog.getBoundingClientRect()
    return (
      event.clientX < rect.left ||
      event.clientX > rect.right ||
      event.clientY < rect.top ||
      event.clientY > rect.bottom
    )
  }
  dialog.addEventListener('pointerdown', (event) => {
    pressedOutside = isOutside(event)
  })
  dialog.addEventListener('pointerup', (event) => {
    if (pressedOutside && isOutside(event)) dialog.close()
  })

  dialog.addEventListener('close', () => {
    invoker?.focus()
    invoker = null
  })

  for (const img of images) {
    let link = img.closest('a.image')
    if (!link) {
      link = document.createElement('a')
      link.className = 'image'
      link.href = img.getAttribute('src') || ''
      img.replaceWith(link)
      link.append(img)
    }

    link.addEventListener('click', (event) => {
      if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
      event.preventDefault()
      openDialog(link, link.getAttribute('href') || img.src, img.alt || '')
    })
  }
})()

// Syntax highlighting and Copy button for source code blocks (never Mermaid)
;(function enhanceCodeBlocks() {
  const blocks = [...document.querySelectorAll('.doc .listingblock')]
  if (!blocks.length) return

  const announcer = document.createElement('div')
  announcer.className = 'sr-only'
  announcer.setAttribute('role', 'status')
  announcer.setAttribute('aria-live', 'polite')
  document.body.append(announcer)

  for (const block of blocks) {
    if (block.classList.contains('mermaid')) continue
    const content = block.querySelector(':scope > .content')
    const pre = content?.querySelector(':scope > pre')
    const code = pre?.querySelector(':scope > code')
    if (!content || !pre || !code) continue

    const rawCode = (code.textContent ?? '').replace(/\n$/, '')

    if (window.hljs) {
      const lang = code.dataset.lang
      if (lang && window.hljs.getLanguage(lang)) {
        window.hljs.highlightElement(code)
      }
    }

    const bar = document.createElement('div')
    bar.className = 'copy-bar'

    const button = document.createElement('button')
    button.type = 'button'
    button.className = 'copy-code'
    button.textContent = 'Copy'
    bar.append(button)

    let timer = null
    button.addEventListener('click', async () => {
      try {
        await navigator.clipboard.writeText(rawCode)
      } catch {
        const area = document.createElement('textarea')
        area.value = rawCode
        area.style.position = 'fixed'
        area.style.opacity = '0'
        document.body.append(area)
        area.select()
        document.execCommand('copy')
        area.remove()
      }
      button.textContent = 'Copied'
      announcer.textContent = 'Code copied'
      clearTimeout(timer)
      timer = setTimeout(() => {
        button.textContent = 'Copy'
        announcer.textContent = ''
      }, 2000)
    })

    content.append(bar)
  }
})()

// Local search powered by @antora/lunr-extension, loaded only on first open
;(function buildSearch() {
  const trigger = document.querySelector('.search-trigger')
  if (!trigger) return
  trigger.hidden = false

  const siteRoot = (document.body.dataset.siteRoot || '.').replace(/\/$/, '')
  const uiRoot = (document.body.dataset.uiRoot || './_').replace(/\/$/, '')

  const dialog = document.createElement('dialog')
  dialog.className = 'search-dialog'
  dialog.setAttribute('aria-label', 'Search documentation')

  const searchRegion = document.createElement('search')
  const form = document.createElement('form')
  form.className = 'search-form'

  const label = document.createElement('label')
  label.className = 'sr-only'
  label.htmlFor = 'docs-search-input'
  label.textContent = 'Search documentation'

  const input = document.createElement('input')
  input.id = 'docs-search-input'
  input.type = 'search'
  input.className = 'search-input'
  input.placeholder = 'Search documentation'
  input.autocomplete = 'off'

  const closeBtn = document.createElement('button')
  closeBtn.type = 'button'
  closeBtn.className = 'lightbox-btn'
  closeBtn.textContent = 'Close'

  form.append(label, input, closeBtn)
  searchRegion.append(form)

  const status = document.createElement('p')
  status.className = 'search-status'
  status.setAttribute('role', 'status')
  status.setAttribute('aria-live', 'polite')

  const list = document.createElement('ul')
  list.className = 'search-results'

  dialog.append(searchRegion, status, list)
  document.body.append(dialog)

  let invoker = null
  let indexPromise = null
  let searchEngine = null

  const loadScript = (src) =>
    new Promise((resolve, reject) => {
      const script = document.createElement('script')
      script.src = src
      script.onload = resolve
      script.onerror = () => reject(new Error(`Could not load ${src}`))
      document.head.append(script)
    })

  const ensureIndex = () => {
    if (searchEngine) return Promise.resolve(searchEngine)
    if (indexPromise) return indexPromise

    status.textContent = 'Loading search index…'
    indexPromise = new Promise((resolve, reject) => {
      window.antoraSearch = {
        initSearch(lunrLib, data) {
          searchEngine = {
            lunr: lunrLib,
            index: lunrLib.Index.load(data.index),
            documents: data.store.documents,
          }
          resolve(searchEngine)
        },
      }
      loadScript(`${uiRoot}/js/vendor/lunr.js`)
        .then(() => loadScript(`${siteRoot}/search-index.js`))
        .catch(reject)
    })
    return indexPromise
  }

  const makeHighlighted = (text, terms) => {
    const frag = document.createDocumentFragment()
    if (!text) return frag
    const escaped = terms.filter(Boolean).map((t) => t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'))
    if (!escaped.length) {
      frag.append(document.createTextNode(text))
      return frag
    }
    const pattern = new RegExp(`(${escaped.join('|')})`, 'gi')
    let last = 0
    for (const match of text.matchAll(pattern)) {
      const start = match.index ?? 0
      if (start > last) frag.append(document.createTextNode(text.slice(last, start)))
      const mark = document.createElement('mark')
      mark.textContent = match[0]
      frag.append(mark)
      last = start + match[0].length
    }
    if (last < text.length) frag.append(document.createTextNode(text.slice(last)))
    return frag
  }

  const makeSnippet = (text, terms) => {
    if (!text) return ''
    const lower = text.toLowerCase()
    let hit = -1
    for (const term of terms) {
      const pos = lower.indexOf(term.toLowerCase())
      if (pos !== -1 && (hit === -1 || pos < hit)) hit = pos
    }
    const start = hit > 40 ? hit - 40 : 0
    const end = Math.min(text.length, start + 140)
    return `${start > 0 ? '…' : ''}${text.slice(start, end).trim()}${end < text.length ? '…' : ''}`
  }

  const renderResults = (query) => {
    list.textContent = ''
    const clean = query.trim()
    if (!clean) {
      status.textContent = 'Type a word to search all pages.'
      return
    }
    if (!searchEngine) return

    const words = clean.split(/\s+/).filter(Boolean)
    let hits = []
    try {
      hits = searchEngine.index.query((q) => {
        for (const word of words) {
          const lower = word.toLowerCase()
          q.term(lower, { boost: 10 })
          q.term(lower, {
            wildcard: searchEngine.lunr.Query.wildcard.TRAILING,
            boost: 2,
          })
        }
      })
    } catch {
      hits = []
    }

    const seen = new Set()
    const items = []
    for (const hit of hits) {
      const [docId, titleId] = hit.ref.split('-')
      const doc = searchEngine.documents[docId]
      if (!doc) continue
      const section = titleId
        ? doc.titles?.find((entry) => String(entry.id) === titleId)
        : null
      const hash = section?.hash ? `#${section.hash}` : ''
      const href = `${siteRoot}${doc.url}${hash}`
      if (seen.has(docId)) continue
      seen.add(docId)
      items.push({ doc, section, href })
      if (items.length >= 12) break
    }

    if (!items.length) {
      status.textContent = `No results for "${clean}".`
      return
    }

    status.textContent = `${items.length} ${items.length === 1 ? 'result' : 'results'}`
    for (const { doc, section, href } of items) {
      const li = document.createElement('li')
      const link = document.createElement('a')
      link.href = href

      const pageTitle = document.createElement('span')
      pageTitle.className = 'search-result-title'
      pageTitle.append(makeHighlighted(doc.title, words))
      link.append(pageTitle)

      if (section) {
        const sec = document.createElement('span')
        sec.className = 'search-result-section'
        sec.append(makeHighlighted(section.title ?? section.text ?? '', words))
        link.append(sec)
      }

      const snippet = makeSnippet(doc.text, words)
      if (snippet) {
        const p = document.createElement('span')
        p.className = 'search-result-snippet'
        p.append(makeHighlighted(snippet, words))
        link.append(p)
      }

      li.append(link)
      list.append(li)
    }
  }

  const openSearch = async (from) => {
    invoker = from || document.activeElement
    dialog.showModal()
    input.focus()
    input.select()
    try {
      await ensureIndex()
      renderResults(input.value)
    } catch {
      status.textContent = 'Search index could not be loaded.'
    }
  }

  trigger.addEventListener('click', () => void openSearch(trigger))
  closeBtn.addEventListener('click', () => dialog.close())

  form.addEventListener('submit', (event) => {
    event.preventDefault()
    const first = list.querySelector('a')
    if (first) window.location.href = first.href
  })

  input.addEventListener('input', () => renderResults(input.value))
  // <input type="search"> clears its text on Escape in Chromium; close the dialog on the first press
  input.addEventListener('keydown', (event) => {
    if (event.key === 'Escape') {
      event.preventDefault()
      dialog.close()
    }
  })

  dialog.addEventListener('keydown', (event) => {
    const links = [...list.querySelectorAll('a')]
    if (!links.length) return
    const currentIndex = links.indexOf(document.activeElement)
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      const next = currentIndex < links.length - 1 ? links[currentIndex + 1] : links[0]
      next.focus()
    } else if (event.key === 'ArrowUp') {
      event.preventDefault()
      if (currentIndex <= 0) input.focus()
      else links[currentIndex - 1].focus()
    }
  })

  let pressedOutside = false
  const isOutside = (event) => {
    const rect = dialog.getBoundingClientRect()
    return (
      event.clientX < rect.left ||
      event.clientX > rect.right ||
      event.clientY < rect.top ||
      event.clientY > rect.bottom
    )
  }
  dialog.addEventListener('pointerdown', (event) => {
    pressedOutside = isOutside(event)
  })
  dialog.addEventListener('pointerup', (event) => {
    if (pressedOutside && isOutside(event)) dialog.close()
  })

  dialog.addEventListener('close', () => {
    invoker?.focus?.()
    invoker = null
  })

  document.addEventListener('keydown', (event) => {
    if (event.key !== '/' || event.metaKey || event.ctrlKey || event.altKey) return
    if (dialog.open) return
    const tag = event.target?.tagName
    if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || event.target?.isContentEditable) {
      return
    }
    event.preventDefault()
    void openSearch(document.activeElement)
  })
})()
