package me.brawl;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

/** Weapon traits: one per player, a passive plus a charged /attack 1. Also bans spears. */
public class Weapons implements Listener, CommandExecutor {
    private static class Choice implements InventoryHolder {
        Inventory inv;
        boolean second;
        public Inventory getInventory() { return inv; }
    }

    private final BrawlPlugin plugin;
    private final NamespacedKey chosen, arrowKind, speedKey, secondKey, hexKey;
    private final Map<UUID, Integer> bowShots = new HashMap<>();
    private final Set<UUID> homingOn = new HashSet<>();
    private final Map<UUID, Long> lost = new HashMap<>(), ballista = new HashMap<>(), ballistaShot = new HashMap<>();
    private final Map<UUID, Long> hexed = new HashMap<>();
    private final Set<UUID> struck = new HashSet<>(), eggTold = new HashSet<>();
    private final Map<UUID, Integer> charge = new HashMap<>(), combo = new HashMap<>(), crits = new HashMap<>();
    private final Map<UUID, Long> lastHit = new HashMap<>(), ready = new HashMap<>(), dance = new HashMap<>(), stomping = new HashMap<>(), wear = new HashMap<>();
    private final Set<UUID> charged = new HashSet<>(), jumpGiven = new HashSet<>(), buried = new HashSet<>();
    private final Set<Block> webs = new HashSet<>();
    private final Set<Entity> props = new HashSet<>();

    Weapons(BrawlPlugin plugin) {
        this.plugin = plugin;
        chosen = new NamespacedKey(plugin, "weapon");
        arrowKind = new NamespacedKey(plugin, "arrow_kind");
        speedKey = new NamespacedKey(plugin, "trait_speed");
        secondKey = new NamespacedKey(plugin, "weapon2");
        hexKey = new NamespacedKey(plugin, "hex_arrow");
    }

    Weapon weapon(Player p) {
        String s = p.getPersistentDataContainer().get(chosen, PersistentDataType.STRING);
        try {
            Weapon w = s == null ? null : Weapon.valueOf(s);
            return w == null || plugin.settings.get("w." + w.name() + ".enabled") == 0 ? null : w;
        } catch (IllegalArgumentException ex) { return null; }
    }

    Weapon second(Player p) {
        String s = p.getPersistentDataContainer().get(secondKey, PersistentDataType.STRING);
        try { return s == null ? null : Weapon.valueOf(s); } catch (IllegalArgumentException ex) { return null; }
    }

    /** The trait whose passive works right now: you must be holding its weapon. */
    private Weapon trait(Player p) {
        Weapon first = weapon(p);
        if (first != null && holding(p, first)) return first;
        Weapon extra = second(p);
        return extra != null && extra != first && holding(p, extra) && p.getInventory().contains(Material.DRAGON_EGG) ? extra : null;
    }

    void clear(Player p) {
        p.getPersistentDataContainer().remove(secondKey);
        hexed.remove(p.getUniqueId());
        homingOn.remove(p.getUniqueId());
        bowShots.remove(p.getUniqueId());
        p.getPersistentDataContainer().remove(chosen);
        charge.remove(p.getUniqueId());
        combo.remove(p.getUniqueId());
    }

    private boolean holding(Player p, Weapon w) {
        Material m = p.getInventory().getItemInMainHand().getType();
        return switch (w) {
            case FIST -> m.isAir();
            case CROSSBOW, BOW, TRIDENT, WINDCHARGE -> m == w.icon;
            case COBWEB -> m.name().endsWith("_SWORD");
            case AXE -> m.name().endsWith("_AXE");
            default -> m.name().endsWith("_" + w.name()) && !plugin.scythes.isScythe(p.getInventory().getItemInMainHand());
        };
    }

    boolean fullHit(Player p) { return charged.contains(p.getUniqueId()); }

    private int need(Weapon w) { return plugin.settings.get("w." + w.name() + ".hits"); }
    private double passiveScale(Weapon w) { return plugin.settings.get("w." + w.name() + ".damage") / 100.0; }

    /** Damage from a weapon ability, in hearts. */
    void strike(Player p, LivingEntity t, Weapon w, double hearts) {
        double amount = hearts * 2 * plugin.settings.get("w." + w.name() + ".active") / 100.0;
        if (t instanceof Player o && plugin.element(o) == Element.WYRM) amount *= 1.05;
        t.setNoDamageTicks(0);
        plugin.powers.abilityDamage = true;
        try { t.damage(amount, p); } finally { plugin.powers.abilityDamage = false; }
    }

    private void gain(Player p, Weapon w) {
        if (weapon(p) != w) return; // only your main trait charges an active
        lastHit.put(p.getUniqueId(), System.currentTimeMillis());
        int before = charge.getOrDefault(p.getUniqueId(), 0);
        if (before >= need(w)) return;
        charge.put(p.getUniqueId(), before + 1);
        if (before + 1 >= need(w)) p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.6f);
    }

    /** A partly filled bar is lost when you are hit or stop attacking. A full one is kept. */
    private void lose(Player p) {
        Weapon w = weapon(p);
        if (w == null || w == Weapon.COBWEB || w == Weapon.WINDCHARGE) return;
        int have = charge.getOrDefault(p.getUniqueId(), 0);
        if (have == 0 || have >= need(w)) return;
        charge.remove(p.getUniqueId());
        combo.remove(p.getUniqueId());
        lost.put(p.getUniqueId(), System.currentTimeMillis() + 2000);
        p.playSound(p.getLocation(), Sound.BLOCK_GLASS_BREAK, 0.6f, 0.8f);
    }

    /** Weapon icon and an upright meter that fills from the bottom; needs the texture pack. */
    private Component meter(Player p, Weapon w, long now) {
        boolean cooling = ready.getOrDefault(p.getUniqueId(), 0L) > now;
        boolean broken = lost.getOrDefault(p.getUniqueId(), 0L) > now;
        int max = need(w), have = Math.min(max, charge.getOrDefault(p.getUniqueId(), 0));
        boolean usable = have >= max && !cooling;
        int base = 0xE900 + w.ordinal() * 16;
        int glyph = broken ? base + 13 : usable ? base + ((now / 300) % 2 == 0 ? 11 : 12) : base + have * 10 / max;
        return Component.text("  " + (char) (0xE400 + w.ordinal()) + (char) glyph, NamedTextColor.WHITE)
                .font(net.kyori.adventure.key.Key.key("brawl", "hud"))
                .append(Component.text(usable ? " READY" : "", NamedTextColor.GREEN).font(net.kyori.adventure.key.Key.key("minecraft", "default")));
    }

    Component status(Player p) {
        Weapon w = weapon(p);
        if (w == null) return Component.empty();
        long now = System.currentTimeMillis();
        if (!p.getPersistentDataContainer().has(new NamespacedKey(plugin, "text_hud"), PersistentDataType.BYTE)) return meter(p, w, now);
        Component name = Component.text("  " + w.title + " ", NamedTextColor.GOLD);
        if (lost.getOrDefault(p.getUniqueId(), 0L) > now)
            return name.append(Component.text("\u2716 CHARGE LOST", NamedTextColor.RED, net.kyori.adventure.text.format.TextDecoration.BOLD));
        long left = ready.getOrDefault(p.getUniqueId(), 0L) - now;
        if (left > 0) return name;
        int max = need(w), have = Math.min(max, charge.getOrDefault(p.getUniqueId(), 0));
        int filled = have * 10 / max;
        if (have >= max) { // glowing outline: flashes between two bright colours
            var glow = (now / 300) % 2 == 0 ? NamedTextColor.YELLOW : NamedTextColor.WHITE;
            return name.append(Component.text("\u2726[" + "\u25AE".repeat(10) + "]\u2726", glow, net.kyori.adventure.text.format.TextDecoration.BOLD));
        }
        return name.append(Component.text("[", NamedTextColor.GRAY))
                .append(Component.text("\u25AE".repeat(filled), NamedTextColor.GOLD))
                .append(Component.text("\u25AE".repeat(10 - filled), NamedTextColor.DARK_GRAY))
                .append(Component.text("]", NamedTextColor.GRAY));
    }

    // ---- selection ----

    void openChoice(Player p) { openChoice(p, false); }

    void openChoice(Player p, boolean second) { plugin.gui.weapons(p, second); }

    /** Run by the buttons of the weapon menu. */
    void choose(Player p, String name, boolean second) {
        Weapon w = Arrays.stream(Weapon.values()).filter(x -> x.name().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (w == null || plugin.settings.get("w." + w.name() + ".enabled") == 0) return;
        if (second) {
            if (w == weapon(p) || !p.getInventory().contains(Material.DRAGON_EGG) || (second(p) != null && !p.isOp())) return;
        } else if (weapon(p) != null && !p.isOp()) {
            p.sendMessage("You already have a weapon. A Crystal of Elements lets you pick again.");
            return;
        }
        plugin.traits.purge(p);
        p.getPersistentDataContainer().set(second ? secondKey : chosen, PersistentDataType.STRING, w.name());
        if (!second) charge.remove(p.getUniqueId());
        p.sendMessage(Component.text((second ? "Second passive: " : "Weapon trait: ") + w.title, NamedTextColor.GOLD));
    }

    @EventHandler public void pick(InventoryClickEvent ev) {
        if (!(ev.getView().getTopInventory().getHolder() instanceof Choice choice)) return;
        ev.setCancelled(true);
        int slot = ev.getRawSlot();
        Player p = (Player) ev.getWhoClicked();
        if (slot < 0 || slot >= Weapon.values().length || ev.getCurrentItem() == null || (!choice.second && weapon(p) != null && !p.isOp())) return;
        Weapon w = Weapon.values()[slot];
        if (choice.second) {
            if (w == weapon(p) || !p.getInventory().contains(Material.DRAGON_EGG) || (second(p) != null && !p.isOp())) return;
            p.getPersistentDataContainer().set(secondKey, PersistentDataType.STRING, w.name());
            p.sendMessage(Component.text("Second passive: " + w.title, NamedTextColor.LIGHT_PURPLE));
            Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory());
            return;
        }
        p.getPersistentDataContainer().set(chosen, PersistentDataType.STRING, w.name());
        charge.remove(p.getUniqueId());
        p.sendMessage(Component.text("Weapon trait: " + w.title, NamedTextColor.GOLD));
        Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory());
    }

    @EventHandler public void pickDrag(InventoryDragEvent ev) {
        if (ev.getView().getTopInventory().getHolder() instanceof Choice) ev.setCancelled(true);
    }

    // ---- /attack 1 ----

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (cmd.getName().equals("weapon")) {
            if (!(sender instanceof Player p) || !p.isOp() || args.length != 1 || !args[0].equalsIgnoreCase("select")) return false;
            openChoice(p);
            return true;
        }
        if (!(sender instanceof Player p) || args.length != 1 || !args[0].equals("1")) return false;
        Weapon w = weapon(p);
        if (w == null) { openChoice(p); return true; }
        if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || plugin.mythics.blocked(p) || plugin.powers.busy(p)) return true;
        long left = ready.getOrDefault(p.getUniqueId(), 0L) - System.currentTimeMillis();
        if (left > 0) { return true; }
        if (charge.getOrDefault(p.getUniqueId(), 0) < need(w)) { return true; }
        charge.remove(p.getUniqueId());
        ready.put(p.getUniqueId(), System.currentTimeMillis() + plugin.settings.get("w." + w.name() + ".cooldown") * 1000L);
        switch (w) {
            case CROSSBOW -> ballista(p);
            case AXE -> titanAxe(p);
            case BOW -> plugin.arsenal.beams(p);
            case TRIDENT -> plugin.arsenal.storm(p);
            case WINDCHARGE -> giantCharge(p);
            case COBWEB -> {
                for (LivingEntity t : plugin.powers.enemies(p, p.getLocation(), 7)) web(t.getLocation().getBlock());
            }
            case FIST -> gloves(p);
            case SWORD -> { dance.put(p.getUniqueId(), System.currentTimeMillis() + 8000); plugin.arsenal.dualWield(p); }
            case PICKAXE -> palm(p);
            case SHOVEL -> bury(p);
        }
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_TOTEM_USE, 0.6f, 1.3f);
        return true;
    }

    /** The enemy the player is aiming at, else the nearest one, else null. */
    private LivingEntity target(Player p) {
        var hit = p.getWorld().rayTraceEntities(p.getEyeLocation(), p.getEyeLocation().getDirection(), 25, 1.0, e -> Powers.enemy(p, e));
        if (hit != null && hit.getHitEntity() instanceof LivingEntity t) return t;
        return plugin.powers.enemies(p, p.getLocation(), 15).stream()
                .min(Comparator.comparingDouble(t -> t.getLocation().distanceSquared(p.getLocation()))).orElse(null);
    }

    private ItemDisplay giant(Location at, Material m, float scale) {
        ItemDisplay d = at.getWorld().spawn(at, ItemDisplay.class, x -> {
            x.setItemStack(new ItemStack(m));
            var shape = x.getTransformation();
            shape.getScale().set(scale, scale, scale);
            x.setTransformation(shape);
            x.setPersistent(false);
        });
        props.add(d);
        return d;
    }

    /** A 3D model from the texture pack, shown as an item display. */
    private ItemDisplay model(Location at, String id, float scale) {
        ItemDisplay d = giant(at, Material.PAPER, scale);
        ItemStack item = new ItemStack(Material.PAPER);
        var meta = item.getItemMeta();
        meta.setItemModel(new NamespacedKey("brawl", id));
        item.setItemMeta(meta);
        d.setItemStack(item);
        d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
        d.setTeleportDuration(2);
        return d;
    }

    private void remove(Entity... entities) {
        for (Entity e : entities) { e.remove(); props.remove(e); }
    }

    private void run(Player p, int period, int times, java.util.function.IntConsumer step, Runnable end) {
        new BukkitRunnable() {
            int i = 0;
            @Override public void run() {
                if (i >= times || !p.isOnline() || p.isDead()) { cancel(); end.run(); return; }
                step.accept(i++);
            }
        }.runTaskTimer(plugin, 0L, period);
    }

    private void ballista(Player p) {
        ballista.put(p.getUniqueId(), System.currentTimeMillis() + 15_000);
        ItemDisplay bow = model(p.getEyeLocation().add(0, 2, 0), "giant_crossbow", 2.5f);
        plugin.msg(p, "Left click to fire the ballista", NamedTextColor.GOLD);
        run(p, 2, 150, i -> bow.teleport(p.getEyeLocation().add(0, 2, 0)), () -> {
            ballista.remove(p.getUniqueId());
            remove(bow);
        });
    }

    private void fireBallista(Player p) {
        long now = System.currentTimeMillis();
        if (ballista.getOrDefault(p.getUniqueId(), 0L) < now || now - ballistaShot.getOrDefault(p.getUniqueId(), 0L) < 250
                || plugin.mythics.blocked(p)) return;
        ballistaShot.put(p.getUniqueId(), now);
        Location from = p.getEyeLocation().add(0, 2, 0);
        var aim = p.rayTraceBlocks(60);
        Location point = aim != null ? aim.getHitPosition().toLocation(p.getWorld())
                : p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(40));
        Vector dir = point.toVector().subtract(from.toVector()).normalize();
        Arrow a = p.getWorld().spawnArrow(from.clone().add(dir.clone().multiply(2)), dir, 3.2f, 0.5f);
        a.setShooter(p);
        a.setPierceLevel(5);
        a.setDamage(a.getDamage() * 2 * plugin.settings.get("w.CROSSBOW.active") / 100.0);
        a.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        a.getPersistentDataContainer().set(arrowKind, PersistentDataType.STRING, "giant");
        p.getWorld().playSound(from, Sound.ITEM_CROSSBOW_SHOOT, 1f, 1.2f);
    }

    @EventHandler public void fireClick(PlayerInteractEvent ev) {
        if (ev.getAction().isLeftClick()) fireBallista(ev.getPlayer());
    }

    /** Follows where the player looks; each slam hits everything along the whole axe. */
    private void titanAxe(Player p) {
        ItemDisplay axe = model(p.getLocation(), "giant_axe", 4f);
        run(p, 2, 36, i -> {
            Location at = p.getLocation();
            at.setPitch(0);
            Vector forward = at.getDirection().setY(0).normalize();
            Location pose = at.clone().add(forward.clone().multiply(2));
            int step = i % 12;
            pose.setPitch(step < 7 ? -25 : Math.min(90, -25 + (step - 6) * 38));
            axe.teleport(pose);
            if (step != 10) return;
            for (double d = 2; d <= 10; d += 2)
                p.getWorld().spawnParticle(Particle.EXPLOSION, at.clone().add(forward.clone().multiply(d)), 2, 0.8, 0.2, 0.8);
            p.getWorld().playSound(at, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2f, 0.7f);
            for (LivingEntity t : plugin.powers.enemies(p, at, 11)) {
                Vector to = t.getLocation().toVector().subtract(at.toVector());
                double height = Math.abs(to.getY());
                to.setY(0);
                double ahead = to.dot(forward), aside = Math.sqrt(Math.max(0, to.lengthSquared() - ahead * ahead));
                if (ahead < 0 || ahead > 10 || aside > 3 || height > 4) continue;
                if (t instanceof Player o) { o.clearActiveItem(); o.setCooldown(Material.SHIELD, 100); }
                strike(p, t, Weapon.AXE, 2.5);
                plugin.mythics.stun(t, 1000);
            }
        }, () -> remove(axe));
    }

    private void wave(Player p) {
        var sight = p.rayTraceBlocks(20);
        Location c = sight != null ? sight.getHitPosition().toLocation(p.getWorld()) : p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(15));
        Set<UUID> done = new HashSet<>();
        run(p, 2, 16, i -> {
            double r = 1 + i * 0.4;
            for (int d = 0; d < 360; d += 8)
                for (double h = 0; h < 3; h += 0.6)
                    c.getWorld().spawnParticle(Particle.SPLASH, c.clone().add(r * Math.cos(Math.toRadians(d)), h, r * Math.sin(Math.toRadians(d))), 3);
            for (LivingEntity t : plugin.powers.enemies(p, c, r))
                if (done.add(t.getUniqueId())) {
                    strike(p, t, Weapon.TRIDENT, 3);
                    t.setVelocity(new Vector(0, 1.2, 0));
                    Powers.effect(t, PotionEffectType.SLOWNESS, 5, 2);
                }
        }, () -> {});
    }

    private void giantCharge(Player p) {
        Location at = p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(2));
        Vector dir = p.getEyeLocation().getDirection().multiply(0.8);
        ItemDisplay ball = giant(at, Material.WIND_CHARGE, 4f);
        boolean[] burst = {false};
        run(p, 1, 40, i -> {
            if (burst[0]) return;
            at.add(dir);
            ball.teleport(at);
            at.getWorld().spawnParticle(Particle.CLOUD, at, 15, 1, 1, 1, 0.02);
            if (at.getBlock().isPassable() && plugin.powers.enemies(p, at, 2).isEmpty() && i < 39) return;
            burst[0] = true;
            ball.remove();
            at.getWorld().spawnParticle(Particle.GUST_EMITTER_LARGE, at, 3);
            at.getWorld().playSound(at, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 2f, 0.6f);
            for (LivingEntity t : plugin.powers.enemies(p, at, 6)) {
                strike(p, t, Weapon.WINDCHARGE, 4);
                t.setVelocity(t.getLocation().toVector().subtract(at.toVector()).setY(0).normalize().multiply(1.5).setY(1.1));
            }
        }, () -> remove(ball));
    }

    private void gloves(Player p) {
        LivingEntity t = target(p);
        if (t == null) return;
        Location at = t.getLocation();
        ItemDisplay left = model(at, "giant_glove_l", 2f);
        ItemDisplay right = model(at, "giant_glove", 2f);
        run(p, 2, 40, i -> {
            if (t.isDead()) return;
            Location mid = t.getLocation().add(0, 0.6, 0);
            Vector side = p.getLocation().getDirection().setY(0).normalize().rotateAroundY(Math.PI / 2);
            int phase = i / 8;
            double pull = 3 - (i % 8) * 0.4;
            Location l = mid.clone().add(side.clone().multiply(3)), r = mid.clone().add(side.clone().multiply(-3));
            if (phase == 0) l = mid.clone().add(side.clone().multiply(pull));
            else if (phase == 1) r = mid.clone().add(side.clone().multiply(-pull));
            else if (phase == 2) l = mid.clone().add(0, -pull, 0);
            else if (phase >= 3) { l = mid.clone().add(0, pull + 0.5, 0); r = l.clone(); }
            left.teleport(l.setDirection(mid.toVector().subtract(l.toVector()).add(new Vector(0.001, 0, 0))));
            right.teleport(r.setDirection(mid.toVector().subtract(r.toVector()).add(new Vector(0.001, 0, 0))));
            if (i % 8 != 7) return;
            strike(p, t, Weapon.FIST, phase == 4 ? 3 : 1);
            t.getWorld().spawnParticle(Particle.CRIT, mid, 30, 0.5, 0.5, 0.5, 0.3);
            t.getWorld().playSound(mid, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1.5f, 0.6f);
            if (phase == 2) t.setVelocity(new Vector(0, 0.8, 0));
        }, () -> remove(left, right));
    }

    private void palm(Player p) {
        LivingEntity t = target(p);
        if (t == null) return;
        Location at = t.getLocation().add(0, 8, 0);
        at.setPitch(0);
        at.setYaw(p.getLocation().getYaw());
        ItemDisplay hand = model(at, "giant_palm", 3.5f);
        run(p, 1, 20, i -> {
            at.subtract(0, 0.4, 0);
            hand.teleport(at);
        }, () -> {
            remove(hand);
            at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
            at.getWorld().playSound(at, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2f, 0.5f);
            for (LivingEntity near : plugin.powers.enemies(p, at, 3)) strike(p, near, Weapon.PICKAXE, 3.5);
        });
    }

    private void bury(Player p) {
        LivingEntity t = target(p);
        if (t == null) return;
        Location sunk = t.getLocation().clone();
        if (sunk.clone().subtract(0, 0.5, 0).getBlock().getType().isSolid()) sunk.subtract(0, 0.8, 0);
        t.teleport(sunk);
        buried.add(t.getUniqueId());
        plugin.mythics.root(t, 3000);
        t.getWorld().spawnParticle(Particle.BLOCK, sunk.clone().add(0, 1, 0), 60, 0.5, 0.3, 0.5, Material.DIRT.createBlockData());
        Bukkit.getScheduler().runTaskLater(plugin, () -> unbury(t), 60L);
    }

    private void unbury(LivingEntity t) {
        if (!buried.remove(t.getUniqueId())) return;
        plugin.mythics.unroot(t);
        if (!t.isDead()) t.teleport(t.getLocation().add(0, 0.9, 0));
    }

    private void web(Block b) {
        if (!b.getType().isAir()) return;
        b.setType(Material.COBWEB, false);
        webs.add(b);
        Bukkit.getScheduler().runTaskLater(plugin, () -> unweb(b), 200L);
    }

    private void unweb(Block b) {
        if (webs.remove(b) && b.getType() == Material.COBWEB) b.setType(Material.AIR, false);
    }

    // ---- hits, arrows, blocks ----

    @EventHandler public void preAttack(io.papermc.paper.event.player.PrePlayerAttackEntityEvent ev) {
        if (ev.getPlayer().getAttackCooldown() >= 0.98f) charged.add(ev.getPlayer().getUniqueId());
        else charged.remove(ev.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true) public void melee(EntityDamageByEntityEvent ev) {
        if (plugin.powers.abilityDamage) return;
        if (ev.getDamager() instanceof Player clicker) fireBallista(clicker);
        if (ev.getEntity() instanceof Player hurt) {
            Weapon w = weapon(hurt);
            if (w != null && !ev.getDamager().equals(hurt)) {
                lose(hurt);
                if (homingOn.remove(hurt.getUniqueId())) { bowShots.remove(hurt.getUniqueId()); plugin.msg(hurt, "Homing lost", NamedTextColor.RED); }
            }
        }
        if (ev.getDamager() instanceof AbstractArrow arrow) { arrowHit(ev, arrow); return; }
        if (!(ev.getDamager() instanceof Player p) || !(ev.getEntity() instanceof LivingEntity t)
                || ev.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        Weapon w = trait(p);
        if (w == null) return;
        UUID id = p.getUniqueId();
        boolean full = charged.contains(id);
        long now = System.currentTimeMillis();
        if (w == Weapon.FIST) {
            if (!full) { ev.setCancelled(true); return; }
            ev.setDamage(2 * passiveScale(w));
        }
        if (w == Weapon.PICKAXE) { ev.setDamage(10 * p.getAttackCooldown() * passiveScale(w)); wear.put(id, now); }
        if (w == Weapon.SHOVEL) {
            String tier = p.getInventory().getItemInMainHand().getType().name().split("_")[0];
            double sword = switch (tier) { case "STONE", "COPPER" -> 5; case "IRON" -> 6; case "DIAMOND" -> 7; case "NETHERITE" -> 8; default -> 4; };
            ev.setDamage(sword * passiveScale(w));
        }
        if (w == Weapon.TRIDENT || w == Weapon.AXE || w == Weapon.SWORD) ev.setDamage(ev.getDamage() * passiveScale(w));
        if (!full) return;
        if (now - lastHit.getOrDefault(id, 0L) > 5000 && w != Weapon.COBWEB) combo.remove(id);
        lastHit.put(id, now);
        int n = combo.merge(id, 1, Integer::sum);
        boolean inARow = w == Weapon.TRIDENT || w == Weapon.SWORD || w == Weapon.PICKAXE;
        if (inARow && n == 1 && w == weapon(p) && charge.getOrDefault(id, 0) < need(w)) charge.remove(id);
        switch (w) {
            case AXE -> {
                if (!ev.isCritical()) return;
                gain(p, w);
                if (crits.merge(id, 1, Integer::sum) % 5 == 0) plugin.mythics.stun(t, 1000);
            }
            case TRIDENT -> {
                gain(p, w);
                if (t instanceof Player o && o.isBlocking()) { o.clearActiveItem(); o.setCooldown(Material.SHIELD, 100); }
                boolean stun = ThreadLocalRandom.current().nextDouble() < 0.2;
                boolean storm = plugin.arsenal.storming(p);
                if (stun || storm) {
                    t.getWorld().strikeLightningEffect(t.getLocation());
                    if (storm) Bukkit.getScheduler().runTask(plugin, () -> { if (!t.isDead()) strike(p, t, Weapon.TRIDENT, 1); });
                    if (stun) plugin.mythics.stun(t, 1500);
                }
            }
            case SWORD -> {
                if (n % 3 == 0) tripleCrit(p, t, ev.isCritical() ? ev.getDamage() : ev.getDamage() * 1.5);
                if (w == weapon(p) && dance.getOrDefault(id, 0L) > now) ev.setDamage(ev.getDamage() * (1 + 0.5 * plugin.settings.get("w.SWORD.active") / 100.0));
                gain(p, w);
            }
            case COBWEB -> {
                gain(p, w);
                if (n % 10 == 0) web(t.getLocation().getBlock());
            }
            case FIST, PICKAXE, SHOVEL -> gain(p, w);
            default -> {}
        }
    }

    /** One, two, three: critical hits for exactly the sword's own critical damage. */
    private void tripleCrit(Player p, LivingEntity target, double damage) {
        for (int i = 1; i <= 3; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || p.isDead() || target.isDead() || !target.getWorld().equals(p.getWorld())
                        || target.getLocation().distanceSquared(p.getLocation()) > 25) return;
                target.getWorld().spawnParticle(Particle.CRIT, target.getLocation().add(0, 1, 0), 25, 0.3, 0.5, 0.3, 0.3);
                target.getWorld().playSound(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1f);
                target.setNoDamageTicks(0);
                plugin.powers.abilityDamage = true;
                try { target.damage(damage, p); } finally { plugin.powers.abilityDamage = false; }
            }, i * 6L);
        }
    }

    private void arrowHit(EntityDamageByEntityEvent ev, AbstractArrow arrow) {
        String kind = arrow.getPersistentDataContainer().get(arrowKind, PersistentDataType.STRING);
        if (kind == null || kind.equals("giant") || !(arrow.getShooter() instanceof Player p) || !(ev.getEntity() instanceof LivingEntity t)) return;
        if (kind.equals("crossbow")) {
            ev.setDamage(ev.getDamage() * 1.2 * passiveScale(Weapon.CROSSBOW));
            gain(p, Weapon.CROSSBOW);
        } else {
            ev.setDamage(ev.getDamage() * passiveScale(Weapon.BOW) * (kind.equals("homing") ? 1.5 : 1));
            if (kind.equals("homing")) struck.add(arrow.getUniqueId()); // stop steering so a piercing arrow flies on
            if (arrow.getPersistentDataContainer().has(hexKey, PersistentDataType.BYTE)) hex(p, t);
        }
    }

    private void hex(Player p, LivingEntity t) {
        switch (ThreadLocalRandom.current().nextInt(4)) {
            case 0 -> Powers.effect(t, PotionEffectType.WEAKNESS, 5, 1);
            case 1 -> Powers.effect(t, PotionEffectType.SLOWNESS, 5, 4);
            case 2 -> Powers.effect(t, PotionEffectType.POISON, 5, 1);
            default -> Bukkit.getScheduler().runTask(plugin, () -> { if (!t.isDead()) strike(p, t, Weapon.BOW, 3); });
        }
        t.getWorld().spawnParticle(Particle.WITCH, t.getLocation().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0);
    }

    @EventHandler(ignoreCancelled = true) public void shoot(EntityShootBowEvent ev) {
        if (!(ev.getEntity() instanceof Player p) || !(ev.getProjectile() instanceof AbstractArrow arrow) || ev.getBow() == null) return;
        Material used = ev.getBow().getType();
        Weapon w = used == Material.BOW ? Weapon.BOW : used == Material.CROSSBOW ? Weapon.CROSSBOW : null;
        UUID id = p.getUniqueId();
        boolean mine = w != null && (weapon(p) == w || (second(p) == w && p.getInventory().contains(Material.DRAGON_EGG)));
        if (!mine) return;
        if (w == Weapon.CROSSBOW) {
            arrow.getPersistentDataContainer().set(arrowKind, PersistentDataType.STRING, "crossbow");
            return;
        }
        if (ev.getForce() < 0.95f) return; // only full draws count
        boolean seek = homingOn.contains(id);
        if (!seek && bowShots.merge(id, 1, Integer::sum) >= 4) {
            bowShots.remove(id);
            homingOn.add(id);
            plugin.msg(p, "Homing on until you are hit", NamedTextColor.GOLD);
        }
        arrow.getPersistentDataContainer().set(arrowKind, PersistentDataType.STRING, seek ? "homing" : "bow");
        if (hexed.getOrDefault(id, 0L) > System.currentTimeMillis())
            arrow.getPersistentDataContainer().set(hexKey, PersistentDataType.BYTE, (byte) 1);
        gain(p, w);
        if (!seek) return;
        arrow.setPierceLevel(3);
        run(p, 1, 60, i -> {
            if (arrow.isDead() || arrow.isOnGround() || struck.contains(arrow.getUniqueId())) return;
            plugin.powers.enemies(p, arrow.getLocation(), 10).stream()
                    .min(Comparator.comparingDouble(t -> t.getLocation().distanceSquared(arrow.getLocation())))
                    .ifPresent(t -> arrow.setVelocity(t.getEyeLocation().toVector().subtract(arrow.getLocation().toVector())
                            .normalize().multiply(arrow.getVelocity().length())));
            arrow.getWorld().spawnParticle(Particle.END_ROD, arrow.getLocation(), 1, 0, 0, 0, 0);
        }, () -> struck.remove(arrow.getUniqueId()));
    }

    @EventHandler public void itemWear(PlayerItemDamageEvent ev) {
        if (System.currentTimeMillis() - wear.getOrDefault(ev.getPlayer().getUniqueId(), 0L) < 100 && ev.getItem().getType().name().endsWith("_PICKAXE"))
            ev.setDamage((int) Math.ceil(ev.getDamage() * 1.5));
    }

    /** Trait webs take 1.5x as long to break. */
    @EventHandler public void startBreak(BlockDamageEvent ev) {
        var a = ev.getPlayer().getAttribute(Attribute.BLOCK_BREAK_SPEED);
        if (a == null) return;
        NamespacedKey slow = new NamespacedKey(plugin, "tough_web");
        a.removeModifier(slow);
        if (webs.contains(ev.getBlock()))
            a.addTransientModifier(new AttributeModifier(slow, -1.0 / 3, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
    }

    @EventHandler(ignoreCancelled = true) public void broke(BlockBreakEvent ev) {
        unbury(ev.getPlayer());
        if (webs.remove(ev.getBlock())) ev.setDropItems(false);
    }

    // ---- wind charges: 1.5x launch, and hits with them charge the active ----

    @EventHandler public void windLand(ProjectileHitEvent ev) {
        if (!(ev.getEntity() instanceof AbstractWindCharge charge) || !(charge.getShooter() instanceof Player p)
                || weapon(p) != Weapon.WINDCHARGE) return;
        if (ev.getHitEntity() instanceof LivingEntity && Powers.enemy(p, ev.getHitEntity())) gain(p, Weapon.WINDCHARGE);
        Location at = charge.getLocation();
        if (!p.getWorld().equals(at.getWorld()) || p.getLocation().distanceSquared(at) > 9) return;
        Vector away = p.getLocation().toVector().subtract(at.toVector()).setY(0);
        if (away.lengthSquared() > 0.01) away.normalize().multiply(0.6);
        // next tick, after the vanilla burst, so the stronger launch is the one that counts
        Bukkit.getScheduler().runTask(plugin, () -> p.setVelocity(new Vector(away.getX(), 1.35, away.getZ())));
    }

    // ---- spears are banned ----

    private static boolean spear(ItemStack s) { return s != null && s.getType().name().endsWith("_SPEAR"); }

    @EventHandler public void spearCraft(PrepareItemCraftEvent ev) { if (spear(ev.getInventory().getResult())) ev.getInventory().setResult(null); }
    @EventHandler public void spearUse(PlayerInteractEvent ev) { if (spear(ev.getItem())) ev.setCancelled(true); }
    @EventHandler public void spearPickup(EntityPickupItemEvent ev) { if (spear(ev.getItem().getItemStack())) ev.setCancelled(true); }
    @EventHandler public void spearHit(EntityDamageByEntityEvent ev) {
        if (ev.getDamager() instanceof Player p && spear(p.getInventory().getItemInMainHand())) ev.setCancelled(true);
    }

    @EventHandler public void quit(PlayerQuitEvent ev) {
        if (jumpGiven.remove(ev.getPlayer().getUniqueId())) ev.getPlayer().setAllowFlight(false);
        unbury(ev.getPlayer());
    }

    /** Every 5 ticks: swing speeds, Weaving, and the wind charge jump and stomp. */
    void tick(Player p) {
        if (charge.containsKey(p.getUniqueId()) && System.currentTimeMillis() - lastHit.getOrDefault(p.getUniqueId(), 0L) > 8000) lose(p);
        Weapon w = trait(p);
        if (second(p) == null && p.getInventory().contains(Material.DRAGON_EGG) && eggTold.add(p.getUniqueId()))
            p.sendMessage(Component.text("The Dragon Egg grants a second passive. Type /brawl second", NamedTextColor.LIGHT_PURPLE));
        boolean survival = p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
        var speed = p.getAttribute(Attribute.ATTACK_SPEED);
        if (speed != null) {
            speed.removeModifier(speedKey);
            if (w != null) {
                double want = w == Weapon.PICKAXE ? 1.0 : w == Weapon.SHOVEL || w == Weapon.TRIDENT || w == Weapon.FIST ? 1.6 : 0;
                if (want > 0) speed.addTransientModifier(new AttributeModifier(speedKey, want - speed.getValue(), AttributeModifier.Operation.ADD_NUMBER));
            }
        }
        if (w == Weapon.COBWEB) p.addPotionEffect(new PotionEffect(PotionEffectType.WEAVING, 40, 0));
    }

    void shutdown() {
        new ArrayList<>(webs).forEach(this::unweb);
        props.forEach(Entity::remove);
    }
}
