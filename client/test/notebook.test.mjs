import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { looksLikeMarkdown, markdownToZoneHtml } from '../src/utils/notebookMarkdown.js'

// The Android tests read the same file, so both apps convert a note identically.
const cases = JSON.parse(readFileSync(new URL('../src/utils/notebookMarkdown.fixture.json', import.meta.url)))
test('markdown becomes notebook text', () => {
  for (const { markdown, html } of cases) assert.equal(markdownToZoneHtml(markdown), html)
})

test('only markdown is recognised as markdown', () => {
  for (const { markdown } of cases.slice(0, 10)) assert.ok(looksLikeMarkdown(markdown), markdown)
  for (const text of ['Une phrase simple.', 'Prix : 3 * 4 = 12', 'a_b_c', 'Tiret - au milieu', '#hashtag']) assert.ok(!looksLikeMarkdown(text), text)
})
