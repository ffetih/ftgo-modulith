// on a phone the list of pages would be in front of every text
if (matchMedia('(max-width: 60rem)').matches) document.querySelector('.menu').open = false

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
