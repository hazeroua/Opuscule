import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { looksLikeMarkdown, markdownParagraphs, markdownToZoneHtml, paragraphsToHtml } from '../src/utils/notebookMarkdown.js'

// The Android tests read the same file, so both apps convert a note identically.
const cases = JSON.parse(readFileSync(new URL('../src/utils/notebookMarkdown.fixture.json', import.meta.url)))
test('markdown becomes notebook text', () => {
  for (const { markdown, html } of cases) assert.equal(markdownToZoneHtml(markdown), html)
})

const colored = JSON.parse(readFileSync(new URL('../src/utils/notebookColors.fixture.json', import.meta.url)))
test('a converted note keeps the colours of its preview', () => {
  for (const { markdown, html } of colored) assert.equal(paragraphsToHtml(markdownParagraphs(markdown, true)), html)
})

test('only markdown is recognised as markdown', () => {
  for (const { markdown } of cases.slice(0, 10)) assert.ok(looksLikeMarkdown(markdown), markdown)
  for (const text of ['Une phrase simple.', 'Prix : 3 * 4 = 12', 'a_b_c', 'Tiret - au milieu', '#hashtag']) assert.ok(!looksLikeMarkdown(text), text)
})
