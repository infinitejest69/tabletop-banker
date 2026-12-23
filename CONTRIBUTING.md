# Contributing

Start with the [build plan](docs/PLAN.md), then open an issue before writing a large change.

## Naming rule

Do not use the names, artwork, card text, board layouts or other branding of any commercial board game. This covers code, comments, tests, sample data, screenshots, commit messages and issues.

- Use the plain terms in the [glossary](docs/PLAN.md#glossary).
- Do not submit a board copied from a commercial game. Bundled boards must be original, including their place names, prices and rents.
- Keep boards you enter for your own use in `boards/local/`, which git ignores.

## Changes to the rules

Every change to how money or property moves needs a test in the rules engine. Include a test for the case where the action must be refused.

## Before you open a pull request

```bash
./gradlew :engine:test :server:test :app:lintDebug :app:assembleDebug
(cd web && npm ci && npm test)
```

## Making a release

Pushing a tag such as `v0.1.0` builds, signs and publishes the app. The repository needs three secrets: `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD` and `RELEASE_KEY_ALIAS`. Every release must use the same key, or phones will refuse the update. Keep a backup of it.

## Licence

By contributing, you agree that your work is released under the [MIT licence](LICENSE).
