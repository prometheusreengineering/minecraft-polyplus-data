<!-- Title: Conventional Commits, e.g. `fix: keep the equipped cosmetics in the replay`. -->

## What and why

<!-- What this changes, and the problem it solves. Link the issue: "Fixes #123". -->

## How it was tested

<!-- `mvn package` runs the unit tests. Say whether you recorded a game locally (scripts/record.sh) or
replayed one. Recording with the account only runs in CI after the merge. -->

## Checklist

- [ ] `mvn package` passes.
- [ ] New code has unit tests; a change to what's published has a `SessionTest` case showing the personal data around
      it is still removed.
- [ ] `Sanitizer` is still an allowlist.
- [ ] No raw recording, token or account data is committed.
- [ ] I followed the [AI policy](https://github.com/prometheusreengineering/minecraft-polyplus-data/blob/main/CONTRIBUTING.md#ai): I wrote or understand every line, and I'm the one discussing
      this PR.
