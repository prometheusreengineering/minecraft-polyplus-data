# Contributing

Want help contributing? Join the [Discord](https://discord.gg/BFDWmPfmXg)!

This repository records the test account's PolyPlus session and serves it to the
[PolyPlus patch](https://github.com/prometheusreengineering/minecraft-polyplus)'s CI. Problems with the patch itself go
to its repository.

Please use [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) in your pull request titles.

## Code Contributions

### Building and testing

`mvn -B package` (Java 25) builds and tests `polyplus-replay`: the recorder, the publishing filter and the replay, in
one jar. `SessionTest` takes a made-up session with everything a real one can leak through all three.

To record locally, sign Verity in once (`java -jar verity-cli.jar account login`), then run
`VERITY_CLI=/path/to/verity-cli.jar scripts/record.sh`. Do that before changing the recorder or the filter: CI only
records with the account after a change is merged.

### Rules

- **A raw recording is never committed or shared.** It holds the account's session. Only `sanitize`'s output is
  published, and only to the `snapshot` branch.
- **The publishing filter is an allowlist and stays one.** A new path or message is dropped until it's listed in
  `Sanitizer`. When the replay needs one, add it with a case in `SessionTest` showing what personal data around it is
  still removed.
- **The replay answers from what was recorded,** and makes up only the sign-in, which is never recorded. When it lacks
  an answer, record one.

### Replaying

`polyplus-replay serve` answers every request with the first answer recorded for it. The game needs:
- `-Dpolyplus.apiUrl=http://127.0.0.1:47900`;
- the game arguments `--proxyHost 127.0.0.1 --proxyPort 1`, Minecraft's own setting for its calls to Mojang, with a port
  nothing listens on. PolyPlus signs in without Mojang when Mojang can't be reached, so an offline player will do.

`--unanswered FILE` lists what had no answer (a 404), and `--changes FILE` what would have changed the account: equips,
emotes and colors, which the patch answers itself. The patch's CI fails when one gets here.

### AI

The use of AI-generated code is allowed so long as
 - It is used alongside human-generated code (fully vibe-coded PRs are not allowed)
 - You are the one creating and discussing the PR. We do not want to talk to your agent.
 - You are able to explain the code your agent has written as if you wrote it.
