package me.brawl;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

/** Stormbreaker, Heavy Hammer and Dragon's Bane. */
public class Relics implements Listener, CommandExecutor {
    private static final String[] IDS = {"stormbreaker", "hammer", "dragonbane"};
    private static final String[] NAMES = {"Stormbreaker", "Heavy Hammer", "Dragon's Bane"};
    private static final Material[] BASE = {Material.NETHERITE_AXE, Material.MACE, Material.NETHERITE_SWORD};

    private static final String[][] DETAIL = {
        {"Every 5th hit: lightning, 2.5 hearts and a 0.75s stun.", "Every 8th hit: the strike bounces between targets 3 more times.",
         "Right-click or /item 5: Power of Lightning. Double attack speed and 16 fast strikes (2 hearts, 1.25s stun). Cooldown: 15s."},
        {"Hits for 10 hearts before armour, once every 8s, with huge knockback. Unbreakable.",
         "Each hit costs you 1 heart and 1 hunger. It can't kill you."},
        {"Every 4th hit leaves dragon's breath. Standing in it gives Regeneration.",
         "Sneak + right-click inside it to drink: Strength II, Speed II, Absorption IV for 15s.",
         "Right-click or /item 6: Dragon Style. Be a dragon for 10s and ram for 4 hearts with a 2.5s stun. Cooldown: 12s."}};

    /** True when the click is meant for a chest, door or similar block. */
    static boolean usingBlock(PlayerInteractEvent ev) {
        return ev.getClickedBlock() != null && ev.getClickedBlock().getType().isInteractable() && !ev.getPlayer().isSneaking();
    }

    private final BrawlPlugin plugin;
    private final NamespacedKey key, speed;
    private final Map<String, Long> ready = new HashMap<>();
    private final Map<UUID, Integer> hits = new HashMap<>();
    private final Map<UUID, Location> clouds = new HashMap<>();
    private final Map<UUID, EnderDragon> dragons = new HashMap<>();

    Relics(BrawlPlugin plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "relic");
        speed = new NamespacedKey(plugin, "storm_speed");
        recipe(0, "NLN/NAN/ S ", 'N', Material.NETHERITE_INGOT, 'L', Material.LIGHTNING_ROD, 'A', Material.NETHERITE_AXE, 'S', Material.NETHER_STAR);
        recipe(1, "BBB/BMB/ N ", 'B', Material.NETHERITE_BLOCK, 'M', Material.MACE, 'N', Material.NETHER_STAR);
        recipe(2, " B / E / S ", 'B', Material.DRAGON_BREATH, 'E', Material.DRAGON_EGG, 'S', Material.NETHERITE_SWORD);
    }

    private void recipe(int i, String shape, Object... keys) {
        ShapedRecipe r = new ShapedRecipe(new NamespacedKey(plugin, IDS[i]), item(i));
        r.shape(shape.split("/"));
        for (int k = 0; k < keys.length; k += 2) r.setIngredient((Character) keys[k], (Material) keys[k + 1]);
        Bukkit.addRecipe(r);
    }

    ItemStack item(int i) {
        ItemStack stack = new ItemStack(BASE[i]);
        var meta = stack.getItemMeta();
        meta.displayName(Component.text(NAMES[i], NamedTextColor.GOLD));
        meta.setUnbreakable(true);
        meta.lore(Text.wrap(DETAIL[i]));
        meta.setItemModel(new NamespacedKey("brawl", IDS[i]));
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, IDS[i]);
        if (i == 1) // base speed 4.0, so -3.75 leaves 0.25 attacks a second
            meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(new NamespacedKey(plugin, "hammer_speed"),
                    -3.75, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        stack.setItemMeta(meta);
        return stack;
    }

    private String id(ItemStack s) {
        return s == null || !s.hasItemMeta() ? null : s.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private boolean cooling(Player p, String what, int seconds) {
        String k = p.getUniqueId() + what;
        long left = ready.getOrDefault(k, 0L) - System.currentTimeMillis();
        if (left > 0) { plugin.msg(p, "Ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED); return true; }
        ready.put(k, System.currentTimeMillis() + seconds * 1000L);
        return false;
    }

    private void bolt(Player p, LivingEntity t, double hearts, long stunMillis) {
        t.getWorld().strikeLightningEffect(t.getLocation());
        t.setNoDamageTicks(0);
        plugin.powers.hit(p, t, hearts);
        plugin.mythics.stun(t, stunMillis);
    }

    /** Weapon in hand as {bar number, ms left, cooldown ms}, or null. */
    long[] heldBar(Player p) {
        String weapon = id(p.getInventory().getItemInMainHand());
        if (weapon == null) return null;
        int i = weapon.equals("dragonbane") ? 0 : weapon.equals("stormbreaker") ? 1 : 2;
        long left = Math.max(0, ready.getOrDefault(p.getUniqueId() + weapon, 0L) - System.currentTimeMillis());
        return new long[]{40 + i, left, new long[]{12_000, 15_000, 8_000}[i]};
    }

    /** /item 5 = Power of Lightning, /item 6 = Dragon Style. */
    void active(Player p, int which) {
        if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || plugin.mythics.blocked(p) || plugin.powers.busy(p)) return;
        String need = which == 5 ? "stormbreaker" : "dragonbane";
        if (Arrays.stream(p.getInventory().getContents()).noneMatch(s -> need.equals(id(s)))) {
            plugin.msg(p, "You don't have that weapon", NamedTextColor.RED);
            return;
        }
        if (cooling(p, need, which == 5 ? 15 : 12)) return;
        if (which == 5) lightning(p);
        else dragon(p);
    }

    private void lightning(Player p) {
        var a = p.getAttribute(Attribute.ATTACK_SPEED);
        if (a != null) {
            a.removeModifier(speed);
            a.addTransientModifier(new AttributeModifier(speed, 1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            Bukkit.getScheduler().runTaskLater(plugin, () -> a.removeModifier(speed), 160L);
        }
        new BukkitRunnable() {
            int strikes = 0, waited = 0;
            @Override public void run() {
                // up to 20s to find targets for all 16 strikes
                if (strikes >= 16 || ++waited > 50 || !p.isOnline() || p.isDead()) { cancel(); return; }
                List<LivingEntity> near = plugin.powers.enemies(p, p.getLocation(), 8);
                if (near.isEmpty()) return;
                bolt(p, near.get(strikes++ % near.size()), 2, 1250);
            }
        }.runTaskTimer(plugin, 0L, 8L);
    }

    private void dragon(Player p) {
        EnderDragon dragon = p.getWorld().spawn(p.getLocation(), EnderDragon.class, d -> {
            d.setAI(false);
            d.setSilent(true);
            d.setPersistent(false);
        });
        dragons.put(p.getUniqueId(), dragon);
        p.hideEntity(plugin, dragon);
        boolean couldFly = p.getAllowFlight();
        p.setAllowFlight(true);
        p.setFlying(true);
        Powers.effect(p, PotionEffectType.INVISIBILITY, 10, 1);
        Map<UUID, Long> rammed = new HashMap<>();
        new BukkitRunnable() {
            int ticks = 0;
            @Override public void run() {
                if (ticks++ >= 200 || !p.isOnline() || p.isDead() || !dragon.isValid()) {
                    cancel();
                    dragon.remove();
                    dragons.remove(p.getUniqueId());
                    if (p.isOnline() && !couldFly) {
                        p.setFlying(false);
                        p.setAllowFlight(false);
                        Powers.effect(p, PotionEffectType.SLOW_FALLING, 6, 1);
                    }
                    return;
                }
                if (!dragon.getWorld().equals(p.getWorld())) { dragon.remove(); return; }
                Location at = p.getLocation().subtract(0, 1.5, 0);
                at.setYaw(at.getYaw() + 180); // the dragon model faces backwards
                dragon.teleport(at);
                long now = System.currentTimeMillis();
                for (LivingEntity t : plugin.powers.enemies(p, p.getLocation(), 3.5)) {
                    if (t.equals(dragon) || now - rammed.getOrDefault(t.getUniqueId(), 0L) < 3000) continue;
                    rammed.put(t.getUniqueId(), now);
                    plugin.powers.hit(p, t, 4);
                    t.setVelocity(p.getLocation().getDirection().multiply(1.2).setY(0.6));
                    plugin.mythics.stun(t, 2500);
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** Dragon's breath: 6s cloud. Regeneration for the owner, damage for enemies. */
    private void breathe(Player p, Location at) {
        clouds.put(p.getUniqueId(), at);
        new BukkitRunnable() {
            int i = 0;
            @Override public void run() {
                if (i++ >= 12 || !p.isOnline() || !at.equals(clouds.get(p.getUniqueId()))) {
                    cancel();
                    clouds.remove(p.getUniqueId(), at);
                    return;
                }
                at.getWorld().spawnParticle(Particle.WITCH, at, 80, 1.5, 0.3, 1.5, 0);
                at.getWorld().spawnParticle(Particle.PORTAL, at, 80, 1.5, 0.3, 1.5, 0.2);
                if (p.getWorld().equals(at.getWorld()) && p.getLocation().distanceSquared(at) <= 9)
                    Powers.effect(p, PotionEffectType.REGENERATION, 2, 1);
                if (i % 2 == 0)
                    for (LivingEntity t : plugin.powers.enemies(p, at, 3)) plugin.powers.hit(p, t, 1);
            }
        }.runTaskTimer(plugin, 0L, 10L);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true) public void melee(EntityDamageByEntityEvent ev) {
        // hits on a transformed dragon go to the player inside it
        Entity hurt = ev.getEntity() instanceof ComplexEntityPart part ? part.getParent() : ev.getEntity();
        for (var entry : dragons.entrySet()) {
            if (!entry.getValue().equals(hurt)) continue;
            ev.setCancelled(true);
            Player owner = Bukkit.getPlayer(entry.getKey());
            if (owner != null && !owner.equals(ev.getDamager())) owner.damage(ev.getDamage(), ev.getDamager());
            return;
        }
        if (plugin.powers.abilityDamage || ev.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || !(ev.getDamager() instanceof Player p) || !(ev.getEntity() instanceof LivingEntity t)) return;
        String weapon = id(p.getInventory().getItemInMainHand());
        if (weapon == null) return;
        if (weapon.equals("hammer")) {
            if (cooling(p, "hammer", 8)) { ev.setCancelled(true); return; }
            ev.setDamage(20);
            p.setCooldown(p.getInventory().getItemInMainHand(), 160);
            p.setFoodLevel(Math.max(0, p.getFoodLevel() - 2));
            p.setHealth(Math.max(1, p.getHealth() - 2)); // can never kill the user
            Bukkit.getScheduler().runTask(plugin, () -> t.setVelocity(p.getLocation().getDirection().setY(0).multiply(2.2).setY(0.8)));
            t.getWorld().spawnParticle(Particle.EXPLOSION, t.getLocation().add(0, 1, 0), 3);
            t.getWorld().playSound(t.getLocation(), Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1.5f, 0.6f);
        } else {
            int n = hits.merge(p.getUniqueId(), 1, Integer::sum);
            if (weapon.equals("dragonbane")) {
                if (n % 4 == 0) breathe(p, t.getLocation());
                return;
            }
            // strike on the next tick so it does not nest inside this hit
            if (n % 8 == 0) boomerang(p, t);
            else if (n % 5 == 0) Bukkit.getScheduler().runTask(plugin, () -> bolt(p, t, 2.5, 750));
        }
    }

    /** Hits the victim, then jumps between nearby targets 3 more times. */
    private void boomerang(Player p, LivingEntity first) {
        LivingEntity[] last = {first};
        for (int i = 0; i < 4; i++) {
            boolean opening = i == 0;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!opening) {
                    List<LivingEntity> near = new ArrayList<>(plugin.powers.enemies(p, last[0].getLocation(), 8));
                    near.remove(last[0]);
                    if (!near.isEmpty()) last[0] = near.get(new Random().nextInt(near.size()));
                }
                if (!last[0].isDead() && p.isOnline()) bolt(p, last[0], 2.5, 750);
            }, 1L + i * 8L);
        }
    }

    @EventHandler public void rightClick(PlayerInteractEvent ev) {
        if (!ev.getAction().isRightClick()) return;
        String weapon = id(ev.getItem());
        if (weapon == null || weapon.equals("hammer") || usingBlock(ev)) return;
        ev.setCancelled(true);
        Player p = ev.getPlayer();
        if (weapon.equals("stormbreaker")) { active(p, 5); return; }
        if (!p.isSneaking()) { active(p, 6); return; }
        Location cloud = clouds.get(p.getUniqueId());
        if (cloud == null || !cloud.getWorld().equals(p.getWorld()) || cloud.distanceSquared(p.getLocation()) > 9) {
            plugin.msg(p, "Stand in your dragon's breath to drink it", NamedTextColor.RED);
            return;
        }
        if (cooling(p, "drink", 30)) return;
        clouds.remove(p.getUniqueId());
        Powers.effect(p, PotionEffectType.STRENGTH, 15, 2);
        Powers.effect(p, PotionEffectType.SPEED, 15, 2);
        Powers.effect(p, PotionEffectType.ABSORPTION, 15, 4);
        p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1f, 0.8f);
    }

    private void land(Player p) {
        EnderDragon dragon = dragons.remove(p.getUniqueId());
        if (dragon == null) return;
        dragon.remove();
        if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) {
            p.setFlying(false);
            p.setAllowFlight(false);
        }
    }

    @EventHandler public void quit(PlayerQuitEvent ev) { land(ev.getPlayer()); }

    void shutdown() {
        Bukkit.getOnlinePlayers().forEach(this::land);
        dragons.values().forEach(Entity::remove);
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        int i = args.length == 1 ? Arrays.asList(IDS).indexOf(args[0]) : -1;
        if (!(sender instanceof Player p) || !p.isOp() || i < 0) return false;
        Economy.give(p, item(i));
        return true;
    }
}
