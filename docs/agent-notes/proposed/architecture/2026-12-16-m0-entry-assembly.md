# Agent Note: Keep entry metadata and route installation together

Status: proposed

## Problem

[Issue #1](https://github.com/cityofstars-UniApp/UniApp/issues/1) needs a home card and a working route for each installed feature. Separate lists can drift, leaving a visible entry with no destination.

## Proposal

Pair each feature's entry with its route installer at the host assembly point. Validate all entries before building the graph. Pass the declared route to the installer so that the home card and destination use the same value. Keep Compose types within the host and feature modules.

## Alternatives considered

- Separate home and route lists require two edits for every installation and allow dangling cards.
- A Compose callback on the shared entry would add a UI dependency to the contract module.

## Acceptance criteria

A single sample opens and returns to the home screen. An empty assembly shows guidance. Duplicate IDs, duplicate routes and the reserved home route fail before navigation.

## Risks

The host trusts each installer to register the supplied route. Exercise the assembled application in a UI test. An empty list covers presentation only. Runtime disabling and removal remain separate M2 checks.
