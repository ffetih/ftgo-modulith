// Compares the tables of the pages with the code, so they cannot tell old things.
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'

const code = '../src/main/java/io/github/ffetih/ftgo'
const page = (name) => readFileSync(`modules/ROOT/pages/${name}.adoc`, 'utf8')
const files = readdirSync(code, { recursive: true }).filter((file) => file.endsWith('.java'))
const java = new Map(files.map((file) => [file.replaceAll('\\', '/'), readFileSync(join(code, file), 'utf8')]))
const problems = []

function compare(what, inCode, inPage) {
  for (const it of inCode) if (!inPage.has(it)) problems.push(`${what}: the page does not know ${it}`)
  for (const it of inPage) if (!inCode.has(it)) problems.push(`${what}: the code does not know ${it}`)
}

// modules, and what they may use
const words = (text) => [...text.matchAll(/[`"](\w+)[`"]/g)].map((it) => it[1]).sort().join(', ') || 'nothing'
const modules = new Set()
for (const [file, text] of java) {
  const allowed = text.match(/allowedDependencies = \{(.*?)\}/s)
  const name = file.split('/')[0]
  if (allowed && name !== 'shared') modules.add(`${name}: ${words(allowed[1])}`)
}
const moduleTable = page('architecture/modules').match(/\[#modules.*?\|===\n(.*?)\|===/s)[1]
compare('modules', modules, new Set(
  [...moduleTable.matchAll(/^\|`(\w+)` \|.*\|(.*)$/gm)].map(([, name, uses]) => `${name}: ${words(uses)}`),
))

// events, and who listens
const from = (event) => [...java.keys()].find((file) => file.endsWith(`/${event}.java`)).split('/')[0]
const listeners = new Map()
for (const [file, text] of java) {
  for (const [, event] of text.matchAll(/@ApplicationModuleListener\s+void on\((\w+) /g)) {
    listeners.set(event, [...(listeners.get(event) ?? []), file.split('/')[0]])
  }
  // who talks to the world outside has no transaction. An event for the same module is not for this table.
  for (const [, event] of text.matchAll(/@Async\s+@TransactionalEventListener\s+void on\((\w+) /g)) {
    if (from(event) !== file.split('/')[0]) listeners.set(event, [...(listeners.get(event) ?? []), file.split('/')[0]])
  }
}
compare('events', new Set([...listeners].map(([event, who]) => `${event} from ${from(event)} to ${who.sort().join(', ')}`)),
  new Set([...page('architecture/events').matchAll(/^\|`(\w+)` \|`(\w+)` \|(.*)$/gm)]
    .map(([, event, module, who]) => `${event} from ${module} to ${words(who)}`)))

// requests
const requests = new Set()
for (const text of java.values()) {
  if (!text.includes('@RestController')) continue
  const base = text.match(/@RequestMapping\("(.*?)"\)/)?.[1] ?? ''
  for (const [, method, inside = ''] of text.matchAll(/@(Get|Post|Put|Delete)Mapping(?:\((.*?)\))?/g)) {
    const path = inside.match(/^(?:path = )?"(.*?)"/)?.[1] ?? ''
    requests.add(`${method.toUpperCase()} ${base}${path}`.replace(/\{\w+\}/g, '{}'))
  }
}
compare('requests', requests, new Set([...page('api').matchAll(/^\|`\+?(GET|POST|PUT|DELETE) ([^`?+]+)/gm)]
  .map(([, method, path]) => `${method} ${path}`.replace(/\{\w+\}/g, '{}'))))

// settings
const settings = (text) => new Set([...text.matchAll(/\b[A-Z]+(?:_[A-Z]+)+\b/g)].map((it) => it[0]))
const yaml = readFileSync('../src/main/resources/application.yaml', 'utf8')
const used = new Set([...yaml.matchAll(/\$\{([A-Z_]+)/g)].map((it) => it[1]))
const settingTable = page('operations').match(/\[#settings.*?\|===\n(.*?)\|===/s)[1]
compare('settings', used, settings(settingTable.replace(/^\|(.*?) \|.*$/gm, '$1')))

if (problems.length) {
  console.error(problems.join('\n'))
  process.exit(1)
}
console.log(`The tables are right: ${modules.size} modules, ${listeners.size} events, ${requests.size} requests, ${used.size} settings.`)
