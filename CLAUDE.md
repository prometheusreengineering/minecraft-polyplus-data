# CLAUDE.md

Recorder, publishing filter and replay for the Prometheus PolyPlus patch (`prometheusreengineering/minecraft-polyplus`).
Read `README.md` and `CONTRIBUTING.md` first. Every patch's data repository follows the same model
([.github](https://github.com/prometheusreengineering/.github)'s GUIDELINES.md, "Recorded sessions"); the shared steps
are its `recording.py`: change them there.

- **The account never meets unmerged code.** `record.yml` runs on main only, in the `verity-account` environment, with no
  `pull_request` trigger. `build.yml` is the only thing that runs a pull request's code: no secrets, no game.
- **Never commit a raw recording**, and never loosen `Sanitizer`: it's an allowlist, and it refuses output that still
  holds the account's id or a token.
- **What was read from PolyPlus** (open source, https://github.com/Polyfrost/PolyPlus; verify again when it changes):
  - `polyplus.apiUrl` moves REST and the websocket (`/websocket`) together, to plain HTTP too.
  - `PolyAuthorization` joins a Mojang session before `POST /account/login`. If Mojang refuses it, it gives up; if Mojang
    can't be reached, it only logs that and signs in anyway. A token handed over by the launcher (`POLYPLUS_TOKEN`) isn't
    enough: `PolyPlusClient.refresh`, which PolyPlus's settings run as it starts, forgets it.
  - The websocket opens with `GetActiveCosmetics` for the player alone, which is how `Sanitizer` knows whose session it is.
- **Recording format:** `RecordingWriter`. `Bodies`, `Recording`, `RecordingWriter`, `RecordHandler` and `Upstream` match
  minecraft-dawn-data's: a fix in one belongs in both.
- **Code style:** Java 25; match the surrounding code; sparse comments that explain why. Conventional Commits.
