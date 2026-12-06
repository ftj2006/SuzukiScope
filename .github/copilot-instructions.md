# SuzukiScope release process

Private project: no Jira, commit and push directly to `main`. No CI — build and publish locally.

For every Play upload, run `python3 scripts/release_internal.py`. It runs a read-only
preflight with `--dry-run`; the normal run prompts for release-note bullets, increments
the patch version and code, updates `CHANGELOG.md` and the Play notes, runs the core and UI
tests, and publishes to the internal track after an explicit confirmation. If publishing fails
after metadata is prepared, run it again to retry that same version. After a successful upload it
commits the working tree as `Release <name> (<code>) to internal track`, tags it
`v<name>-build<code>` and pushes `main` and the tag. `--no-push` commits and tags locally only;
`--no-commit` leaves everything uncommitted. If the git step fails after the upload, the script
says so; finish the commit, tag and push by hand.

To change notes on an already-uploaded build: `./gradlew :androidApp:promoteReleaseArtifact --from-track internal --promote-track internal --release-status completed`.
