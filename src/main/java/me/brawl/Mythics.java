package me.brawl;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

/** Aghanims: mythic items that add one very strong ability per element. */
public class Mythics implements Listener, CommandExecutor {
    private static final String[] NAMES = {"Meteor Shower", "Tidal Wave", "Wild Overgrowth", "Thunderstorm", "Netherite Body",
            "Heavy Bash", "Solar Sanctuary", "Soul Bound", "Silence", "Critical"};
    private static final int[] COOLDOWN = {45, 30, 35, 50, 120, 20, 75, 80, 40, 30};
    private static final Material[] CORE = {Material.MAGMA_BLOCK, Material.HEART_OF_THE_SEA, Material.MOSS_BLOCK, Material.LIGHTNING_ROD,
            Material.OBSIDIAN, Material.BREEZE_ROD, Material.GLOWSTONE, Material.ECHO_SHARD, Material.ENCHANTING_TABLE, Material.DRAGON_BREATH};

    private static final String[] DETAIL = {
        "After a 10s charge, shots rain on enemies and 6 slow meteors hit for 4.5 hearts each.",
        "Ride a wave for 5s. Its water lasts 18s and drowns, slows and reveals enemies.",
        "Roots enemies within 12 blocks, then damages and poisons them while healing allies.",
        "A storm that follows you: 8 strikes of 1.5 hearts with a short stun, at most 6 per target.",
        "Your worn armour becomes netherite for 60s, with Protection III, Unbreaking III, Mending and emerald Silence trims.",
        "A sword hit while falling adds 55% of a mace's smash damage, like a mace, with no cooldown.",
        "An 8s zone that heals and protects allies and burns enemies.",
        "For 8s enemies are blind while your team sees. The next player you hit leaves their body as a ghost for 3s.",
        "Enemies within 12 blocks can't use abilities and get Weakness and Slowness for 20s.",
        "25% chance for a melee hit to deal 150% damage."};

    private final Set<UUID> boosted = new HashSet<>();
    private final Map<UUID, Long> netherite = new HashMap<>();
    private final BrawlPlugin plugin;
    private final NamespacedKey aghanim, original;
    private final Map<String, Long> ready = new HashMap<>();
    private final Map<UUID, Long> stunned = new HashMap<>(), rooted = new HashMap<>(), silenced = new HashMap<>();
    private final Map<Block, UUID> water = new HashMap<>();
    private final Set<Entity> displays = new HashSet<>();

    Mythics(BrawlPlugin plugin) {
        this.plugin = plugin;
        aghanim = new NamespacedKey(plugin, "aghanim");
        original = new NamespacedKey(plugin, "original_armor");
    }

    ItemStack item(Element e) {
        ItemStack stack = new ItemStack(Material.PAPER);
        var meta = stack.getItemMeta();
        meta.displayName(Component.text(e.title + " Aghanim", e.color));
        int i = e.ordinal();
        
        List<Component> lore = new ArrayList<>();
        lore.add(Text.plain(NAMES[i], NamedTextColor.GOLD));
        lore.addAll(Text.wrap(DETAIL[i], "Your ultimate unlocks at level 5. This Aghanim upgrades it.",
                i == Element.STONE.ordinal() ? "Keeps your armour netherite permanently, with Protection IV."
                        : i == Element.GALE.ordinal() ? "Bash bonus 80% instead of 55%."
                        : i == Element.WYRM.ordinal() ? "35% chance and 200% damage."
                        : "+50% damage and duration, +35% range.",
                "Only works for " + e.title + "."));
        meta.lore(lore);
        meta.setMaxStackSize(1);
        meta.setEnchantmentGlintOverride(true);
        meta.setItemModel(new NamespacedKey("brawl", e.name().toLowerCase(Locale.ROOT) + "_aghanim"));
        meta.getPersistentDataContainer().set(aghanim, PersistentDataType.STRING, e.name());
        stack.setItemMeta(meta);
        return stack;
    }

    Element elementOf(ItemStack s) {
        if (s == null || !s.hasItemMeta()) return null;
        String name = s.getItemMeta().getPersistentDataContainer().get(aghanim, PersistentDataType.STRING);
        return name == null ? null : Element.valueOf(name);
    }

    private static boolean passive(Element e) { return e == Element.GALE || e == Element.WYRM; }

    /** Milliseconds left on this player's Aghanim, or -1 if there is no bar to show. */
    long barLeft(Player p, Element e) {
        if (e == Element.WYRM || e == Element.STONE && owns(p, e) || !unlockedUltimate(p, e)) return -1;
        return Math.max(0, ready.getOrDefault(p.getUniqueId() + e.name(), 0L) - System.currentTimeMillis());
    }
    int barTotal(Element e) { return COOLDOWN[e.ordinal()] * 1000; }

    private boolean unlockedUltimate(Player p, Element e) { return plugin.element(p) == e && plugin.progress.points(p) >= 5; }
    /** Range: +35% with the Aghanim. */
    private double r(Player p, double v) { return boosted.contains(p.getUniqueId()) ? v * 1.35 : v; }
    /** Duration and counts: +50% with the Aghanim. */
    private int t(Player p, int v) { return boosted.contains(p.getUniqueId()) ? v * 3 / 2 : v; }

    void unroot(LivingEntity t) {
        rooted.remove(t.getUniqueId());
        if (t instanceof Mob mob) mob.setAI(true);
    }

    void root(LivingEntity t, long millis) {
        rooted.merge(t.getUniqueId(), System.currentTimeMillis() + millis, Math::max);
        t.setVelocity(new Vector());
        if (t instanceof Mob mob && mob.hasAI()) {
            mob.setAI(false);
            Bukkit.getScheduler().runTaskLater(plugin, () -> mob.setAI(true), millis / 50);
        }
    }

    /** Red circle showing the edge of the danger zone, redrawn for the whole duration. */
    private void danger(Player p, java.util.function.Supplier<Location> centre, double base, int seconds) {
        double radius = r(p, base);
        every(p, 5, t(p, seconds) * 4, i -> {
            Location c = centre.get();
            for (int d = 0; d < 360; d += 5) {
                double a = Math.toRadians(d);
                c.getWorld().spawnParticle(Particle.DUST, c.clone().add(radius * Math.cos(a), 0.3, radius * Math.sin(a)), 1, 0, 0, 0, 0,
                        new Particle.DustOptions(Color.RED, 1.6f));
            }
        });
    }

    boolean has(Player p, Element e) { return owns(p, e); }
    /** Visible silence effect: a purple ring over the head and a countdown. */
    void silenceTick(Player p) {
        long left = silenced.getOrDefault(p.getUniqueId(), 0L) - System.currentTimeMillis();
        if (left <= 0) return;
        Location head = p.getLocation().add(0, 2.3, 0);
        for (int d = 0; d < 360; d += 30)
            p.getWorld().spawnParticle(Particle.WITCH, head.clone().add(0.45 * Math.cos(Math.toRadians(d)), 0, 0.45 * Math.sin(Math.toRadians(d))), 1, 0, 0, 0, 0);
        plugin.msg(p, "\u2716 SILENCED " + (left / 1000 + 1) + "s \u2716", NamedTextColor.DARK_PURPLE);
    }

    boolean stunned(Player p) { return active(stunned, p); }
    void silenceSelf(Player p, long millis) { silenced.merge(p.getUniqueId(), System.currentTimeMillis() + millis, Math::max); }
    void refresh(Player p) { for (Element e : Element.values()) if (e != Element.GALE) ready.remove(p.getUniqueId() + e.name()); }

    private boolean owns(Player p, Element e) {
        if (plugin.element(p) != e) return false;
        for (ItemStack s : p.getInventory().getContents())
            if (s != null && s.hasItemMeta() && e.name().equals(s.getItemMeta().getPersistentDataContainer().get(aghanim, PersistentDataType.STRING)))
                return true;
        return false;
    }

    private static boolean active(Map<UUID, Long> map, Entity e) { return map.getOrDefault(e.getUniqueId(), 0L) > System.currentTimeMillis(); }

    boolean blocked(Player p) { return active(stunned, p) || active(silenced, p); }

    String status(Player p, Element e) {
        if (!unlockedUltimate(p, e)) return "";
        if (e == Element.WYRM || e == Element.STONE && owns(p, e)) return " | " + NAMES[e.ordinal()];
        long left = ready.getOrDefault(p.getUniqueId() + e.name(), 0L) - System.currentTimeMillis();
        return " | " + NAMES[e.ordinal()] + (left > 0 ? " " + (left / 1000 + 1) + "s" : " READY");
    }

    void cast(Player p) {
        Element e = plugin.element(p);
        if (e == null || !unlockedUltimate(p, e)) { plugin.msg(p, "Your ultimate unlocks at skill level 5", NamedTextColor.RED); return; }
        if (blocked(p)) { plugin.msg(p, "You can't use abilities right now", NamedTextColor.RED); return; }
        if (passive(e) || p.isDead() || p.getGameMode() == GameMode.SPECTATOR || plugin.powers.busy(p)) return;
        String key = p.getUniqueId() + e.name();
        long left = ready.getOrDefault(key, 0L) - System.currentTimeMillis();
        if (e == Element.STONE) {
            if (owns(p, e)) { plugin.msg(p, "Your Aghanim keeps you in netherite", NamedTextColor.AQUA); return; }
            if (Arrays.stream(p.getInventory().getArmorContents()).allMatch(a -> a == null || a.getType().isAir())) {
                plugin.msg(p, "Wear some armour first", NamedTextColor.RED);
                return;
            }
        }
        if (left > 0) { plugin.msg(p, "Aghanim ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED); return; }
        ready.put(key, System.currentTimeMillis() + COOLDOWN[e.ordinal()] * 10L * plugin.settings.get("e." + e.name() + ".cooldown"));
        if (owns(p, e)) boosted.add(p.getUniqueId());
        else boosted.remove(p.getUniqueId());
        plugin.powers.fx(p, e, true);
        Bukkit.broadcast(Component.text(p.getName() + " used " + NAMES[e.ordinal()] + "!", e.color));
        switch (e) {
            case STONE -> { netherite.put(p.getUniqueId(), System.currentTimeMillis() + 60_000); armorTick(p); }
            case EMBER -> meteors(p, e);
            case TIDE -> wave(p, e);
            case THORN -> overgrowth(p, e);
            case VOLT -> storm(p, e);
            case DAWN -> sanctuary(p, e);
            case UMBRA -> night(p, e);
            case ARCANE -> silence(p, e);
            default -> {}
        }
    }

    private void every(Player owner, int period, int times, IntConsumer step) {
        new BukkitRunnable() {
            int i = 0;
            @Override public void run() {
                if (i >= times || !owner.isOnline()) { cancel(); return; }
                step.accept(i++);
            }
        }.runTaskTimer(plugin, 0L, period);
    }

    private List<LivingEntity> inside(Player p, Location c, double base) {
        if (!p.getWorld().equals(c.getWorld())) return List.of();
        double radius = r(p, base);
        return plugin.powers.enemies(p, c, radius).stream().filter(t -> t.getLocation().distanceSquared(c) <= radius * radius).toList();
    }

    private void damage(Player p, LivingEntity t, double hearts) {
        t.setNoDamageTicks(0);
        plugin.powers.hit(p, t, boosted.contains(p.getUniqueId()) ? hearts * 1.5 : hearts);
    }

    private static void ring(Location c, double radius, Particle particle) {
        for (int d = 0; d < 360; d += 6) {
            double a = Math.toRadians(d);
            c.getWorld().spawnParticle(particle, c.clone().add(radius * Math.cos(a), 0.3, radius * Math.sin(a)), 1, 0, 0, 0, 0);
        }
    }

    /** Centred where the caster stood. 10s charge, then shots from above and 6 slow meteors. */
    private void meteors(Player p, Element e) {
        Location c = p.getLocation().clone();
        danger(p, () -> c, 15, 20);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            every(p, 20, t(p, 3), i -> {
                for (LivingEntity t : inside(p, c, 15)) {
                    for (double y = 1; y < 12; y += 0.5)
                        t.getWorld().spawnParticle(e.particle, t.getLocation().add(0, y, 0), 1, 0, 0, 0, 0);
                    damage(p, t, 1);
                }
            });
            every(p, 30, t(p, 6), i -> meteor(p, e, c.clone().add(ThreadLocalRandom.current().nextDouble(-r(p, 10), r(p, 10)), 0,
                    ThreadLocalRandom.current().nextDouble(-r(p, 10), r(p, 10)))));
        }, 200L);
    }

    private void meteor(Player p, Element e, Location impact) {
        Location at = impact.clone().add(0, 30, 0);
        BlockDisplay rock = at.getWorld().spawn(at, BlockDisplay.class, d -> {
            d.setBlock(Material.MAGMA_BLOCK.createBlockData());
            var shape = d.getTransformation();
            shape.getScale().set(4f, 4f, 4f);
            shape.getTranslation().set(-2f, 0f, -2f);
            d.setTransformation(shape);
            d.setPersistent(false);
        });
        displays.add(rock);
        new BukkitRunnable() {
            @Override public void run() {
                at.subtract(0, 0.5, 0);
                rock.teleport(at);
                at.getWorld().spawnParticle(e.particle, at, 25, 1.5, 1.5, 1.5, 0.05);
                at.getWorld().spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, 3, 0), 8, 1, 1, 1, 0);
                if (at.getY() > impact.getY()) return;
                cancel();
                rock.remove();
                displays.remove(rock);
                if (!p.isOnline()) return;
                at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, impact, 2);
                at.getWorld().playSound(impact, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
                for (LivingEntity t : inside(p, impact, 6)) { damage(p, t, 4.5); t.setFireTicks(80); }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** Ride for 5s; each water block lasts 18s. */
    private void wave(Player p, Element e) {
        every(p, 2, t(p, 50), i -> {
            if (p.isDead()) return;
            Vector dir = p.getLocation().getDirection().setY(0);
            if (dir.lengthSquared() < 0.01) return;
            dir.normalize();
            Vector side = new Vector(-dir.getZ(), 0, dir.getX());
            int width = boosted.contains(p.getUniqueId()) ? 2 : 1;
            for (int s = -width; s <= width; s++) {
                Block b = p.getLocation().subtract(dir).add(side.clone().multiply(s)).getBlock();
                if (!b.getType().isAir()) continue;
                water.put(b, p.getUniqueId());
                b.setType(Material.WATER, false);
                Bukkit.getScheduler().runTaskLater(plugin, () -> drain(b), t(p, 360));
            }
            p.setVelocity(dir.multiply(0.8).setY(0.12));
            p.setFallDistance(0);
            p.getWorld().spawnParticle(e.particle, p.getLocation(), 60, 1.5, 0.8, 1.5, 0.1);
        });
        Map<UUID, Integer> drowning = new HashMap<>();
        every(p, 20, t(p, 23), i -> {
            for (var entry : water.entrySet()) {
                if (!entry.getValue().equals(p.getUniqueId())) continue;
                for (Entity found : entry.getKey().getWorld().getNearbyEntities(entry.getKey().getLocation().add(0.5, 0.5, 0.5), 0.6, 0.8, 0.6))
                    if (Powers.enemy(p, found)) drowning.put(found.getUniqueId(), 3);
            }
            drowning.entrySet().removeIf(d -> {
                if (Bukkit.getEntity(d.getKey()) instanceof LivingEntity t && !t.isDead()) {
                    t.setRemainingAir(0);
                    Powers.effect(t, PotionEffectType.SLOWNESS, 2, 2);
                    Powers.effect(t, PotionEffectType.GLOWING, 2, 1);
                    damage(p, t, 1);
                    d.setValue(d.getValue() - 1);
                    return d.getValue() <= 0;
                }
                return true;
            });
        });
    }

    private void drain(Block b) {
        if (water.remove(b) != null && b.getType() == Material.WATER) b.setType(Material.AIR, false);
    }

    private void overgrowth(Player p, Element e) {
        Location c = p.getLocation().clone();
        danger(p, () -> c, 12, 6);
        for (LivingEntity t : inside(p, c, 12)) rooted.put(t.getUniqueId(), System.currentTimeMillis() + t(p, 3000));
        every(p, 20, t(p, 6), i -> {
            for (LivingEntity t : inside(p, c, 12)) { damage(p, t, 1); Powers.effect(t, PotionEffectType.POISON, 2, 1); }
            for (Player o : c.getWorld().getPlayers())
                if (Powers.ally(p, o) && o.getLocation().distanceSquared(c) <= r(p, 12) * r(p, 12)) Powers.heal(o, 0.5);
        });
    }

    /** 8 strikes, each hitting everyone in the storm, at most 6 per target. */
    private void storm(Player p, Element e) {
        danger(p, p::getLocation, 8, 10);
        Map<UUID, Integer> struck = new HashMap<>();
        every(p, 25, t(p, 8), i -> {
            Location c = p.getLocation();
            c.getWorld().spawnParticle(Particle.CLOUD, c.clone().add(0, 8, 0), 200, 5, 0.5, 5, 0);
            for (LivingEntity t : inside(p, c, 8)) {
                if (struck.merge(t.getUniqueId(), 1, Integer::sum) > t(p, 6)) continue;
                t.getWorld().strikeLightningEffect(t.getLocation());
                damage(p, t, 1.5);
                stun(t, 500);
            }
        });
    }

    void stun(LivingEntity t, long millis) {
        stunned.merge(t.getUniqueId(), System.currentTimeMillis() + millis, Math::max);
        t.setVelocity(new Vector());
        if (t instanceof Mob mob && mob.hasAI()) {
            mob.setAI(false);
            Bukkit.getScheduler().runTaskLater(plugin, () -> mob.setAI(true), millis / 50);
        }
    }

    private void sanctuary(Player p, Element e) {
        Location c = p.getLocation().clone();
        danger(p, () -> c, 10, 8);
        every(p, 20, t(p, 8), i -> {
            c.getWorld().spawnParticle(e.particle, c, 100, 5, 2, 5, 0.02);
            for (Player o : c.getWorld().getPlayers())
                if (Powers.ally(p, o) && o.getLocation().distanceSquared(c) <= r(p, 10) * r(p, 10)) {
                    Powers.heal(o, 1);
                    Powers.effect(o, PotionEffectType.RESISTANCE, 2, 1);
                }
            for (LivingEntity t : inside(p, c, 10)) { damage(p, t, 0.5); Powers.effect(t, PotionEffectType.GLOWING, 2, 1); }
        });
    }

    private void night(Player p, Element e) {
        Location c = p.getLocation().clone();
        danger(p, () -> c, 14, 8);
        plugin.extras.bind(p, boosted.contains(p.getUniqueId()));
        every(p, 20, t(p, 8), i -> {
            for (Player o : c.getWorld().getPlayers())
                if (Powers.ally(p, o) && o.getLocation().distanceSquared(c) <= r(p, 14) * r(p, 14)) Powers.effect(o, PotionEffectType.NIGHT_VISION, 13, 1);
            for (LivingEntity t : inside(p, c, 14)) {
                Powers.effect(t, PotionEffectType.BLINDNESS, 2, 1);
                Powers.effect(t, PotionEffectType.DARKNESS, 3, 1);
                Powers.effect(t, PotionEffectType.GLOWING, 2, 1);
            }
        });
    }

    private void silence(Player p, Element e) {
        Location c = p.getLocation().clone();
        danger(p, () -> c, 12, 2);
        for (LivingEntity t : inside(p, c, 12)) {
            silenced.put(t.getUniqueId(), System.currentTimeMillis() + t(p, 20) * 1000L);
            Powers.effect(t, PotionEffectType.WEAKNESS, t(p, 20), 1);
            Powers.effect(t, PotionEffectType.SLOWNESS, t(p, 20), 1);
            if (t instanceof Player o) o.sendMessage("You have been silenced for 20 seconds.");
        }
    }

    @EventHandler public void rightClick(PlayerInteractEvent ev) {
        ItemStack s = ev.getItem();
        Element held = elementOf(s);
        if (held != null && ev.getAction().isRightClick() && plugin.element(ev.getPlayer()) != held) {
            plugin.choose(ev.getPlayer(), held); // later holders change element, without the max tier
            ev.setCancelled(true);
            return;
        }
        if (!ev.getAction().isRightClick() || s == null || !s.hasItemMeta()
                || !s.getItemMeta().getPersistentDataContainer().has(aghanim, PersistentDataType.STRING)) return;
        ev.setCancelled(true);
        cast(ev.getPlayer());
    }

    // Heavy Bash: sword damage plus 55% of a mace's fall bonus, every 5s
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true) public void attack(EntityDamageByEntityEvent ev) {
        if (plugin.powers.abilityDamage || !(ev.getDamager() instanceof Player p)) return;
        if (active(stunned, p)) { ev.setCancelled(true); return; }
        double fall = p.getFallDistance();
        if (p.isGliding() || p.isFlying() || fall < 1.5 || !p.getInventory().getItemInMainHand().getType().name().endsWith("_SWORD") || !unlockedUltimate(p, Element.GALE)) return;
        double bonus = fall <= 3 ? 4 * fall : fall <= 8 ? 12 + 2 * (fall - 3) : 22 + (fall - 8);
        ev.setDamage(ev.getDamage() + bonus * (owns(p, Element.GALE) ? 0.8 : 0.55));
        p.setFallDistance(0);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 1f);
        p.getWorld().spawnParticle(Particle.CLOUD, ev.getEntity().getLocation(), 60, 1, 0.3, 1, 0.1);
    }

    @EventHandler public void move(PlayerMoveEvent ev) {
        if ((active(stunned, ev.getPlayer()) || active(rooted, ev.getPlayer())) && ev.getFrom().distanceSquared(ev.getTo()) > 0.0001) {
            Location stay = ev.getFrom().clone();
            stay.setYaw(ev.getTo().getYaw());
            stay.setPitch(ev.getTo().getPitch());
            ev.setTo(stay);
        }
    }

    @EventHandler public void stunInteract(PlayerInteractEvent ev) { if (active(stunned, ev.getPlayer())) ev.setCancelled(true); }
    @EventHandler public void stunEntity(PlayerInteractEntityEvent ev) { if (active(stunned, ev.getPlayer())) ev.setCancelled(true); }
    @EventHandler public void stunEat(PlayerItemConsumeEvent ev) { if (active(stunned, ev.getPlayer())) ev.setCancelled(true); }

    // temporary water: it never flows and can't be scooped up
    @EventHandler public void flow(BlockFromToEvent ev) { if (water.containsKey(ev.getBlock())) ev.setCancelled(true); }
    @EventHandler public void bucket(PlayerBucketFillEvent ev) { if (water.containsKey(ev.getBlock())) ev.setCancelled(true); }

    // ---- Netherite Body: worn armour is swapped while active and the original is stored inside it ----

    private boolean converted(ItemStack s) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(original, PersistentDataType.BYTE_ARRAY);
    }

    private ItemStack upgrade(ItemStack s, int protection) {
        if (s == null || converted(s)) return s;
        String name = s.getType().name();
        String part = name.substring(name.lastIndexOf('_') + 1);
        if (!List.of("HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS").contains(part)) return s;
        ItemStack out = new ItemStack(Material.valueOf("NETHERITE_" + part));
        var meta = out.getItemMeta();
        meta.addEnchant(Enchantment.PROTECTION, protection, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.addEnchant(Enchantment.MENDING, 1, true);
        if (meta instanceof org.bukkit.inventory.meta.ArmorMeta armour)
            armour.setTrim(new org.bukkit.inventory.meta.trim.ArmorTrim(
                    org.bukkit.inventory.meta.trim.TrimMaterial.EMERALD, org.bukkit.inventory.meta.trim.TrimPattern.SILENCE));
        meta.getPersistentDataContainer().set(original, PersistentDataType.BYTE_ARRAY, s.serializeAsBytes());
        out.setItemMeta(meta);
        return out;
    }

    private ItemStack restore(ItemStack s) {
        if (!converted(s)) return s;
        ItemStack old = ItemStack.deserializeBytes(s.getItemMeta().getPersistentDataContainer().get(original, PersistentDataType.BYTE_ARRAY));
        if (old.getItemMeta() instanceof Damageable meta && old.getType().getMaxDurability() > 0) {
            int worn = ((Damageable) s.getItemMeta()).getDamage();
            meta.setDamage(Math.min(old.getType().getMaxDurability() - 1, meta.getDamage() + worn));
            old.setItemMeta(meta);
        }
        return old;
    }

    private void restoreAll(Player p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++)
            if (converted(inv.getItem(i))) inv.setItem(i, restore(inv.getItem(i)));
        if (converted(p.getItemOnCursor())) p.setItemOnCursor(restore(p.getItemOnCursor()));
    }

    /** Called once a second. */
    void armorTick(Player p) {
        if (p.isDead()) return;
        if (!unlockedUltimate(p, Element.STONE) || !owns(p, Element.STONE) && !active(netherite, p)) { restoreAll(p); return; }
        int protection = owns(p, Element.STONE) ? 4 : 3;
        PlayerInventory inv = p.getInventory();
        ItemStack[] worn = inv.getArmorContents();
        for (int i = 0; i < worn.length; i++) {
            if (converted(worn[i]) && worn[i].getEnchantmentLevel(Enchantment.PROTECTION) != protection) worn[i] = restore(worn[i]);
            worn[i] = upgrade(worn[i], protection);
        }
        inv.setArmorContents(worn);
        for (int i = 0; i < 36; i++)
            if (converted(inv.getItem(i))) inv.setItem(i, restore(inv.getItem(i)));
        if (converted(inv.getItemInOffHand())) inv.setItemInOffHand(restore(inv.getItemInOffHand()));
    }

    @EventHandler public void lockArmor(InventoryClickEvent ev) { if (converted(ev.getCurrentItem())) ev.setCancelled(true); }
    @EventHandler public void dropArmor(PlayerDropItemEvent ev) {
        if (converted(ev.getItemDrop().getItemStack())) ev.getItemDrop().setItemStack(restore(ev.getItemDrop().getItemStack()));
    }
    @EventHandler public void stand(PlayerArmorStandManipulateEvent ev) { if (converted(ev.getPlayerItem())) ev.setCancelled(true); }

    @EventHandler public void death(PlayerDeathEvent ev) {
        ev.getDrops().replaceAll(this::restore);
        restoreAll(ev.getEntity());
        UUID id = ev.getEntity().getUniqueId();
        stunned.remove(id);
        rooted.remove(id);
        silenced.remove(id);
        netherite.remove(id);
    }

    @EventHandler public void quit(PlayerQuitEvent ev) { restoreAll(ev.getPlayer()); }

    // last line of defence: converted armour never reaches the ground
    @EventHandler public void spawned(ItemSpawnEvent ev) {
        ItemStack s = ev.getEntity().getItemStack();
        if (converted(s)) ev.getEntity().setItemStack(restore(s));
    }

    void shutdown() {
        Bukkit.getOnlinePlayers().forEach(this::restoreAll);
        new ArrayList<>(water.keySet()).forEach(this::drain);
        displays.forEach(Entity::remove);
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p) || !p.isOp() || args.length != 1) return false;
        if (args[0].equalsIgnoreCase("reset")) {
            plugin.book.resetClaims();
            p.sendMessage("Aghanim records cleared.");
            return true;
        }
        Element chosen = Arrays.stream(Element.values()).filter(x -> x.title.equalsIgnoreCase(args[0])).findFirst().orElse(null);
        if (chosen == null) return false;
        if (plugin.book.claim(chosen)) Economy.give(p, item(chosen));
        else p.sendMessage("That Aghanim already exists.");
        return true;
    }
}
