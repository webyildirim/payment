# Contributing

Thanks for looking. A few things make a change easy to accept.

Open an issue first for anything bigger than a fix, so we can agree on the shape before you write it.

Run `./mvnw verify` before you push. You need Docker for the integration tests. CI runs the same command and a pull request needs it green.

A change in behaviour comes with a test that fails without the change. Say in the pull request how you checked that, for example "reverted the fix, test X went red".

Schema changes are new Liquibase files under `src/main/resources/db/changes/`. Never edit one that is already on main.

Keep the layout rules in `ArchitectureTest` green by moving code, not by loosening the rule. If a rule is wrong, change it in its own pull request and explain why.

A decision that someone will later ask "why" about gets a short ADR in `docs/adr/`. Copy the shape of an existing one.

Commit messages say what changed and why, in plain sentences.
