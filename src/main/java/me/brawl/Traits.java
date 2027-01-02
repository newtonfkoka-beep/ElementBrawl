package me.brawl;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.generator.structure.Structure;
import org.bukkit.potion.PotionEffectType;

/** Each element's strengths and weaknesses, plus Vampirio's abilities. */
public class Traits implements Listener {
    private final BrawlPlugin plugin;
    private final Map<UUID, Long> bloodArmed = new HashMap<>();
    private final Map<UUID, Integer> hits = new HashMap<>();
    private final Map<String, Long> timed = new HashMap<>();

    Traits(BrawlPlugin plugin) { this.plugin = plugin; }

    /** Adds to max health for a while; reapplying restarts the timer. */
    private void health(LivingEntity t, String name, double amount, int seconds) {
        var a = t.getAttribute(Attribute.MAX_HEALTH);
        if (a == null) return;
        NamespacedKey key = new NamespacedKey(plugin, name);
        a.removeModifier(key);
        a.addTransientModifier(new AttributeModifier(key, amount, AttributeModifier.Operation.ADD_NUMBER));
        if (t.getHealth() > a.getValue()) t.setHealth(a.getValue());
        String id = t.getUniqueId() + name;
        long until = System.currentTimeMillis() + seconds * 1000L;
        timed.put(id, until);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (timed.getOrDefault(id, 0L) == until) a.removeModifier(key);
        }, seconds * 20L);
    }

    void bloodborne(Player p) {
        bloodArmed.put(p.getUniqueId(), System.currentTimeMillis() + 10_000);
        p.getWorld().spawnParticle(Particle.DAMAGE_INDICATOR, p.getLocation().add(0, 1, 0), 30, 0.5, 0.8, 0.5, 0.1);
    }

    private void drain(Player p, LivingEntity t) {
        var theirs = t.getAttribute(Attribute.MAX_HEALTH);
        var mine = p.getAttribute(Attribute.MAX_HEALTH);
        if (theirs == null || mine == null) return;
        if (theirs.getValue() > 16) health(t, "drained", 16 - theirs.getValue(), 15);
        NamespacedKey key = new NamespacedKey(plugin, "gorged");
        mine.removeModifier(key);
        double gain = Math.max(0, 22 - mine.getValue());
        health(p, "gorged", gain, 15);
        Powers.heal(p, gain / 2);
        t.getWorld().spawnParticle(Particle.DAMAGE_INDICATOR, t.getLocation().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0.2);
        t.getWorld().playSound(t.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1f, 0.6f);
    }

    void bonedry(Player p) {
        Location c = p.getLocation();
        for (int d = 0; d < 360; d += 5) {
            double a = Math.toRadians(d);
            c.getWorld().spawnParticle(Particle.DAMAGE_INDICATOR, c.clone().add(6 * Math.cos(a), 0.3, 6 * Math.sin(a)), 1, 0, 0, 0, 0);
        }
        for (LivingEntity t : plugin.powers.enemies(p, c, 6)) {
            Powers.effect(t, PotionEffectType.WEAKNESS, 10, 1);
            Powers.effect(t, PotionEffectType.WITHER, 10, 1);
        }
    }

    void amplify(Player p) {
        health(p, "amplify_cost", -2, 15);
        var power = p.getAttribute(Attribute.ATTACK_DAMAGE);
        NamespacedKey might = new NamespacedKey(plugin, "amplify_damage");
        if (power != null) {
            power.removeModifier(might);
            power.addTransientModifier(new AttributeModifier(might, 0.5, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            Bukkit.getScheduler().runTaskLater(plugin, () -> power.removeModifier(might), 300L);
        }
        var speed = p.getAttribute(Attribute.ATTACK_SPEED);
        if (speed == null) return;
        NamespacedKey key = new NamespacedKey(plugin, "amplify_speed");
        speed.removeModifier(key);
        speed.addTransientModifier(new AttributeModifier(key, 0.25, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        Bukkit.getScheduler().runTaskLater(plugin, () -> speed.removeModifier(key), 300L);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true) public void damage(EntityDamageEvent ev) {
        if (!(ev.getEntity() instanceof Player p)) return;
        Element e = plugin.element(p);
        DamageCause c = ev.getCause();
        boolean fire = c == DamageCause.FIRE || c == DamageCause.FIRE_TICK || c == DamageCause.LAVA
                || c == DamageCause.HOT_FLOOR || c == DamageCause.CAMPFIRE;
        if (!fire) return;
        if (e == Element.VOLT) { ev.setCancelled(true); p.setFireTicks(0); }
        else if (e == Element.TIDE || e == Element.THORN || e == Element.WYRM) ev.setDamage(ev.getDamage() * 1.5);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true) public void melee(EntityDamageByEntityEvent ev) {
        if (plugin.powers.abilityDamage || ev.getCause() != DamageCause.ENTITY_ATTACK
                || !(ev.getDamager() instanceof Player p) || !(ev.getEntity() instanceof LivingEntity t)) return;
        Element e = plugin.element(p);
        if (e == Element.GALE) ev.setDamage(Math.max(0, ev.getDamage() + (ev.isCritical() ? 1 : -1)));
        if (e != Element.WYRM) return;
        if (bloodArmed.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis()) {
            bloodArmed.remove(p.getUniqueId());
            drain(p, t);
        }
        int level = plugin.progress.points(p);
        if (level >= 1 && plugin.weapons.fullHit(p) && hits.merge(p.getUniqueId(), 1, Integer::sum) % 5 == 0) {
            t.setHealth(Math.max(1, t.getHealth() - 1)); // steals half a heart, never the killing blow
            Powers.heal(p, 0.5);
        }
        // Critical (ultimate): 17% chance of triple damage, 25% with the Aghanim
        if (level >= 5 && ThreadLocalRandom.current().nextDouble() * 100 < plugin.settings.get(plugin.mythics.has(p, Element.WYRM) ? "g.critchance_agh" : "g.critchance")) {
            ev.setDamage(ev.getDamage() * plugin.settings.get(plugin.mythics.has(p, Element.WYRM) ? "g.critdamage_agh" : "g.critdamage") / 100.0);
            t.getWorld().spawnParticle(Particle.CRIT, t.getLocation().add(0, 1, 0), 60, 0.4, 0.6, 0.4, 0.5);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.6f);
            plugin.msg(p, "CRITICAL!", NamedTextColor.DARK_RED);
        }
    }

    /** Modifiers that belong to items; removing them would break the item while held. */
    private static final Set<String> ITEM_KEYS = Set.of("hammer_speed", "scythe_damage", "scythe_speed");

    void purge(Player p) { cleanse(p); }

    private void cleanse(Player p) {
        bloodArmed.remove(p.getUniqueId());
        timed.keySet().removeIf(k -> k.startsWith(p.getUniqueId().toString()));
        for (Attribute type : Registry.ATTRIBUTE) {
            var a = p.getAttribute(type);
            if (a == null) continue;
            for (AttributeModifier m : new ArrayList<>(a.getModifiers()))
                if (m.getKey().getNamespace().equals("elementbrawl") && !ITEM_KEYS.contains(m.getKey().getKey()))
                    a.removeModifier(m);
        }
        var knock = p.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
        if (knock != null) knock.setBaseValue(0);
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        if (max != null && !p.isDead() && p.getHealth() > max.getValue()) p.setHealth(max.getValue());
    }

    @EventHandler public void death(PlayerDeathEvent ev) { cleanse(ev.getEntity()); }
    @EventHandler public void respawn(org.bukkit.event.player.PlayerRespawnEvent ev) {
        Bukkit.getScheduler().runTask(plugin, () -> cleanse(ev.getPlayer()));
    }
    @EventHandler public void joined(org.bukkit.event.player.PlayerJoinEvent ev) { cleanse(ev.getPlayer()); }
    @EventHandler public void left(org.bukkit.event.player.PlayerQuitEvent ev) { cleanse(ev.getPlayer()); }

    private boolean ancientCity(Player p) {
        var at = p.getLocation();
        return p.getWorld().getStructures(at.getBlockX() >> 4, at.getBlockZ() >> 4, Structure.ANCIENT_CITY).stream()
                .anyMatch(s -> s.getBoundingBox().contains(at.toVector()));
    }

    /** Twice a second. */
    void tick(Player p) {
        Element e = plugin.element(p);
        if (e == null || p.isDead()) return;
        if (e == Element.STONE) {
            Powers.effect(p, PotionEffectType.SLOWNESS, 2, 1);
            Powers.effect(p, PotionEffectType.RESISTANCE, 2, 1);
        }
        boolean sunlit = p.getWorld().getEnvironment() == World.Environment.NORMAL && p.getWorld().getTime() < 12300
                && !p.getWorld().hasStorm() && p.getLocation().getBlock().getLightFromSky() >= 14;
        if ((e == Element.UMBRA || e == Element.WYRM) && sunlit) Powers.effect(p, PotionEffectType.GLOWING, 2, 1);
        var damage = p.getAttribute(Attribute.ATTACK_DAMAGE);
        if (damage == null) return;
        NamespacedKey city = new NamespacedKey(plugin, "city_damage");
        if (e == Element.UMBRA && ancientCity(p)) {
            if (damage.getModifier(city) == null)
                damage.addTransientModifier(new AttributeModifier(city, 3, AttributeModifier.Operation.ADD_NUMBER));
            Powers.effect(p, PotionEffectType.SPEED, 2, 2);
        } else damage.removeModifier(city);
    }
}
