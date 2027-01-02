package me.brawl;

import org.bukkit.Material;
import org.bukkit.Particle;
import net.kyori.adventure.text.format.NamedTextColor;

public enum Element {
    EMBER("Pyro", Material.BLAZE_POWDER, NamedTextColor.GOLD, Particle.FLAME,
        new String[]{"Fireproof|No fire damage; Regeneration in lava.", "Momentum|Hits add a stacking Speed I boost for 3s."},
        new String[]{"Flame Lash|3 hearts, 5s wither and a burn nothing blocks (8 blocks).", "Cross Dash|Dash forward, dealing 2 hearts to enemies you pass.", "Firebird Slam|Leap, then slam down: 5 hearts and fire within 5 blocks."},
        new int[]{8, 12, 20}),
    TIDE("Hydro", Material.HEART_OF_THE_SEA, NamedTextColor.BLUE, Particle.SPLASH,
        new String[]{"Aquatic|Breathe underwater and swim faster.", "Flow|Sneaking in water heals you slowly."},
        new String[]{"Surge|A wave in front of you: 2 hearts, knockback and Slowness.", "Bubble Shield|Block the next hit on you or an aimed teammate (8s).", "Tidal Burst|Heal allies 4 hearts and slow enemies within 7 blocks."},
        new int[]{10, 14, 22}),
    THORN("Dendro", Material.VINE, NamedTextColor.DARK_GREEN, Particle.HAPPY_VILLAGER,
        new String[]{"Climber|Sneak against a wall to climb it.", "Predator|+20% melee damage to slowed enemies."},
        new String[]{"Vine Hook|Pull yourself to a block, or yank an aimed player to you.", "Seed Pod|Trap enemies in a tree: rooted, poisoned and weakened.", "Blight|Poison and reveal all enemies within 10 blocks."},
        new int[]{9, 15, 24}),
    VOLT("Electro", Material.NETHER_STAR, NamedTextColor.YELLOW, Particle.ELECTRIC_SPARK,
        new String[]{"Ghost Current|With Speed you gain an extra level and turn invisible.", "Charge|Every 3rd hit cuts cooldowns; every 5th calls lightning."},
        new String[]{"Spark Rocket|Yellow thunder rocket, 2 hearts. 2 charges.", "Overdrive|Burst forward and gain Speed II for 4s.", "Triple Strike|Three dashes: 2 hearts, lightning and 1s stun on contact."},
        new int[]{4, 12, 16}),
    GALE("Anemo", Material.FEATHER, NamedTextColor.WHITE, Particle.CLOUD,
        new String[]{"Featherfall|No fall damage.", "Double Jump|Jump twice, every 8s. No wall-crash damage."},
        new String[]{"Sky Dash|Dash forward, cutting enemies for 2.5 hearts.", "Downdraft|Your next hit flings the enemy up, then slams it down.", "Cyclone|A huge tornado lifts you and your enemies, hurting and weakening armour."},
        new int[]{7, 14, 22}),
    STONE("Geo", Material.EMERALD, NamedTextColor.GREEN, Particle.COMPOSTER,
        new String[]{"Sturdy|40% less knockback and explosion damage.", "Parry|While sneaking, reflect 25% of melee damage."},
        new String[]{"Earth Rush|Charge: 2 hearts and root for 2.5s.", "Stomp|Slam. A direct landing deals double damage and stuns.", "Arena|Ring: enemies are slowed and silenced, you resist."},
        new int[]{11, 16, 25}),
    DAWN("Helio", Material.GLOWSTONE_DUST, NamedTextColor.YELLOW, Particle.END_ROD,
        new String[]{"Well Fed|1.5x saturation; golden apples give Absorption IV.", "Drain|Every 5th melee hit heals 1 heart."},
        new String[]{"Healing Orb|Heal yourself and teammates within 6 blocks for 3 hearts.", "Light Volley|Fire 3 light beams, 1.5 hearts each.", "Ascend|5s untouchable while healing allies; you cannot attack."},
        new int[]{15, 18, 28}),
    UMBRA("Erebo", Material.ECHO_SHARD, NamedTextColor.DARK_AQUA, Particle.SCULK_SOUL,
        new String[]{"Tracker|The last player you hit glows for 5s.", "Soul Haste|Near sculk: Haste II and +1 attack damage."},
        new String[]{"Snare|Seat the aimed enemy in a boat and drag them to you.", "Shriek|Sonic boom in front of you for 4 hearts.", "Deep Bite|Vanish 3s, then erupt: 5 hearts within 4 blocks."},
        new int[]{12, 14, 25}),
    ARCANE("Etherio", Material.ENCHANTED_BOOK, NamedTextColor.LIGHT_PURPLE, Particle.WITCH,
        new String[]{"Elixir|Powers cost Elixir (max 60). +1/s, +2/s while sneaking.", "Potion Master|Potions you drink last 1.5x longer."},
        new String[]{"Meteor|12 Elixir, no cooldown. Explosion at your aim; launches you back.", "Arcane Daggers|Toggle. Each left click costs 6 Elixir: 1.5 hearts.", "Mimic|40 Elixir. Copy the power 3 of the player you aim at."},
        new int[]{0, 0, 0}),
    WYRM("Vampirio", Material.REDSTONE, NamedTextColor.DARK_RED, Particle.DAMAGE_INDICATOR,
        new String[]{"Lifesteal|Every 5th hit steals half a heart.", "Night Blood|Takes 1.5x fire damage, glows in sunlight, 9 hearts."},
        new String[]{"Bloodborne|Next hit: target drops to 8 hearts, you rise to 11.", "Bonedry|Ring: Weakness and Wither for 10s.", "Amplify|Lose a heart for Strength II and 1.5x attack speed."},
        new int[]{8, 14, 24});

    public final String title; public final Material icon; public final NamedTextColor color; public final Particle particle;
    public final String[] passives, actives; public final int[] cooldowns;

    Element(String title, Material icon, NamedTextColor color, Particle particle, String[] passives, String[] actives, int[] cooldowns) {
        this.title = title; this.icon = icon; this.color = color; this.particle = particle;
        this.passives = passives; this.actives = actives; this.cooldowns = cooldowns;
    }

    public String weakness() {
        return switch (this) {
            case EMBER -> "Hydrophobic: water hurts you";
            case TIDE, THORN -> "Takes 1.5x fire damage";
            case VOLT -> "Hydrophobic (but immune to fire)";
            case GALE -> "-1 damage on hits that aren't critical";
            case STONE -> "Permanent Slowness I";
            case UMBRA -> "Glows in sunlight";
            case ARCANE -> "Only 9 hearts";
            case WYRM -> "1.5x fire, glows in sun, 9 hearts";
            default -> "None";
        };
    }
}
