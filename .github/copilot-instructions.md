# SuzukiScope release process

Private project: no Jira, commit and push directly to `main`. Google Play uploads run in GitHub Actions
(`.github/workflows/release.yml`), started by the release tag; `check.yml` runs the tests on every push.

For every Play release, run `python3 scripts/release_internal.py`. `--dry-run` is a read-only preflight. The normal
run prompts for release-note bullets, increments the patch version and code, updates `CHANGELOG.md` and the Play
notes, runs the core and UI tests (skipped when the tree is clean, `main` is pushed and the Check workflow
passed for that commit: the release commit only adds the version and notes), and after an explicit confirmation
commits the working tree as
`Release <name> (<code>) to internal track`, tags it `v<name>-build<code>` and pushes `main` and the tag. The pushed
tag starts the Release workflow, which checks the tag matches the app version and is on `main`, runs the tests,
builds the signed bundle and uploads it to the internal track. Follow it with `gh run watch`; if it fails, fix the
cause and re-run the workflow (`gh run rerun <id>`), since the version is already committed and tagged.
The workflow needs the repository secret `PLAY_SERVICE_ACCOUNT_JSON` (the service-account key file's contents, or the same base64-encoded:
`base64 -w0 ~/.keys/SuzukiScope.json | gh secret set PLAY_SERVICE_ACCOUNT_JSON --repo ftj2006/SuzukiScope`).

`--no-push` commits and tags locally only, so nothing is published until both are pushed. `--upload-here` is the
fallback when Actions is unavailable: it uploads from this machine (credentials in `~/.keys/SuzukiScope.json` or
`PLAY_SERVICE_ACCOUNT_JSON`), then commits, tags and pushes; pushing that tag would start the workflow too, which
fails harmlessly because Play refuses a version code it already has. `--no-commit` applies only with `--upload-here`.

To change notes on an already-uploaded build: `./gradlew :androidApp:promoteReleaseArtifact --from-track internal --promote-track internal --release-status completed`.
