package me.brawl;

import org.bukkit.Material;

public enum Weapon {
    CROSSBOW("Crossbow", Material.CROSSBOW, 5, "Shots deal 1.2x damage.", "Giant Ballista: 15s, left click to fire heavy piercing arrows."),
    AXE("Axe", Material.NETHERITE_AXE, 7, "Every 5th crit stuns for 1s.", "Titan Axe: aim three slams that hit everything in front of you."),
    BOW("Bow", Material.BOW, 8, "After 4 full shots, arrows pierce and home until you are hit.", "Beam Volley: three powerful beams."),
    TRIDENT("Trident", Material.TRIDENT, 5, "Sword speed, disables shields, stuns 20% of hits. In a thunderstorm every hit strikes.", "Storm Call: a real thunderstorm for 20s."),
    WINDCHARGE("Wind Charge", Material.WIND_CHARGE, 3, "Your wind charges launch you 1.5x as hard. Hit enemies with them to charge.", "Cyclone Core: a giant wind charge."),
    COBWEB("Cobweb", Material.COBWEB, 10, "Permanent Weaving. Every 10th sword hit webs your target.", "Spider's Snare: web every enemy around you."),
    FIST("Fist", Material.LEATHER, 6, "Full-strength punches deal 1 heart. Spam does nothing.", "Giant Gloves: left, right, uppercut, slam."),
    SWORD("Sword", Material.NETHERITE_SWORD, 5, "Every 3rd hit in a row is followed by three critical hits.", "Dual Wield: two swords and 1.5x damage for 8s, shield set aside."),
    PICKAXE("Pickaxe", Material.NETHERITE_PICKAXE, 5, "Swings and hits like a netherite axe, wears 1.5x as fast.", "Giant Palm: 3.5 hearts."),
    SHOVEL("Shovel", Material.NETHERITE_SHOVEL, 5, "Sword damage and speed.", "Burial: sinks the target for 3s. Mining breaks free.");

    public final String title, passive, active;
    public final Material icon;
    public final int hits;

    Weapon(String title, Material icon, int hits, String passive, String active) {
        this.title = title; this.icon = icon; this.hits = hits; this.passive = passive; this.active = active;
    }
}
