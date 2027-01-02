package me.brawl;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.*;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

/** Revised abilities, double jump, sculk passive, Soul Bound and the shop owner. */
public class Extras implements Listener, CommandExecutor {
    private static final class Soul {
        final Player victim; final ArmorStand body; final GameMode mode;
        double damage; Entity attacker;
        Soul(Player victim, ArmorStand body) { this.victim = victim; this.body = body; this.mode = victim.getGameMode(); }
    }

    private final BrawlPlugin plugin;
    private final NamespacedKey rocket, shop, soulKey, sculk, armorCut;
    private final Map<UUID, Long> downdraft = new HashMap<>(), dagger = new HashMap<>(), binding = new HashMap<>(), jump = new HashMap<>();
    private final Map<UUID, Soul> souls = new HashMap<>();
    private final Set<UUID> daggers = new HashSet<>(), boostedBind = new HashSet<>();
    private final Set<UUID> canJump = new HashSet<>();
    private final Set<Entity> temporary = new HashSet<>();

    Extras(BrawlPlugin plugin) {
        this.plugin = plugin;
        rocket = new NamespacedKey(plugin, "rocket");
        shop = new NamespacedKey(plugin, "shopowner");
        soulKey = new NamespacedKey(plugin, "soul_mode");
        sculk = new NamespacedKey(plugin, "sculk_damage");
        armorCut = new NamespacedKey(plugin, "cyclone_armor");
    }

    private static boolean on(Map<UUID, Long> map, Entity e) { return map.getOrDefault(e.getUniqueId(), 0L) > System.currentTimeMillis(); }

    private void repeat(int period, int times, java.util.function.IntPredicate step, Runnable end) {
        new BukkitRunnable() {
            int i = 0;
            @Override public void run() {
                if (i >= times || !step.test(i++)) { cancel(); end.run(); }
            }
        }.runTaskTimer(plugin, 0L, period);
    }

    /** Pyro: wither plus a magic burn that ignores armour, water and fire resistance. */
    void burn(Player p, LivingEntity t) {
        Powers.effect(t, PotionEffectType.WITHER, 5, 1);
        t.setFireTicks(100);
        repeat(20, 5, i -> {
            if (t.isDead() || !p.isOnline()) return false;
            t.setVisualFire(true);
            t.setNoDamageTicks(0);
            plugin.powers.abilityDamage = true;
            try {
                t.damage(1, DamageSource.builder(DamageType.MAGIC).withCausingEntity(p).withDirectEntity(p).build());
            } finally { plugin.powers.abilityDamage = false; }
            return true;
        }, () -> t.setVisualFire(false));
    }

    void rocket(Player p) {
        Firework firework = p.getWorld().spawn(p.getEyeLocation(), Firework.class, f -> {
            FireworkMeta meta = f.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder().withColor(Color.YELLOW).with(FireworkEffect.Type.BALL_LARGE).trail(true).build());
            f.setFireworkMeta(meta);
            f.setShotAtAngle(true);
            f.setShooter(p);
            f.getPersistentDataContainer().set(rocket, PersistentDataType.BYTE, (byte) 1);
        });
        firework.setVelocity(p.getEyeLocation().getDirection().multiply(1.6));
        firework.setTicksToDetonate(20);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 1.6f);
    }

    @EventHandler public void explode(FireworkExplodeEvent ev) {
        Firework f = ev.getEntity();
        if (!f.getPersistentDataContainer().has(rocket, PersistentDataType.BYTE) || !(f.getShooter() instanceof Player p) || !p.isOnline()) return;
        f.getWorld().playSound(f.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.5f, 1.3f);
        for (LivingEntity t : plugin.powers.enemies(p, f.getLocation(), 2.5)) {
            t.setNoDamageTicks(0);
            plugin.powers.hit(p, t, 2);
        }
    }

    /** Anemo power 2: the next melee hit flings the target up, then hurls it down. */
    void ready(Player p) {
        downdraft.put(p.getUniqueId(), System.currentTimeMillis() + 10_000);
        p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation().add(0, 1, 0), 60, 0.5, 0.8, 0.5, 0.1);
    }

    private void fling(Player p, LivingEntity t) {
        Bukkit.getScheduler().runTask(plugin, () -> t.setVelocity(new Vector(0, 1.7, 0)));
        Bukkit.getScheduler().runTaskLater(plugin, () -> t.setVelocity(new Vector(0, -3, 0)), 16L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (t.isDead() || !p.isOnline()) return;
            t.getWorld().spawnParticle(Particle.EXPLOSION, t.getLocation(), 4, 1, 0.2, 1);
            t.getWorld().playSound(t.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
            plugin.powers.hit(p, t, 3);
            plugin.mythics.root(t, 1500);
        }, 24L);
    }

    void cyclone(Player p) {
        Location at = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(5));
        Vector step = p.getLocation().getDirection().setY(0).normalize().multiply(0.25);
        repeat(4, 30, i -> {
            at.add(step);
            for (int h = 0; h < 24; h++) {
                double angle = i * 0.6 + h * 0.9, radius = 1.5 + h * 0.22;
                at.getWorld().spawnParticle(Particle.CLOUD, at.clone().add(radius * Math.cos(angle), h * 0.4, radius * Math.sin(angle)), 3, 0.1, 0.1, 0.1, 0);
            }
            for (LivingEntity t : plugin.powers.enemies(p, at, 7)) {
                Powers.effect(t, PotionEffectType.LEVITATION, 1, 1);
                var armour = t.getAttribute(Attribute.ARMOR);
                if (armour != null && armour.getModifier(armorCut) == null) {
                    armour.addTransientModifier(new AttributeModifier(armorCut, -0.15, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
                    Bukkit.getScheduler().runTaskLater(plugin, () -> armour.removeModifier(armorCut), 140L);
                }
                if (i % 5 == 0) plugin.powers.hit(p, t, 1);
            }
            if (p.isOnline() && !p.isDead()) Powers.effect(p, PotionEffectType.LEVITATION, 1, 1);
            return p.isOnline();
        }, () -> {});
    }

    /** Etherio power 2: toggles a stance. Every left click costs 6 Elixir. */
    void daggers(Player p) {
        boolean on = daggers.add(p.getUniqueId());
        if (!on) daggers.remove(p.getUniqueId());
        p.sendMessage(Component.text(on ? "Arcane daggers on: left click to fire (6 Elixir each)." : "Arcane daggers off.", NamedTextColor.LIGHT_PURPLE));
    }

    private void throwDagger(Player p) {
        if (!daggers.contains(p.getUniqueId()) || plugin.element(p) != Element.ARCANE || on(dagger, p) || plugin.mythics.blocked(p)) return;
        int elixir = plugin.elixir.getOrDefault(p.getUniqueId(), 60);
        if (elixir < 6) { plugin.msg(p, "Not enough Elixir", NamedTextColor.RED); return; }
        plugin.elixir.put(p.getUniqueId(), elixir - 6);
        dagger.put(p.getUniqueId(), System.currentTimeMillis() + 400);
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        ItemDisplay blade = p.getWorld().spawn(eye.clone().add(dir), ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(Material.IRON_SWORD));
            d.setBillboard(Display.Billboard.CENTER);
            d.setPersistent(false);
        });
        temporary.add(blade);
        Location at = eye.clone();
        repeat(1, 12, i -> {
            for (int s = 0; s < 4; s++) {
                at.add(dir.clone().multiply(0.45));
                at.getWorld().spawnParticle(Particle.WITCH, at, 2, 0, 0, 0, 0);
                if (!at.getBlock().isPassable()) return false;
                for (LivingEntity t : plugin.powers.enemies(p, at, 0.6)) {
                    t.setNoDamageTicks(0);
                    plugin.powers.hit(p, t, 1.5);
                    return false;
                }
            }
            blade.teleport(at);
            return true;
        }, () -> { blade.remove(); temporary.remove(blade); });
        p.playSound(eye, Sound.ITEM_TRIDENT_THROW, 0.7f, 1.8f);
    }

    /** Erebo power 1: seat the target in a boat and drag it in for up to 3s. */
    void snare(Player p, LivingEntity t) {
        if (t.isInsideVehicle()) t.leaveVehicle();
        ItemDisplay boat = t.getWorld().spawn(t.getLocation(), ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setTeleportDuration(2);
        });
        temporary.add(boat);
        boat.addPassenger(t);
        repeat(1, 60, i -> {
            if (t.isDead() || !p.isOnline() || !p.getWorld().equals(boat.getWorld())) return false;
            Vector to = p.getLocation().toVector().subtract(boat.getLocation().toVector());
            if (to.length() > 2) {
                Location next = boat.getLocation().add(to.normalize().multiply(0.35));
                if (next.getBlock().isPassable()) boat.teleport(next, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
            }
            if (i % 3 == 0) { // tether between caster and victim
                Vector line = boat.getLocation().toVector().subtract(p.getLocation().toVector());
                for (double d = 1; d < line.length(); d += 0.5)
                    p.getWorld().spawnParticle(Particle.SCULK_SOUL, p.getLocation().add(0, 1, 0).add(line.clone().normalize().multiply(d)), 1, 0, 0, 0, 0);
            }
            return true;
        }, () -> { temporary.remove(boat); boat.remove(); });
    }

    /** Hides armour and held items from everyone else. */
    void hideGear(Player p, int ticks) {
        stashArmour(p);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) returnArmour(p); }, ticks);
        ItemStack none = new ItemStack(Material.AIR);
        for (int i = 0; i <= ticks; i += 5) {
            boolean last = i + 5 > ticks;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline()) return;
                for (org.bukkit.inventory.EquipmentSlot slot : new org.bukkit.inventory.EquipmentSlot[]{org.bukkit.inventory.EquipmentSlot.HEAD,
                        org.bukkit.inventory.EquipmentSlot.CHEST, org.bukkit.inventory.EquipmentSlot.LEGS, org.bukkit.inventory.EquipmentSlot.FEET,
                        org.bukkit.inventory.EquipmentSlot.HAND, org.bukkit.inventory.EquipmentSlot.OFF_HAND}) {
                    ItemStack shown = last ? p.getInventory().getItem(slot) : none;
                    for (Player o : Bukkit.getOnlinePlayers()) if (!o.equals(p)) o.sendEquipmentChange(p, slot, shown);
                }
            }, i);
        }
    }

    /** Saved on the player first, so a crash or relog can never lose it. */
    private void stashArmour(Player p) {
        returnArmour(p);
        p.getPersistentDataContainer().set(new NamespacedKey(plugin, "vanished_armour"), PersistentDataType.BYTE_ARRAY,
                ItemStack.serializeItemsAsBytes(p.getInventory().getArmorContents()));
        p.getInventory().setArmorContents(new ItemStack[4]);
    }

    private ItemStack[] takeStash(Player p) {
        NamespacedKey key = new NamespacedKey(plugin, "vanished_armour");
        byte[] data = p.getPersistentDataContainer().get(key, PersistentDataType.BYTE_ARRAY);
        if (data == null) return null;
        p.getPersistentDataContainer().remove(key);
        return ItemStack.deserializeItemsFromBytes(data);
    }

    private void returnArmour(Player p) {
        ItemStack[] saved = takeStash(p);
        if (saved == null) return;
        ItemStack[] now = p.getInventory().getArmorContents();
        for (int i = 0; i < 4; i++) {
            if (saved[i] == null || saved[i].getType().isAir()) continue;
            if (now[i] != null && !now[i].getType().isAir()) Economy.give(p, now[i]);
            now[i] = saved[i];
        }
        p.getInventory().setArmorContents(now);
    }

    @EventHandler public void vanishDeath(PlayerDeathEvent ev) {
        if (ev.getKeepInventory()) { returnArmour(ev.getEntity()); return; }
        ItemStack[] saved = takeStash(ev.getEntity());
        if (saved != null) for (ItemStack s : saved) if (s != null && !s.getType().isAir()) ev.getDrops().add(s);
    }
    @EventHandler public void vanishQuit(PlayerQuitEvent ev) { returnArmour(ev.getPlayer()); }
    @EventHandler public void vanishJoin(PlayerJoinEvent ev) { returnArmour(ev.getPlayer()); }

    // ghosts are helpless: no inventories, commands, spectating or teleports
    private boolean ghost(Entity e) { return souls.containsKey(e.getUniqueId()); }
    @EventHandler public void ghostInventory(org.bukkit.event.inventory.InventoryOpenEvent ev) { if (ghost(ev.getPlayer())) ev.setCancelled(true); }
    @EventHandler public void ghostClick(org.bukkit.event.inventory.InventoryClickEvent ev) { if (ghost(ev.getWhoClicked())) ev.setCancelled(true); }
    @EventHandler public void ghostTouchAt(PlayerInteractAtEntityEvent ev) { if (ghost(ev.getPlayer())) ev.setCancelled(true); }
    @EventHandler public void ghostCommand(PlayerCommandPreprocessEvent ev) { if (ghost(ev.getPlayer())) ev.setCancelled(true); }
    @EventHandler public void ghostUse(PlayerInteractEvent ev) { if (ghost(ev.getPlayer())) ev.setCancelled(true); }
    @EventHandler public void ghostTouch(PlayerInteractEntityEvent ev) { if (ghost(ev.getPlayer())) ev.setCancelled(true); }
    @EventHandler public void ghostSpectate(com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent ev) {
        if (ghost(ev.getPlayer())) ev.setCancelled(true);
    }

    @EventHandler public void dismount(EntityDismountEvent ev) {
        if (temporary.contains(ev.getDismounted()) && ev.getDismounted().isValid()) ev.setCancelled(true);
    }
    @EventHandler public void boatHit(VehicleDamageEvent ev) { if (temporary.contains(ev.getVehicle())) ev.setCancelled(true); }

    /** Dendro power 2: a display-only tree, so the victim can still be hit. */
    void seed(Player p, Location at) {
        for (LivingEntity t : plugin.powers.enemies(p, at, 5)) {
            plugin.mythics.root(t, 4000);
            Powers.effect(t, PotionEffectType.POISON, 4, 2);
            Powers.effect(t, PotionEffectType.WEAKNESS, 4, 1);
            Location base = t.getLocation();
            base.setYaw(0);
            base.setPitch(0);
            List<Entity> tree = new ArrayList<>();
            for (double[] part : new double[][]{{-0.75, 0, -0.2}, {0.35, 0, -0.2}, {-0.2, 0, -0.75}, {-0.2, 0, 0.35}, {-0.5, 2, -0.5}}) {
                boolean crown = part[1] > 0;
                tree.add(base.getWorld().spawn(base.clone().add(part[0], part[1], part[2]), BlockDisplay.class, d -> {
                    d.setBlock((crown ? Material.OAK_LEAVES : Material.OAK_LOG).createBlockData());
                    var shape = d.getTransformation();
                    if (!crown) shape.getScale().set(0.4f, 2f, 0.4f);
                    d.setTransformation(shape);
                    d.setPersistent(false);
                }));
            }
            temporary.addAll(tree);
            Bukkit.getScheduler().runTaskLater(plugin, () -> tree.forEach(x -> { x.remove(); temporary.remove(x); }), 80L);
        }
    }

    // ---- Soul Bound ----

    void bind(Player p, boolean boosted) {
        binding.put(p.getUniqueId(), System.currentTimeMillis() + 15_000);
        if (boosted) boostedBind.add(p.getUniqueId());
        else boostedBind.remove(p.getUniqueId());
    }

    private void release(UUID id) {
        Soul soul = souls.remove(id);
        if (soul == null) return;
        Player v = soul.victim;
        v.setGameMode(soul.mode);
        v.getPersistentDataContainer().remove(soulKey);
        v.teleport(soul.body.getLocation());
        soul.body.remove();
        if (soul.damage > 0 && !v.isDead()) {
            v.setNoDamageTicks(0);
            v.damage(soul.damage, soul.attacker != null && soul.attacker.isValid() ? soul.attacker : null);
        }
    }

    private void separate(Player v, long ticks) {
        ArmorStand body = v.getWorld().spawn(v.getLocation(), ArmorStand.class, a -> {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(v);
            head.setItemMeta(meta);
            a.getEquipment().setHelmet(head);
            a.getEquipment().setChestplate(new ItemStack(Material.LEATHER_CHESTPLATE));
            a.getEquipment().setLeggings(new ItemStack(Material.LEATHER_LEGGINGS));
            a.getEquipment().setBoots(new ItemStack(Material.LEATHER_BOOTS));
            a.setArms(true);
            a.setBasePlate(false);
            a.setGravity(false);
            a.setPersistent(false);
            a.customName(Component.text(v.getName() + "'s body", NamedTextColor.DARK_AQUA));
            a.setCustomNameVisible(true);
        });
        Soul soul = new Soul(v, body);
        souls.put(v.getUniqueId(), soul);
        v.getPersistentDataContainer().set(soulKey, PersistentDataType.STRING, soul.mode.name());
        v.closeInventory();
        v.setGameMode(GameMode.SPECTATOR);
        new BukkitRunnable() {
            @Override public void run() {
                if (souls.get(v.getUniqueId()) != soul || !v.isOnline()) { cancel(); return; }
                if (v.getSpectatorTarget() != null) v.setSpectatorTarget(null);
                if (v.getOpenInventory().getTopInventory().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING) v.closeInventory();
            }
        }.runTaskTimer(plugin, 1L, 1L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (souls.get(v.getUniqueId()) == soul) release(v.getUniqueId()); }, ticks);
    }

    @EventHandler public void ghostMove(PlayerMoveEvent ev) {
        Soul soul = souls.get(ev.getPlayer().getUniqueId());
        if (soul == null || !ev.getTo().getWorld().equals(soul.body.getWorld())) return;
        Location to = ev.getTo();
        if (to.getY() < soul.body.getLocation().getY() - 0.2 || !to.getBlock().isPassable() || !to.clone().add(0, 1.6, 0).getBlock().isPassable()
                || to.distanceSquared(soul.body.getLocation()) > 100) ev.setCancelled(true);
    }

    @EventHandler public void ghostTeleport(PlayerTeleportEvent ev) {
        if (ghost(ev.getPlayer()) && ev.getCause() != PlayerTeleportEvent.TeleportCause.PLUGIN) ev.setCancelled(true);
    }

    @EventHandler public void quit(PlayerQuitEvent ev) {
        release(ev.getPlayer().getUniqueId());
        if (canJump.remove(ev.getPlayer().getUniqueId())) ev.getPlayer().setAllowFlight(false);
    }

    /** Restores the game mode if the server stopped while a soul was out. */
    @EventHandler public void join(PlayerJoinEvent ev) {
        String mode = ev.getPlayer().getPersistentDataContainer().get(soulKey, PersistentDataType.STRING);
        if (mode == null) return;
        ev.getPlayer().setGameMode(GameMode.valueOf(mode));
        ev.getPlayer().getPersistentDataContainer().remove(soulKey);
    }

    // ---- hits, clicks, shop ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true) public void hit(EntityDamageByEntityEvent ev) {
        if (ev.getDamager() instanceof Firework f && f.getPersistentDataContainer().has(rocket, PersistentDataType.BYTE)) {
            ev.setCancelled(true);
            return;
        }
        for (Soul soul : souls.values()) {
            if (!soul.body.equals(ev.getEntity())) continue;
            ev.setCancelled(true);
            if (ev.getDamager().equals(soul.victim)) return;
            soul.damage += ev.getDamage();
            soul.attacker = ev.getDamager();
            soul.body.getWorld().spawnParticle(Particle.CRIT, soul.body.getLocation().add(0, 1, 0), 20, 0.3, 0.5, 0.3, 0.1);
            soul.body.getWorld().playSound(soul.body.getLocation(), Sound.ENTITY_PLAYER_HURT, 1f, 1f);
            return;
        }
        if (plugin.powers.abilityDamage || ev.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || !(ev.getDamager() instanceof Player p) || !(ev.getEntity() instanceof LivingEntity t)) return;
        throwDagger(p);
        if (on(downdraft, p)) {
            downdraft.remove(p.getUniqueId());
            fling(p, t);
        }
        if (t instanceof Player v && on(binding, p) && !souls.containsKey(v.getUniqueId()) && Powers.enemy(p, v)) {
            binding.remove(p.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> { if (v.isOnline() && !v.isDead()) separate(v, boostedBind.contains(p.getUniqueId()) ? 90L : 60L); });
        }
    }

    @EventHandler public void leftClick(PlayerInteractEvent ev) { if (ev.getAction().isLeftClick()) throwDagger(ev.getPlayer()); }

    private boolean isShop(Entity e) { return e.getPersistentDataContainer().has(shop, PersistentDataType.BYTE); }

    @EventHandler public void openShop(PlayerInteractEntityEvent ev) {
        if (!isShop(ev.getRightClicked())) return;
        ev.setCancelled(true);
        plugin.economy.open(ev.getPlayer(), "main");
    }
    @EventHandler public void shopDamage(EntityDamageEvent ev) { if (isShop(ev.getEntity())) ev.setCancelled(true); }
    @EventHandler public void shopRide(VehicleEnterEvent ev) { if (isShop(ev.getEntered())) ev.setCancelled(true); }
    @EventHandler public void shopChange(EntityTransformEvent ev) { if (isShop(ev.getEntity())) ev.setCancelled(true); }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p) || !p.isOp() || args.length != 1) return false;
        if (args[0].equalsIgnoreCase("remove")) {
            p.getNearbyEntities(5, 5, 5).stream().filter(this::isShop).forEach(Entity::remove);
            return true;
        }
        if (!args[0].equalsIgnoreCase("spawn")) return false;
        p.getWorld().spawn(p.getLocation(), Villager.class, v -> {
            v.getPersistentDataContainer().set(shop, PersistentDataType.BYTE, (byte) 1);
            v.customName(Component.text("Shop Owner", NamedTextColor.GOLD).decorate(TextDecoration.BOLD));
            v.setCustomNameVisible(true);
            v.setGlowing(true);
            v.setAI(false);
            v.setGravity(false);
            v.setInvulnerable(true);
            v.setCollidable(false);
            v.setSilent(true);
            v.setRemoveWhenFarAway(false);
            v.setPersistent(true);
        });
        return true;
    }

    /** Twice a second: double jump and the sculk passive. */
    void tick(Player p) {
        Element own = plugin.element(p);
        var health = p.getAttribute(Attribute.MAX_HEALTH);
        NamespacedKey frail = new NamespacedKey(plugin, "frail");
        if (health != null) {
            if ((own == Element.ARCANE || own == Element.WYRM) && health.getModifier(frail) == null)
                health.addTransientModifier(new AttributeModifier(frail, -2, AttributeModifier.Operation.ADD_NUMBER));
            else if (own != Element.ARCANE && own != Element.WYRM) health.removeModifier(frail);
        }
        if ((own == Element.EMBER && plugin.curses.waterProtection(p) == 0 || own == Element.VOLT) && !p.isDead() && p.isInWater()
                && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)) {
            p.damage(1); // 1 heart a second
        }
        Element e = plugin.progress.passive(p);
        boolean survival = p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
        if (e == Element.GALE && survival) {
            if (!on(jump, p) && !p.getAllowFlight()) { p.setAllowFlight(true); canJump.add(p.getUniqueId()); }
        } else if (canJump.remove(p.getUniqueId()) && survival) {
            p.setAllowFlight(false);
        }
        boolean near = false;
        if (e == Element.UMBRA) {
            var at = p.getLocation().getBlock();
            for (int x = -4; x <= 4 && !near; x++)
                for (int y = -2; y <= 2 && !near; y++)
                    for (int z = -4; z <= 4 && !near; z++)
                        near = at.getRelative(x, y, z).getType().name().startsWith("SCULK");
        }
        var damage = p.getAttribute(Attribute.ATTACK_DAMAGE);
        if (damage == null) return;
        if (near) {
            Powers.effect(p, PotionEffectType.HASTE, 2, 2);
            if (damage.getModifier(sculk) == null)
                damage.addTransientModifier(new AttributeModifier(sculk, 1, AttributeModifier.Operation.ADD_NUMBER));
        } else damage.removeModifier(sculk);
    }

    @EventHandler public void doubleJump(PlayerToggleFlightEvent ev) {
        Player p = ev.getPlayer();
        if (!ev.isFlying() || !canJump.remove(p.getUniqueId())) return;
        ev.setCancelled(true);
        p.setAllowFlight(false);
        jump.put(p.getUniqueId(), System.currentTimeMillis() + 8_000);
        p.setVelocity(p.getLocation().getDirection().multiply(0.6).setY(0.9));
        p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 30, 0.4, 0.1, 0.4, 0.05);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BREEZE_JUMP, 1f, 1f);
    }

    void shutdown() {
        new ArrayList<>(souls.keySet()).forEach(this::release);
        temporary.forEach(Entity::remove);
    }
}
