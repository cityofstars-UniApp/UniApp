---
name: dsh-pr-description
description: Use when creating or updating a pull request in this repository. Fetch and follow the canonical cityofstars-UniApp PR template and PR-description skill before composing or updating the title and body.
---

# Canonical PR description workflow

The single source of truth lives in `cityofstars-UniApp/.github`.

Fetch and read both files before composing a PR:

- https://raw.githubusercontent.com/cityofstars-UniApp/.github/main/.github/pull_request_template.md
- https://raw.githubusercontent.com/cityofstars-UniApp/.github/main/.agents/skills/dsh-pr-description/SKILL.md

Requirements:

1. Fill every required section from the canonical skill.
2. Use `gh pr create --body-file <file>` or set the complete body through the GitHub connector.
3. Do not rely on template autofill for API or `gh` PR creation.
4. If either canonical file cannot be fetched, stop and report the failure instead of inventing a partial body.
5. Re-fetch the canonical files when updating an existing PR description.
