# polyplus-data

Data for [Prometheus' PolyPlus patch](https://github.com/prometheusreengineering/polyplus), kept up to
date by a job that runs several times a day.

[![Record](https://img.shields.io/github/actions/workflow/status/prometheusreengineering/polyplus-data/record.yml?branch=main&style=for-the-badge&label=Record)](https://github.com/prometheusreengineering/polyplus-data/actions/workflows/record.yml)
[![Build](https://img.shields.io/github/actions/workflow/status/prometheusreengineering/polyplus-data/build.yml?branch=main&style=for-the-badge&label=Build)](https://github.com/prometheusreengineering/polyplus-data/actions/workflows/build.yml)
[![Discord](https://img.shields.io/discord/1197794960985043034?style=for-the-badge&label=Discord&color=rgb(88%2C%20101%2C%20242)%20)](https://discord.gg/BFDWmPfmXg)

- **[`cosmetics.json`](cosmetics.json)**: every cosmetic PolyPlus's catalog has ever listed, as PolyPlus describes it.
  Each recording adds the new ones; one PolyPlus stops listing stays, so the patch can still offer it.
- **The `snapshot` branch**: a test fixture for the patch's CI. It holds:
  - `published.jsonl`: one recorded PolyPlus session with the test account, stripped of the account's data;
  - `polyplus-replay.jar`, which serves the recording as PolyPlus's server on loopback;
  - `manifest.json`: when it was recorded, and by which run.

  The patch's CI replays it on every version OneClient ships, on Linux and Windows, so its games run signed in to
  PolyPlus without an account or a secret. It is not a service for players.

## How it works

`record.yml` runs every 6 hours, on main only (GitHub runs it less often):

1. Build `polyplus-replay` and run its unit tests.
2. Start the recorder on `127.0.0.1:47900`. It passes everything on to the real `plus.polyfrost.org` and records it,
   without headers or sign-in calls.
3. Start one game with [Verity](https://github.com/prometheusreengineering/verity): Fabric 1.21.11 with plain PolyPlus
   (no Prometheus patch), signed in with the test account. `polyplus.apiUrl`, PolyPlus's own override, points it at the
   recorder.
4. `polyplus-replay sanitize` cuts the recording down to what can be published, and refuses one that still holds the
   account's id or a token, or that the replay couldn't use. Then a second game records it again: when Mojang limits the
   account's sign-ins, PolyPlus gets in too late to ask for the player's cosmetics.
5. The recording, `polyplus-replay.jar` and `manifest.json` replace the single commit on `snapshot`.
6. New and changed catalog entries go into `cosmetics.json` on main.

If two runs in a row fail, the Alert job opens a "Recording is failing" issue, which lists the usual causes. The next
successful run closes it.

**What the recording keeps:** the catalog, what the account owns and wears, and the websocket's answers about it.

**What it drops or replaces:**
- Headers, sign-in calls and tokens are never recorded.
- The account's id becomes Verity's offline player's.
- Friends, invites, groups and linked accounts are emptied, and other players are taken out.
- Anything not on `Sanitizer`'s lists is dropped.

## The token

`VERITY_MSA_REFRESH_TOKEN` (from `verity account ci-token <name>`) lives only in the `verity-account` environment,
which is limited to deployment branch `main`, so the only code that runs next to the token is code merged to main:
- `build.yml` runs a pull request's code, with no secrets and no game.
- `record.yml` has no `pull_request` trigger, and the token reaches only its Verity step.

The raw recording never leaves the runner.

## Locally

```bash
mvn -B package
java -jar verity-cli.jar account login                   # once, with the account to record with
VERITY_CLI=/path/to/verity-cli.jar scripts/record.sh     # records published.jsonl
```

The raw `recording.jsonl` it leaves holds the account's session: never commit or share it. [CONTRIBUTING.md](CONTRIBUTING.md#replaying) explains how to play a recording back.

## Disclaimer

This project is intended for educational purposes only. We are not responsible for any damage caused by this project.

Prometheus is not affiliated with or endorsed by Polyfrost. PolyPlus and its cosmetics belong to their owners. Using
Prometheus may go against PolyPlus's terms of service: you use it at your own risk, including to your PolyPlus account.

## License

AGPL-3.0-or-later © Prometheus Reengineering
