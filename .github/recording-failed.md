Until it records again, the PolyPlus patch's CI replays an older snapshot, and new cosmetics aren't added to
`cosmetics.json`. This issue closes itself after the next successful run.

- **Sign-in failing** (Microsoft or Xbox Live refusing the refresh token): the test account's token expired or was
  revoked. Make a new one with `verity account ci-token <name>` and replace the `VERITY_MSA_REFRESH_TOKEN` secret in the
  `verity-account` environment, here and in the other data repositories.
- **Sanitize refusing the recording** ("can't be replayed", "whose session it is", or "extend Sanitizer"): PolyPlus
  never signed in, or changed what it asks for or sends. Record locally with `scripts/record.sh` and compare.
