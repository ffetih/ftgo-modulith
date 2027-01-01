'use strict'

const path = require('node:path').posix

/** From this page to another one, so the site works at any address. */
module.exports = (to, { data: { root } }) => {
  if (!to || to[0] !== '/') return to
  const from = root.page.url
  if (!from) return (root.site.path || '') + to
  const [file, hash] = to.split('#')
  return path.relative(path.dirname(from), file) + (hash ? '#' + hash : '')
}
