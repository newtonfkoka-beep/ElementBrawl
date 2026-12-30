package me.brawl;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Neutral until hit. Tiers 1-4: leather, chainmail, iron, diamond. */
public class Creeps implements Listener, CommandExecutor {
    private static final String[] ARMOR = {"LEATHER", "CHAINMAIL", "IRON", "DIAMOND"};
    private static final String[] MELEE = {"WOODEN", "STONE", "IRON", "DIAMOND"};
    private static final long[] REWARD = {10, 25, 60, 150};
    private static final double[] HEALTH = {20, 26, 32, 40};

    private final BrawlPlugin plugin;
    private final NamespacedKey tierKey;
    private final Map<UUID, UUID> angryAt = new HashMap<>();

    Creeps(BrawlPlugin plugin) {
        this.plugin = plugin;
        tierKey = new NamespacedKey(plugin, "creep");
    }

    private Integer tier(Entity e) { return e.getPersistentDataContainer().get(tierKey, PersistentDataType.INTEGER); }

    /** Runs every 10 seconds: keeps a few creeps around each player. */
    void spawnWave() {
        var random = ThreadLocalRandom.current();
        for (Player p : Bukkit.getOnlinePlayers()) {
            World w = p.getWorld();
            if (w.getDifficulty() == Difficulty.PEACEFUL || p.getGameMode() == GameMode.SPECTATOR) continue;
            int cap = switch (w.getDifficulty()) { case EASY -> 3; case NORMAL -> 5; default -> 7; };
            long near = p.getNearbyEntities(64, 32, 64).stream().filter(e -> tier(e) != null).count();
            if (near >= cap) continue;
            double angle = random.nextDouble(Math.PI * 2), distance = random.nextDouble(24, 48);
            int x = p.getLocation().getBlockX() + (int) (Math.cos(angle) * distance);
            int z = p.getLocation().getBlockZ() + (int) (Math.sin(angle) * distance);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            Location at = ground(w, x, p.getLocation().getBlockY(), z);
            if (at != null) spawn(at, rollTier(w.getDifficulty()));
        }
    }

    /** Works on the surface, in caves and in the Nether. */
    private Location ground(World w, int x, int y, int z) {
        for (int dy = 12; dy >= -12; dy--) {
            if (y + dy <= w.getMinHeight() || y + dy >= w.getMaxHeight() - 2) continue;
            Block floor = w.getBlockAt(x, y + dy - 1, z), feet = w.getBlockAt(x, y + dy, z), head = w.getBlockAt(x, y + dy + 1, z);
            if (floor.getType().isSolid() && feet.isPassable() && head.isPassable() && !feet.isLiquid() && !head.isLiquid())
                return feet.getLocation().add(0.5, 0, 0.5);
        }
        return null;
    }

    private int rollTier(Difficulty d) {
        int roll = ThreadLocalRandom.current().nextInt(100) + (d == Difficulty.HARD ? 10 : d == Difficulty.EASY ? -10 : 0);
        return roll < 20 ? 1 : roll < 45 ? 2 : roll < 75 ? 3 : 4;
    }

    void spawn(Location at, int tier) {
        var random = ThreadLocalRandom.current();
        int i = tier - 1;
        int style = random.nextInt(4); // sword, axe, bow, crossbow
        Class<? extends Monster> type = style == 2 ? Skeleton.class : style == 3 ? Pillager.class : Zombie.class;
        at.getWorld().spawn(at, type, mob -> {
            mob.getPersistentDataContainer().set(tierKey, PersistentDataType.INTEGER, tier);
            mob.customName(Component.text("Creep [Tier " + tier + "] $" + REWARD[i], NamedTextColor.GREEN));
            mob.setCustomNameVisible(true);
            mob.setCanPickupItems(false);
            var max = mob.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
            if (max != null) { max.setBaseValue(HEALTH[i]); mob.setHealth(HEALTH[i]); }
            if (mob instanceof Zombie zombie) { zombie.setAdult(); zombie.setShouldBurnInDay(false); }
            if (mob instanceof Skeleton skeleton) skeleton.setShouldBurnInDay(false);

            EntityEquipment gear = mob.getEquipment();
            gear.setHelmet(new ItemStack(Material.valueOf(ARMOR[i] + "_HELMET")));
            gear.setChestplate(new ItemStack(Material.valueOf(ARMOR[i] + "_CHESTPLATE")));
            gear.setLeggings(new ItemStack(Material.valueOf(ARMOR[i] + "_LEGGINGS")));
            gear.setBoots(new ItemStack(Material.valueOf(ARMOR[i] + "_BOOTS")));
            Material weapon = switch (style) {
                case 0 -> Material.valueOf(MELEE[i] + "_SWORD");
                case 1 -> Material.valueOf(MELEE[i] + "_AXE");
                case 2 -> Material.BOW;
                default -> Material.CROSSBOW;
            };
            gear.setItemInMainHand(new ItemStack(weapon));
            gear.setItemInOffHand(null);
            gear.setHelmetDropChance(0f);
            gear.setChestplateDropChance(0f);
            gear.setLeggingsDropChance(0f);
            gear.setBootsDropChance(0f);
            gear.setItemInMainHandDropChance(0f);
        });
    }

    @EventHandler(ignoreCancelled = true) public void target(EntityTargetEvent ev) {
        if (tier(ev.getEntity()) == null || ev.getTarget() == null) return;
        if (!ev.getTarget().getUniqueId().equals(angryAt.get(ev.getEntity().getUniqueId()))) ev.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void provoke(EntityDamageByEntityEvent ev) {
        if (!(ev.getEntity() instanceof Mob mob) || tier(mob) == null) return;
        Entity source = ev.getDamager();
        if (source instanceof Projectile shot && shot.getShooter() instanceof Entity shooter) source = shooter;
        if (!(source instanceof Player p)) return;
        angryAt.put(mob.getUniqueId(), p.getUniqueId());
        mob.setTarget(p);
    }

    // stop creeps turning into drowned, strays and so on
    @EventHandler public void transform(EntityTransformEvent ev) {
        if (tier(ev.getEntity()) != null) ev.setCancelled(true);
    }

    @EventHandler public void death(EntityDeathEvent ev) {
        LivingEntity mob = ev.getEntity();
        Integer tier = tier(mob);
        if (tier == null) return;
        angryAt.remove(mob.getUniqueId());
        ev.getDrops().clear();
        Player killer = mob.getKiller();
        if (killer == null) return;
        plugin.economy.add(killer, REWARD[tier - 1]);
        killer.sendMessage("+$" + REWARD[tier - 1]);
        EntityEquipment gear = mob.getEquipment();
        if (gear == null) return;
        for (ItemStack item : new ItemStack[]{gear.getHelmet(), gear.getChestplate(), gear.getLeggings(), gear.getBoots(), gear.getItemInMainHand()})
            if (item != null && !item.getType().isAir() && ThreadLocalRandom.current().nextDouble() < 0.02) ev.getDrops().add(item.clone());
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p) || !p.isOp()) return false;
        if (cmd.getName().equals("spawncreeps")) {
            if (args.length != 2 || !args[0].matches("[1-4]") || !args[1].matches("[1-9]|1[0-9]|20")) return false;
            for (int i = 0; i < Integer.parseInt(args[1]); i++)
                spawn(p.getLocation().add(ThreadLocalRandom.current().nextDouble(-4, 4), 0, ThreadLocalRandom.current().nextDouble(-4, 4)),
                        Integer.parseInt(args[0]));
            return true;
        }
        if (args.length != 1 || !args[0].matches("[1-4]")) return false;
        spawn(p.getLocation().add(p.getLocation().getDirection().setY(0).multiply(3)), Integer.parseInt(args[0]));
        return true;
    }
}
