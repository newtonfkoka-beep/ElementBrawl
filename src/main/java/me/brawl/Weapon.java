package me.brawl;

import org.bukkit.Material;

public enum Weapon {
    CROSSBOW("Crossbow", Material.CROSSBOW, 5, "Shots deal 1.2x damage.", "Giant Ballista: rapid piercing arrows that hit twice as hard."),
    AXE("Axe", Material.NETHERITE_AXE, 7, "Every 5th crit stuns for 1s.", "Titan Axe: three slams that damage, stun and disable shields."),
    BOW("Bow", Material.BOW, 8, "After 4 full shots, your next 4 arrows pierce and home.", "Hex Arrows: for 10s, arrows apply a random debuff."),
    TRIDENT("Trident", Material.TRIDENT, 5, "Swings like a sword, disables shields, 5% chance of stunning lightning.", "Tidal Crash: a wave that flings and slows."),
    WINDCHARGE("Wind Charge", Material.WIND_CHARGE, 3, "Hold wind charges to double jump and stomp enemies.", "Cyclone Core: a giant wind charge."),
    COBWEB("Cobweb", Material.COBWEB, 10, "Permanent Weaving. Every 10th hit webs your target.", "Spider's Snare: web every enemy around you."),
    FIST("Fist", Material.LEATHER, 6, "Full-strength punches deal 1 heart. Spam does nothing.", "Giant Gloves: left, right, uppercut, slam."),
    SWORD("Sword", Material.NETHERITE_SWORD, 5, "Every 3rd hit in a row is followed by three sweeps at 1.5x sweep damage.", "Blade Dance: 1.25x damage for 8s."),
    PICKAXE("Pickaxe", Material.NETHERITE_PICKAXE, 5, "Swings and hits like a netherite axe, wears 1.5x as fast.", "Giant Palm: 3.5 hearts."),
    SHOVEL("Shovel", Material.NETHERITE_SHOVEL, 5, "Sword damage and speed.", "Burial: sinks the target for 3s. Mining breaks free.");

    public final String title, passive, active;
    public final Material icon;
    public final int hits;

    Weapon(String title, Material icon, int hits, String passive, String active) {
        this.title = title; this.icon = icon; this.hits = hits; this.passive = passive; this.active = active;
    }
}
