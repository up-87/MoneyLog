// Fails when what a first visit has to load has grown past its limit. Run after `vite build`.
// A page is a file of its own, so what counts is the app's entry file, the files it needs at
// once, the page shown first and the texts of the language (see src/pages.ts and src/i18n).
import { readdirSync, readFileSync } from 'node:fs'
import path from 'node:path'
import { gzipSync } from 'node:zlib'

const dir = path.resolve(import.meta.dirname, '../dist/assets')
const files = readdirSync(dir).filter(file => file.endsWith('.js'))
const find = name => {
  const found = files.find(file => file.startsWith(`${name}-`))
  if (!found) throw new Error(`No file for ${name} in ${dir}; was the app built?`)
  return found
}

/** The file and, recursively, all it imports at once; dynamic imports are loaded later. */
function closure(start, seen = new Set()) {
  if (seen.has(start)) return seen
  seen.add(start)
  const source = readFileSync(path.join(dir, start), 'utf8')
  for (const match of source.matchAll(/(?:^|[;}\s])(?:import|export)\s*(?:[^'"()]*?from\s*)?["']\.\/([^"']+\.js)["']/g)) closure(match[1], seen)
  return seen
}

const kilobytes = names => [...names].reduce((sum, file) => sum + gzipSync(readFileSync(path.join(dir, file))).length, 0) / 1024

// Gzip kB; about 10 % above what the build has. Raise a limit knowingly, not by accident.
const checks = [
  { label: 'visitor on the home page', pages: ['PublicHome', 'de'], limit: 103 },
  { label: 'signed in on the home page', pages: ['DashboardPage', 'de'], limit: 104 },
]
const entry = files.find(file => /^index-.*\.js$/.test(file))
let failed = false
for (const { label, pages, limit } of checks) {
  const needed = new Set()
  for (const start of [entry, ...pages.map(find)]) closure(start, needed)
  const size = kilobytes(needed)
  const over = size > limit
  failed ||= over
  console.log(`${over ? 'TOO BIG' : 'ok     '} ${label}: ${size.toFixed(1)} kB gzip (limit ${limit} kB, ${needed.size} files)`)
}
if (failed) process.exit(1)
