# SimpleTwitchChat

SimpleTwitchChat is a client-side Fabric and NeoForge mod for Minecraft 26.4.1 that connects your Twitch and Minecraft chats.

## Features

- **Twitch chat in Minecraft**: your Twitch chat messages appear in your Minecraft chat
- **Badges**: the streamer, moderators, VIPs and subscribers have their badge before their name, as on Twitch, and pointing at a subscriber's badge shows the tier and the months
- **Minecraft chat in Twitch**: your Minecraft chat messages appear in your Twitch chat when you use the `/twitchchat` commands
- **Authorization**: each time you launch Minecraft, authorize the SimpleTwitchChat bot when prompted in chat, and without it you cannot send or view messages in your Twitch chat. Once a message in your Minecraft chat confirms the bot is authorized, you can view and send Twitch chat messages from Minecraft
- **Automatic renewal**: while the game runs, the mod renews that authorization on its own with the authorization it already holds, without asking for your username or password, a new authorization link appears only when Twitch refuses the renewal, and while Twitch cannot be reached the mod tries the renewal again at its next hourly check
- **Rejected messages**: messages sent while Twitch chat is disconnected or your Twitch login has expired are rejected, and when Twitch refuses a message its reason appears in your Minecraft chat instead of the message

## Requirements

- Minecraft 26.4.1
- Java 25+
- [Fabric Loader](https://fabricmc.net/use/) 0.20.0+ with [Fabric API](https://modrinth.com/mod/fabric-api) ([download the latest release](https://modrinth.com/mod/fabric-api/versions)), or [NeoForge](https://neoforged.net/) 26.4.0.0-beta+

## Commands

- `/twitchchat` - switches between sending your chat messages in Minecraft chat versus Twitch chat by default
- `/twitchchat <message>` - sends a message in your Twitch chat
- `/twc` - short for `/twitchchat`, with the same message argument
- `/regenerateauthurl` - cancels the current authorization and connection, then requests a new authorization link

## Documentation

- [Building and GameTests](https://github.com/brainage04/MinecraftModConventions/blob/main/docs/GRADLE_RUN_TASKS.md)
- [Releases](https://github.com/brainage04/MinecraftModConventions/blob/main/docs/RELEASE.md)
- [Modrinth publishing](https://github.com/brainage04/MinecraftModConventions/blob/main/docs/MODRINTH.md)
- [CurseForge publishing](https://github.com/brainage04/MinecraftModConventions/blob/main/docs/CURSEFORGE.md)
- [Development](docs/DEVELOPMENT.md) - mutation tests and recording
