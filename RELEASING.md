# Releasing secrets-manager-plugin

Versions follow [Semantic Versioning](https://semver.org): `MAJOR.MINOR.PATCH`, with an optional pre-release
suffix (`1.2.0-rc.1`).

- **MAJOR**: an incompatible change: step or job-entry settings that older transformations can't load, or a newer minimum PDI
- **MINOR**: new, backwards-compatible functionality
- **PATCH**: backwards-compatible fixes only

## Where the version lives

`VERSION`, at the root, is the single source of truth. `main` always carries the **next** version as a
snapshot (`0.2.0-SNAPSHOT`); only a release commit, tagged `vX.Y.Z`, carries a plain version.
`scripts/version.sh` copies it into `pom.xml`, and CI fails when they disagree:

```
scripts/version.sh                    # 0.2.0-SNAPSHOT
scripts/version.sh set 1.0.0-SNAPSHOT # e.g. after merging a breaking change: VERSION and pom.xml
scripts/version.sh check              # what CI runs
scripts/version.sh next minor         # 0.3.0-SNAPSHOT
```

## Builds

| Build | When | Result |
|---|---|---|
| Pull request | each push to a pull request | the build as a workflow artifact, kept 14 days |
| Snapshot | each push to `main` | the rolling **`snapshot`** pre-release: `secrets-manager-plugin-X.Y.Z-SNAPSHOT.zip` and its `.sha256`, replaced on every push |
| Release | run by hand (below) | tag `vX.Y.Z` and a GitHub release with `secrets-manager-plugin-X.Y.Z.zip` (unzip into `data-integration/plugins/`), its `.sha256` and generated notes |

Every build attaches a short `build-info.md`: the commit and the PDI version compiled against. The jar's manifest carries `Implementation-Version`.

## Cutting a release

1. Merge what goes in, and make sure `main` is green.
2. **Actions › release › Run workflow** on `main`:
   - **version**: empty releases `VERSION` without `-SNAPSHOT`; or give one, such as `1.0.0` or `1.1.0-rc.1`
   - **next**: where `main` goes afterwards: `minor` (default), `patch` or `major`
3. The workflow builds and tests that exact version, then pushes `Release X.Y.Z` (tagged `vX.Y.Z`) and
   `Next development version` to `main` in one atomic push, and publishes the release. If `main` moved
   during the run, the push is refused and nothing is published: run it again.

A pre-release (`X.Y.Z-rc.N`) is published as a GitHub pre-release, and `main` stays on `X.Y.Z-SNAPSHOT`.
The bump commits are pushed over SSH with the release deploy key (`RELEASE_DEPLOY_KEY`), which the "required checks" ruleset lets bypass; the push of the next snapshot commit therefore starts the snapshot build.

## Kettle

CI compiles against the crosswalk-data PDI build: Kettle comes from the GitHub Packages of
[crosswalk-data/pdi-build](https://github.com/crosswalk-data/pdi-build), through `.github/maven-settings.xml`.
The repository needs:

- the **`PDI_PACKAGES_TOKEN`** secret: a token that can read crosswalk-data's packages (a classic token with
  `read:packages`, authorized for the crosswalk-data organization)
- optionally, the **`PDI_VERSION`** variable: the crosswalk PDI version to compile against (default `2.1.0`, the
  10.1 line; `1.x` is the 9.4 line)

Local builds are unchanged: `mvn package` uses `pdi.version` from `pom.xml` and your own Maven settings.

## Version from the bump labels, dry run and approval (CWBA-1312)
Started without a version, the release workflow takes the last release tag and raises it by the highest `bump:*` label of the
pull requests merged since (`scripts/next-version.sh`; `bump:none` never produces a version; a merged PR without exactly one
bump label stops a real release). Run it with `dry-run` checked to see the version it would release: nothing is built,
committed, tagged or published, and the `release` environment is not used. A real run checks first that the GitHub
environment `release` exists and has a required reviewer (the owner creates it), builds, and then waits at the `publish` job
until the reviewer approves. Pass `version` to release a specific version.
