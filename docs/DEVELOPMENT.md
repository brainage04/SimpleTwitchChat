# Development

This page covers only what differs from [Building and GameTests](https://github.com/brainage04/MinecraftModConventions/blob/main/docs/GRADLE_RUN_TASKS.md).

`:fabric:test` runs the unit tests. `:fabric:runProductionClientGameTest` runs the client GameTest headlessly through the conventions plugin. NeoForge server GameTests are disabled because this mod is client-only, and no automated test starts the NeoForge jar, so a release includes the manual NeoForge check below.

A recorded client GameTest films `SimpleTwitchChatShowcase` (in `fabric/src/recording`) and skips the checks. A plain run does the opposite. `TwitchStandIn` serves Twitch's login and chat on the same computer, and `BotMixin` points the mod at it, only during a recording. The film needs no Twitch account.

`:fabric:pitest` runs mutation tests on `ChatbotSession` against its unit tests. It is not part of `check`, and the report is written to `fabric/build/reports/pitest`.

## NeoForge release check

Before tagging a release, start the NeoForge jar (`neoforge/build/libs`) on a NeoForge client, join a world, run `/twitchchat`, `/twc hello` and `/regenerateauthurl`, and quit. The other release steps are in [Releases](https://github.com/brainage04/MinecraftModConventions/blob/main/docs/RELEASE.md).
