package me.brawl;

import java.util.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.*;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionEffectTypeCategory;

public class Listeners implements Listener {
    private final BrawlPlugin plugin;
    private final Map<UUID, Integer> combo = new HashMap<>();
    private final Map<UUID, UUID> lastTarget = new HashMap<>();

    Listeners(BrawlPlugin plugin) { this.plugin = plugin; }

    @EventHandler public void click(InventoryClickEvent ev) {
        if (!(ev.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        ev.setCancelled(true);
        Player p = (Player) ev.getWhoClicked();
        int slot = ev.getRawSlot();
        Element next = Menu.BAR.contains(slot) ? Element.values()[Menu.BAR.indexOf(slot)] : null;
        if (next == null && slot != Menu.SELECT) return;
        if (plugin.element(p) != null && !p.isOp()) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (next != null) Menu.open(p, next);
            else {
                plugin.choose(p, menu.shown);
                p.closeInventory();
                p.sendMessage(net.kyori.adventure.text.Component.text("You are now " + menu.shown.title + "!", menu.shown.color)
                        .decorate(net.kyori.adventure.text.format.TextDecoration.BOLD));
                plugin.weapons.clear(p); // always follow up with the weapon menu
                plugin.weapons.openChoice(p);
            }
        });
    }

    @EventHandler public void drag(InventoryDragEvent ev) {
        if (ev.getView().getTopInventory().getHolder() instanceof Menu) ev.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void damage(EntityDamageEvent ev) {
        if (!(ev.getEntity() instanceof Player p)) return;
        if (plugin.powers.busy(p) || plugin.powers.shielded.remove(p.getUniqueId())) { ev.setCancelled(true); return; }
        Element e = plugin.progress.passive(p);
        if (e == null) return;
        DamageCause c = ev.getCause();
        if (e == Element.EMBER && (c == DamageCause.FIRE || c == DamageCause.FIRE_TICK || c == DamageCause.LAVA || c == DamageCause.HOT_FLOOR)) {
            ev.setCancelled(true); p.setFireTicks(0);
        }
        if (e == Element.GALE && (c == DamageCause.FALL || c == DamageCause.FLY_INTO_WALL)) ev.setCancelled(true);
        if (e == Element.STONE && (c == DamageCause.ENTITY_EXPLOSION || c == DamageCause.BLOCK_EXPLOSION)) ev.setDamage(ev.getDamage() * 0.6);
    }

    private final Set<UUID> charged = new HashSet<>();

    // read the attack charge before the swing resets it
    @EventHandler public void preAttack(io.papermc.paper.event.player.PrePlayerAttackEntityEvent ev) {
        UUID id = ev.getPlayer().getUniqueId();
        if (ev.getPlayer().getAttackCooldown() >= 0.9f) charged.add(id); else charged.remove(id);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void melee(EntityDamageByEntityEvent ev) {
        if (plugin.powers.abilityDamage) return;
        if (!(ev.getDamager() instanceof Player p) || !(ev.getEntity() instanceof LivingEntity t)) return;
        if (plugin.powers.busy(p)) { ev.setCancelled(true); return; }
        if (ev.getCause() != DamageCause.ENTITY_ATTACK) return;
        if (t instanceof Player o && plugin.progress.passive(o) == Element.STONE && o.isSneaking()) {
            plugin.powers.abilityDamage = true;
            try { p.damage(ev.getDamage() * 0.25, o); } finally { plugin.powers.abilityDamage = false; }
        }
        Element e = plugin.progress.passive(p);
        if (e == null || !charged.contains(p.getUniqueId())) return; // only charged hits count
        boolean same = t.getUniqueId().equals(lastTarget.put(p.getUniqueId(), t.getUniqueId()));
        int hits = combo.merge(p.getUniqueId(), 1, Integer::sum);
        switch (e) {
            case EMBER -> Powers.boost(p, "kindle", 3, org.bukkit.attribute.Attribute.MOVEMENT_SPEED, 0.2, org.bukkit.attribute.AttributeModifier.Operation.MULTIPLY_SCALAR_1);
            case THORN -> { if (t.hasPotionEffect(PotionEffectType.SLOWNESS)) ev.setDamage(ev.getDamage() * 1.2); }
            case VOLT -> {
                long[] cd = plugin.ready.get(p.getUniqueId());
                if (hits % 3 == 0 && cd != null) for (int i = 0; i < cd.length; i++) cd[i] -= 2000;
                if (hits % 5 == 0) plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (t.isDead()) return;
                    t.getWorld().strikeLightningEffect(t.getLocation());
                    t.setNoDamageTicks(0);
                    plugin.powers.abilityDamage = true;
                    try { t.damage(2, p); } finally { plugin.powers.abilityDamage = false; }
                });
            }
            case DAWN -> { if (hits % 5 == 0) Powers.heal(p, 1); }
            case UMBRA -> { if (t instanceof Player) Powers.effect(t, PotionEffectType.GLOWING, 5, 1); }
            default -> {}
        }
    }

    @EventHandler(ignoreCancelled = true) public void food(PlayerItemConsumeEvent ev) {
        Player p = ev.getPlayer();
        if (plugin.progress.passive(p) != Element.DAWN) return;
        float before = p.getSaturation();
        boolean golden = ev.getItem().getType().name().endsWith("GOLDEN_APPLE");
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            float gained = p.getSaturation() - before;
            if (gained > 0) p.setSaturation(Math.min(p.getFoodLevel(), p.getSaturation() + gained * 0.5f));
            if (golden) Powers.effect(p, PotionEffectType.ABSORPTION, 120, 4);
        });
    }

    @EventHandler public void potion(EntityPotionEffectEvent ev) {
        if (!(ev.getEntity() instanceof Player p) || ev.getCause() != EntityPotionEffectEvent.Cause.POTION_DRINK) return;
        var effect = ev.getNewEffect();
        if (effect == null || plugin.progress.passive(p) != Element.ARCANE || effect.getType().getCategory() != PotionEffectTypeCategory.BENEFICIAL) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> p.addPotionEffect(effect.withDuration(effect.getDuration() * 3 / 2)));
    }

    @EventHandler public void move(PlayerMoveEvent ev) {
        Player p = ev.getPlayer();
        if (plugin.progress.passive(p) != Element.THORN || !p.isSneaking()) return;
        var ahead = p.getLocation().getDirection().setY(0);
        if (ahead.lengthSquared() > 0.01 && p.getLocation().add(ahead.normalize().multiply(0.5)).getBlock().getType().isSolid()) {
            p.setVelocity(p.getVelocity().setY(0.25));
            p.setFallDistance(0);
        }
    }

    // Shortcuts: sneak + F = power 1, sneak + Q = power 2
    @EventHandler public void swap(PlayerSwapHandItemsEvent ev) {
        Player p = ev.getPlayer();
        if (!p.isSneaking() || plugin.element(p) == null) return;
        ev.setCancelled(true);
        plugin.use(p, 0);
    }

    @EventHandler public void drop(PlayerDropItemEvent ev) {
        Player p = ev.getPlayer();
        if (!p.isSneaking() || plugin.element(p) == null || p.getOpenInventory().getTopInventory().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING) return;
        ev.setCancelled(true);
        plugin.use(p, 1);
    }

    @EventHandler public void death(PlayerDeathEvent ev) { plugin.powers.cleanup(ev.getEntity()); }

    @EventHandler public void quit(PlayerQuitEvent ev) {
        plugin.powers.cleanup(ev.getPlayer());
        combo.remove(ev.getPlayer().getUniqueId());
        lastTarget.remove(ev.getPlayer().getUniqueId());
    }
}
