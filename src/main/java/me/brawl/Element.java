package me.brawl;

import org.bukkit.Material;
import org.bukkit.Particle;
import net.kyori.adventure.text.format.NamedTextColor;

public enum Element {
    EMBER("Pyro", Material.BLAZE_POWDER, NamedTextColor.GOLD, Particle.FLAME,
        new String[]{"Fireproof|You take no fire or lava damage.", "Momentum|Melee hits give you Speed I for 3s."},
        new String[]{"Flame Lash|Burn the enemy you aim at (8 blocks) for 3 hearts.", "Cross Dash|Dash forward, dealing 2 hearts to enemies you pass.", "Firebird Slam|Leap, then slam down: 5 hearts and fire within 5 blocks."},
        new int[]{8, 12, 20}),
    TIDE("Hydro", Material.HEART_OF_THE_SEA, NamedTextColor.BLUE, Particle.SPLASH,
        new String[]{"Aquatic|Breathe underwater and swim faster.", "Flow|Sneaking in water heals you slowly."},
        new String[]{"Surge|A wave in front of you: 2 hearts, knockback and Slowness.", "Bubble Shield|Block the next hit on you or an aimed teammate (8s).", "Tidal Burst|Heal allies 4 hearts and slow enemies within 7 blocks."},
        new int[]{10, 14, 22}),
    THORN("Dendro", Material.VINE, NamedTextColor.DARK_GREEN, Particle.HAPPY_VILLAGER,
        new String[]{"Climber|Sneak against a wall to climb it.", "Predator|+20% melee damage to slowed enemies."},
        new String[]{"Vine Hook|Pull yourself to a block, or yank an aimed player to you.", "Seed Pod|Drag enemies around your aim point together and slow them.", "Blight|Poison and reveal all enemies within 10 blocks."},
        new int[]{9, 15, 24}),
    VOLT("Electro", Material.NETHER_STAR, NamedTextColor.YELLOW, Particle.ELECTRIC_SPARK,
        new String[]{"Ghost Current|While you have Speed you are invisible (armour still shows).", "Charge|Every 3rd melee hit cuts your cooldowns by 2s."},
        new String[]{"Spark Bolt|Instant beam (20 blocks): 3 hearts where it lands.", "Overdrive|Burst forward and gain Speed II for 4s.", "Triple Strike|Three quick dashes, 2 hearts per dash on contact."},
        new int[]{6, 12, 16}),
    GALE("Anemo", Material.FEATHER, NamedTextColor.WHITE, Particle.CLOUD,
        new String[]{"Featherfall|No fall damage.", "Glider's Grace|No damage from flying into walls."},
        new String[]{"Sky Dash|Dash forward, cutting enemies for 2.5 hearts.", "Downdraft|Leap high, then slam: 3 hearts within 4 blocks.", "Cyclone|A tornado flies forward, lifting and hurting enemies."},
        new int[]{7, 14, 22}),
    STONE("Geo", Material.EMERALD, NamedTextColor.GREEN, Particle.COMPOSTER,
        new String[]{"Sturdy|40% less knockback and explosion damage.", "Parry|While sneaking, reflect 25% of melee damage."},
        new String[]{"Earth Rush|Charge forward: 2 hearts and pin enemies.", "Stomp|Hop and slam; gain Absorption for each use that hits.", "Arena|A 7-block ring for 10s that players cannot walk out of."},
        new int[]{11, 16, 25}),
    DAWN("Helio", Material.GLOWSTONE_DUST, NamedTextColor.YELLOW, Particle.END_ROD,
        new String[]{"Well Fed|Food gives a little extra saturation.", "Drain|Every 5th melee hit heals 1 heart."},
        new String[]{"Healing Orb|Heal yourself and teammates within 6 blocks for 3 hearts.", "Light Volley|Fire 3 light beams, 1.5 hearts each.", "Ascend|5s untouchable while healing allies; you cannot attack."},
        new int[]{15, 18, 28}),
    UMBRA("Erebo", Material.ECHO_SHARD, NamedTextColor.DARK_AQUA, Particle.SCULK_SOUL,
        new String[]{"Tracker|The last player you hit glows for 5s.", "Soul Haste|Using abilities gives you Haste II."},
        new String[]{"Snare|Pull the aimed enemy to you.", "Shriek|Hit everyone in front of you for 3 hearts.", "Deep Bite|Vanish 3s, then erupt: 5 hearts within 4 blocks."},
        new int[]{12, 14, 25}),
    ARCANE("Etherio", Material.ENCHANTED_BOOK, NamedTextColor.LIGHT_PURPLE, Particle.WITCH,
        new String[]{"Elixir|Powers cost Elixir (max 60). +1/s, +2/s while sneaking.", "Potion Master|Potions you drink last 1.5x longer."},
        new String[]{"Meteor|12 Elixir. Explosion at your aim point; knocks you back.", "Arcane Beam|6 Elixir. Instant beam for 2 hearts.", "Mimic|40 Elixir. Cast the ultimate of the player you aim at."},
        new int[]{12, 15, 35}),
    WYRM("Draco", Material.DRAGON_BREATH, NamedTextColor.DARK_PURPLE, Particle.PORTAL,
        new String[]{"Rage|Below 5 hearts you deal +20% melee damage.", "Outrage|Repeated hits on one target deal up to +15% more."},
        new String[]{"Dragon Leap|Leap forward; 2 hearts to enemies where you aim to go.", "Exile|Launch the aimed enemy far away and blind them.", "Rampage|Fly for 8s with Strength I and Resistance I."},
        new int[]{8, 14, 24});

    public final String title; public final Material icon; public final NamedTextColor color; public final Particle particle;
    public final String[] passives, actives; public final int[] cooldowns;

    Element(String title, Material icon, NamedTextColor color, Particle particle, String[] passives, String[] actives, int[] cooldowns) {
        this.title = title; this.icon = icon; this.color = color; this.particle = particle;
        this.passives = passives; this.actives = actives; this.cooldowns = cooldowns;
    }

    public Element weakTo() {
        return switch (this) {
            case EMBER -> TIDE; case TIDE -> THORN; case THORN -> EMBER;
            case VOLT -> STONE; case STONE -> GALE; case GALE -> VOLT;
            case DAWN -> UMBRA; case UMBRA -> DAWN;
            case WYRM -> ARCANE; case ARCANE -> null;
        };
    }
}
