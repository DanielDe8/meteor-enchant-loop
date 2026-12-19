# Enchant Loop

> [!NOTE]
> **This project was 100% vibecoded by Codex.**
> The add-on spends XP and lapis and can remove enchantments. Try it on a spare item first.

Enchant Loop is a [Meteor Client](https://meteorclient.com/) add-on for Minecraft Java 26.2 and 26.3. Pick the enchantments you want, hold an item, and the module walks between an enchanting table and a grindstone until it gets a match. It checks hidden bonus enchantments before grinding and pauses when you need more XP.

[Download the latest JAR from Releases](https://github.com/DanielDe8/meteor-enchant-loop/releases/latest) · [All releases](https://github.com/DanielDe8/meteor-enchant-loop/releases)

## Installation

1. Set up a Fabric instance with Java 25. These combinations passed single-player tests.

   | Minecraft Java | Fabric Loader | Meteor Client |
   | --- | --- | --- |
   | 26.2 | 0.19.3 | [26.2 build 35](https://meteorclient.com/archive) |
   | 26.3 | 0.19.5 | [26.3 build 60](https://meteorclient.com/) |

2. Put the matching Meteor Client JAR and the `enchant-loop-<version>.jar` release asset in the same instance’s `mods` folder. Remove older copies of Enchant Loop when upgrading. Auto-walk is built in.
3. Launch Minecraft and enter a world where automation is allowed.

## First run

1. Start on solid ground near an enchanting table and grindstone. Leave a walkable path between them. Auto-walk is enabled by default.
2. Put lapis in your inventory. Hold one unenchanted item in your main hand. Split off a single book if you are enchanting books.
3. Press **Right Shift**, open **Player**, and right-click **Enchant Loop**. Choose enchantments and a match mode. For a first run, try a diamond pickaxe, **Efficiency**, minimum level **1**, and a reroll limit of **3**.
4. Left-click **Enchant Loop** to enable it and close the GUI. Leave your hotbar slot selected. To interrupt a run, close the workstation with Escape or toggle the module off. Check your inventory before restarting.

## Walking between stations

When a workstation is in reach, the module uses it directly. Otherwise it looks for a reachable station and walks to a spot with line of sight. It checks for a route to the grindstone before buying a reroll. After grinding, it walks back toward a table and checks the next offers. It leaves you at the last workstation.

- **Auto Walk** defaults to on. Turn it off to keep the player stationary.
- **Search Range** defaults to 24 blocks per trip and can be set from 6 to 48. Both stations should be within that distance of each other and within six blocks vertically.
- **To take over**, press a movement key while walking. The module disables itself. If you interrupt a trip to the grindstone, the item may still be enchanted. Inspect it before starting again.
- Use solid full-block floors with headroom. Routes can go around walls and over single-block steps with jumping clearance. The module does not build, break blocks, open doors, swim, fly or jump across gaps. It stops if the route becomes blocked. Keep other movement modules off while using it.

## Choosing a result

Save one enchantment list for all your gear. Each time you start the module, it checks what the enchanting table can give the held item. **Your saved list stays unchanged.** If nothing applies, Enchant Loop stops before walking or spending XP or lapis.

For example, select **Efficiency** and **Sharpness** together. In either match mode, a sword only needs Sharpness. A pickaxe or axe only needs Efficiency. An axe can receive Sharpness from an anvil, but the vanilla enchanting table cannot offer it for an axe.

If you also select **Unbreaking**, a sword in **Any** mode keeps either Sharpness or Unbreaking. In **All** mode it needs both on the same sword. Books can roll any enchantment available at the table. Enchantments unavailable at the table, such as Mending in vanilla, are ignored even for books.

| Setting | Effect |
| --- | --- |
| Any (default) | Keep a result with at least one eligible selection at the requested level. |
| All | Keep a result only when all eligible selections appear together. **Partial matches will be ground off.** |
| Minimum level | Applies to each selection, capped at its own maximum. A setting of 3 accepts Fortune III and Silk Touch I in Any mode. |
| Reroll limit | Zero means unlimited. A positive limit caps misses. A matching offer can still be purchased when the limit is reached. |
| Action delay | Defaults to 4 ticks. Increase it if a server is slow to update menus. |

Each [enchanting table offer](https://minecraft.wiki/w/Enchanting_table_mechanics) reveals a single clue. The module prefers the highest-level affordable matching clue, breaking ties by lapis cost. If none of the clues match, it buys the cheapest affordable reroll. After purchase it checks **all** enchantments, including hidden bonuses, before using the grindstone.

In All mode, a matching clue is a candidate. The remaining enchantments are unknown until purchase. A specific combination or level may be impossible for your item and bookshelf setup. If two eligible selections conflict, such as Sharpness and Smite on a sword, All mode stops before spending XP or lapis. Use a finite limit to protect your XP and lapis.

## Stops and pauses

- If a matching clue appears and no matching option is affordable, the module returns the item and stops. Gather the required levels or lapis and enable it again. Enchanting anything else can change the offers.
- With zero levels, or too few levels for a reroll, it pauses. You can switch slots to collect XP. Keep the target in its original slot and reselect that slot once you have enough XP.
- Running out of lapis, changing the target, unexpectedly closing a menu, or losing access to a station stops the run. The module never begins by grinding an already enchanted item.
- The module spends real XP and lapis. Grinding removes non-curse enchantments and can reset anvil repair costs. It only returns some XP. Use a backup or a disposable item for your first test.

## Build from source

The Bash build script needs a Java 25 JDK, `jq`, `unzip`, and the game libraries from a Prism Launcher installation. Launch your chosen Minecraft version in Prism once so its libraries are available. From the repository root, set the paths for your installation and run the script.

```bash
export JAVA_HOME="/path/to/jdk-25"
export PRISM_HOME="/path/to/PrismLauncher"
export MC_JAR="$PRISM_HOME/libraries/com/mojang/minecraft/26.2/minecraft-26.2-client.jar"
export METEOR_JAR="/path/to/meteor-client-26.2-35.jar"
./build.sh
```

For 26.3, point both JAR variables at the corresponding 26.3 files. The script compiles the add-on, packages `build/enchant-loop-<version>.jar`, and runs the planner tests, including 1,280 combinations of XP, lapis and matching offers. Set `BUILD_DIR` to change the output directory.

## Publish a release

Push a new version tag on the commit you want to ship. For example, to publish version 1.2.0, run the following commands.

```bash
git tag v1.2.0
git push origin v1.2.0
```

[Build and release](https://github.com/DanielDe8/meteor-enchant-loop/actions/workflows/release.yml) verifies the compile dependencies, builds with Java 25, runs the planner tests and checks the JAR. The tag sets both the filename and the version inside `fabric.mod.json`. The example above publishes `enchant-loop-1.2.0.jar` as a GitHub Release asset. Local builds use the version in the source file unless you set `RELEASE_VERSION`.

The leading `v` is optional. Tags such as `v1.2.0-rc.1` create prereleases. To test a build without publishing, choose **Actions → Build and release → Run workflow** and enter a version tag. Download the resulting artifact from the run summary.
