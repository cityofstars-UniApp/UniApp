import assert from 'node:assert/strict'
import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import test from 'node:test'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../', import.meta.url))

/**
 * Read one repository file with checkout-independent line endings.
 * @param {string} path Path relative to the repository root.
 * @returns {string} File contents using LF line endings.
 */
const read = (path) => readFileSync(join(root, path), 'utf8').replaceAll('\r\n', '\n')

/**
 * Collect the `on:` triggers of one workflow.
 * @param {string} source Workflow source.
 * @returns {Record<string, string[]>} Event names mapped to their type lists.
 */
function triggers(source) {
  const block = source.slice(source.indexOf('\non:'), source.indexOf('\npermissions:'))
  const events = {}
  let current = null
  for (const line of block.split('\n')) {
    const event = line.match(/^ {2}(\w+):$/)
    if (event) {
      current = event[1]
      events[current] = []
      continue
    }
    const inline = line.match(/^ {4}types: \[(.+)\]$/)
    if (inline && current) {
      events[current] = inline[1].split(',').map((type) => type.trim())
      continue
    }
    const item = line.match(/^ {6}- (\S+)$/)
    if (item && current) events[current].push(item[1])
  }
  return events
}

const callers = {
  '.github/workflows/issue-policy.yml': {
    job: 'Issue policy',
    workflow: 'issue-policy',
    triggers: {
      pull_request: [
        'opened',
        'edited',
        'synchronize',
        'reopened',
        'labeled',
        'unlabeled',
        'ready_for_review',
        'review_requested',
      ],
      pull_request_review: ['submitted'],
    },
  },
  '.github/workflows/issue-lifecycle.yml': {
    job: 'Issue lifecycle',
    workflow: 'issue-lifecycle',
    triggers: {
      issues: [
        'opened',
        'edited',
        'labeled',
        'unlabeled',
        'closed',
        'reopened',
        'typed',
        'untyped',
        'field_added',
        'field_removed',
      ],
      pull_request: ['opened', 'edited', 'reopened', 'review_requested'],
      pull_request_review: ['submitted'],
    },
  },
}

// The policy lives in governance; this repository keeps only its Issue/PR editorial layout.
const inheritedTemplates = [
  '.github/ISSUE_TEMPLATE',
  '.github/pull_request_template.md',
]

test('inherits organization Issue and PR templates', () => {
  for (const path of inheritedTemplates) {
    assert.equal(existsSync(join(root, path)), false, `${path} must come from organization .github`)
  }
  const prDescriptionSkill = readFileSync(
    join(root, '.agents/skills/dsh-pr-description/SKILL.md'),
    'utf8',
  )
  assert.match(
    prDescriptionSkill,
    /https:\/\/raw\.githubusercontent\.com\/cityofstars-UniApp\/\.github\/main\/\.agents\/skills\/dsh-pr-description\/SKILL\.md/,
  )
  const issueTemplateSkill = readFileSync(
    join(root, '.agents/skills/dsh-issue-template/SKILL.md'),
    'utf8',
  )
  assert.match(
    issueTemplateSkill,
    /https:\/\/raw\.githubusercontent\.com\/cityofstars-UniApp\/\.github\/main\/\.agents\/skills\/dsh-issue-template\/SKILL\.md/,
  )
  const rebasePrSkill = readFileSync(
    join(root, '.agents/skills/rebase-pr/SKILL.md'),
    'utf8',
  )
  assert.match(
    rebasePrSkill,
    /https:\/\/raw\.githubusercontent\.com\/cityofstars-UniApp\/\.github\/main\/\.agents\/skills\/rebase-pr\/SKILL\.md/,
  )
})

test('keeps no local copy of the governance policy', () => {
  assert.equal(existsSync(join(root, '.github/issue-management')), false)
})

for (const [path, expected] of Object.entries(callers)) {
  test(`keeps the ${expected.job} triggers identical to the pre-migration workflow`, () => {
    assert.deepEqual(triggers(read(path)), expected.triggers, path)
  })

  test(`calls the ${expected.job} reusable workflow at one consistent ref`, () => {
    const source = read(path)
    const job = source.slice(source.indexOf('\njobs:'))
    assert.match(job, new RegExp(`^ {4}name: ${expected.job}$`, 'm'), path)
    const uses = job.match(
      new RegExp(`^ {4}uses: cityofstars-UniApp/.github/\\.github/workflows/${expected.workflow}\\.yml@(\\S+)$`, 'm'),
    )
    assert.ok(uses, `${path} calls the governance ${expected.workflow} workflow`)
    const ref = job.match(/^ {6}governance-ref: (\S+)$/m)
    assert.ok(ref, `${path} passes governance-ref`)
    // `uses: ...@X` and `governance-ref: X` must stay paired, or the workflow and the scripts drift.
    assert.equal(ref[1], uses[1], `${path} uses the same ref for the workflow and the scripts`)
    assert.ok(job.includes('app-client-id: ${{ vars.DSH_ISSUE_APP_CLIENT_ID }}'), path)
    assert.ok(job.includes('    secrets: inherit'), path)
  })
}
