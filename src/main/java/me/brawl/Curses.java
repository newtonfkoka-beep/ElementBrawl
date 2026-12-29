package me.brawl;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;

/** 3 deaths within 30 minutes gives a 10 minute elemental debuff. */
public class Curses implements Listener {
    private final BrawlPlugin plugin;
    private final Map<UUID, List<Long>> deaths = new HashMap<>();
    private final Map<UUID, Long> cursed = new HashMap<>();

    Curses(BrawlPlugin plugin) { this.plugin = plugin; }

    private boolean active(Player p) { return cursed.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis(); }

    @EventHandler public void death(PlayerDeathEvent ev) {
        Player p = ev.getEntity();
        long now = System.currentTimeMillis();
        List<Long> list = deaths.computeIfAbsent(p.getUniqueId(), k -> new ArrayList<>());
        list.removeIf(t -> now - t > 1_800_000);
        list.add(now);
        if (list.size() < 3) return;
        list.clear();
        cursed.put(p.getUniqueId(), now + 600_000);
        p.sendMessage(Component.text("You have died too often. Your element is weakened for 10 minutes.", NamedTextColor.DARK_RED));
    }

    private int waterProtection(Player p) {
        int total = 0;
        for (ItemStack s : p.getInventory().getArmorContents())
            if (s != null && s.hasItemMeta())
                total += s.getItemMeta().getPersistentDataContainer().getOrDefault(plugin.epics.water, PersistentDataType.INTEGER, 0);
        return total;
    }

    @EventHandler(ignoreCancelled = true) public void damage(EntityDamageEvent ev) {
        if (!(ev.getEntity() instanceof Player p)) return;
        // Water Protection: 8% less per level (max 64%) against drowning and Tide attacks
        boolean fromTide = ev instanceof EntityDamageByEntityEvent hit && hit.getDamager() instanceof Player a && plugin.element(a) == Element.TIDE;
        if (fromTide || ev.getCause() == DamageCause.DROWNING)
            ev.setDamage(ev.getDamage() * (1 - Math.min(0.64, waterProtection(p) * 0.08)));
        if (!active(p)) return;
        Element e = plugin.element(p);
        DamageCause c = ev.getCause();
        boolean fire = c == DamageCause.FIRE || c == DamageCause.FIRE_TICK || c == DamageCause.LAVA;
        boolean blast = c == DamageCause.ENTITY_EXPLOSION || c == DamageCause.BLOCK_EXPLOSION;
        if ((e == Element.TIDE || e == Element.THORN) && fire) ev.setDamage(ev.getDamage() * 1.5);
        if (e == Element.STONE && blast) ev.setDamage(ev.getDamage() * 1.5);
    }

    /** Once a second. */
    void tick(Player p) {
        Element e = plugin.element(p);
        if (e == null || p.isDead() || !active(p)) return;
        long time = p.getWorld().getTime();
        switch (e) {
            case EMBER -> {
                if (p.isInWater() && waterProtection(p) == 0) {
                    p.setSwimming(false);
                    p.setVelocity(p.getVelocity().setY(-0.4));
                    p.damage(2);
                }
            }
            case VOLT -> { if (p.isInWater()) p.damage(2); }
            case GALE -> Powers.effect(p, PotionEffectType.SLOWNESS, 2, 1);
            case DAWN -> { if (time > 13000) Powers.effect(p, PotionEffectType.WEAKNESS, 2, 1); }
            case UMBRA -> { if (time < 12000) Powers.effect(p, PotionEffectType.WEAKNESS, 2, 1); }
            case ARCANE -> plugin.elixir.merge(p.getUniqueId(), -1, (a, b) -> Math.max(0, a + b));
            case WYRM -> Powers.effect(p, PotionEffectType.MINING_FATIGUE, 2, 1);
            default -> {}
        }
    }
}
