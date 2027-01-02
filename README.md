# ElementBrawl Plus (Paper 26.3, Java 25)
Build: push to GitHub (workflow included) or run: mvn package
Use this jar INSTEAD of the basic one, not alongside it.

New players choose an element on join. /power 1 is unlocked; 2 and the ultimate come from /brawl skills.
Skill points: +1 per player kill (same victim once per 10 min) or per Skill Tome.
Reroll Core: every 3rd kill, or craft it. Right-click to get a random element.

Reroll Core recipe (A amethyst shard, D diamond, E ender pearl):  ADA / DED / ADA
Skill Tome recipe (G gold ingot, L lapis, B book):                GLG / LBL / GLG

Op commands: /brawl select, /brawl reset, /brawl give reroll|tome
Texture pack: put ElementBrawl-TexturePack.zip in your resourcepacks folder.

## Version 3
/shop, /balance, /pay <player> <amount>, /bounty <player> <amount>, /bounty list, /withdraw <points>
Op: /creep <1-4>, /eco <player> <amount>
Creep rewards: $10, $25, $60, $150. Each worn or held item has a 2% drop chance.

## Version 4: Aghanims
Right-click or /power 4. Op: /aghanim <element>
Recipe (N netherite scrap, D diamond block, X core):  NDN / DXD / NDN
Cores: Ember magma block, Tide heart of the sea, Thorn moss block, Volt lightning rod, Stone obsidian,
Gale breeze rod, Dawn glowstone, Umbra echo shard, Arcane enchanting table, Wyrm dragon's breath.

## Version 5
/mythics, /item <1-4> (Refresher, Lotus, Madness, Blink)
Op: /spawncreeps <tier> <amount>, /epic <refresher|lotus|madness|blink|piercing|waterbook>
Skill point cap: 20. Recipes are in Epics.java (shape strings, top row / middle / bottom).
Debuff: 3 deaths in 30 min = 10 min. Ember sinks and is hurt in water (Water Protection stops it),
Tide/Thorn +50% fire damage, Volt hurt in water, Stone +50% blast, Gale slowness, Dawn weak at night,
Umbra weak by day, Arcane no elixir regen, Wyrm mining fatigue.

## Version 6
Elements: Pyro, Hydro, Dendro, Electro, Anemo, Geo, Helio, Erebo, Etherio, Draco.
Op: /randomize aghanim, /relic <stormbreaker|hammer|dragonbane>, /aghanim <element>
/item 5 Power of Lightning, /item 6 Dragon Style, sneak + right-click Dragon's Bane drinks its breath.
/brawl hud toggles icon cooldown bars (texture pack required). Aghanim recipes were removed.

## Version 7
/mythics (ops click to take, others click for recipes), /recipe (also /recipes), /skillpoints, /skilltree
Each Aghanim exists once. Op: /aghanim reset clears the record.

## Version 8
Cooldowns match the cooldown chart. Art bars are on by default (texture pack needed); /brawl hud switches to text.

## Version 12
/attack 1, /brawl weapon, /brawlconfig (op). Reroll Core is now the Crystal of Elements. Spears are banned.

## Version 13
/brawl second (needs the Dragon Egg). Skill Tomes drop on death. The new texture pack is needed for the 3D giant models.

## Version 14
Killers below level 5 take the level directly. Otherwise a Skill Tome drops; drop any item next to it to force it into your inventory.

## Version 15
Scythes: craft with MMM /   S /  S (M material, S stick). Books of Reaping and Spewing go on in an anvil. New texture pack needed.

## Version 21
/menu opens the button menu. Bow beams, trident storm, dual wield, wind charge boost.
