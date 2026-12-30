# Geyser with split screen

This is an unofficial fork of [Geyser](https://github.com/GeyserMC/Geyser) in which a second (third, fourth) player can
join a Java server in split screen from one console. It isn't supported by the GeyserMC team, so please don't take
problems with it to them.

Most of the code was written by an AI tool (Claude Code) and tested by a person on a real Nintendo Switch.

## What has been tested

| | |
|---|---|
| Nintendo Switch 2, two players, over NetherNet | Works |
| Second player leaving while the first plays on | Works |
| Rejoining, kicks, bad logins, changing dimension | Tested with a simulated console only |
| Xbox and PlayStation | Not tested with this fork |
| Three or four players at once | Not tested |

Known question: once, a player was thrown out of bed while a second player was on the same console. Whether split screen
causes it isn't known yet.

## Setting it up

You need a Java server with Geyser and Floodgate (`auth-type: floodgate`), and `validate-bedrock-login` left at `true`.
With that check off, anyone can claim to be one of your hosts.

1. Replace the Geyser jar with the one from this fork and restart.
2. Add this to the end of Geyser's `config.yml` (`plugins/Geyser-Spigot/config.yml`). A new config file already has a
   `split-screen` section, so fill in that one instead:

   ```yaml
   split-screen:
     hosts:
       - xuid: "XUID of the first player"
         guests:
           - profile: "console profile of the second player"
             xuid: "XUID of the second player"
             name: "Their gamertag"
   ```

3. For either player to be able to join first, add both as a host, with the other as the guest.
4. To find a `profile`, let the second player try to join. They are refused, and the server log then shows the profile as
   `[nickname, online ID, offline ID]`. Any of the three works. Use an ID rather than the nickname, as anyone can pick a
   nickname. Keep the quotes around IDs, or some are read as a different number.
5. Restart the server after changing the file.

With no hosts listed, split screen is off.

## Why there is a list of hosts

A Switch does not send who the second player is on Xbox Live. It only sends a login signed for the first player, plus the
console profile, which a modified game could make up. So a server can't verify a guest. What it can verify is the first
player, so this fork only accepts guests from hosts you list, and only as the players you list for them. Put only people
you trust with each other's characters in the list.

If a console does send a guest's own signed Xbox identity, that is used, and `guests` isn't needed for them.

## Credits

Split screen in Geyser has been worked on for years. This fork builds on what these found out:

- [#6689](https://github.com/GeyserMC/Geyser/pull/6689) by mbasaran, based on [#6091](https://github.com/GeyserMC/Geyser/pull/6091) by psalkowski:
  separate entity IDs per player, and packets that went to the wrong player
- [#6941](https://github.com/GeyserMC/Geyser/pull/6941) by FTKubus: logging in guests on current versions
- [#3109](https://github.com/GeyserMC/Geyser/pull/3109) by markmetcalfe: matching console profiles to accounts in the configuration

Geyser is made by GeyserMC and its contributors, and is under the [MIT License](LICENSE).
