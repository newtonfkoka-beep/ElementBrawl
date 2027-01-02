package me.brawl;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Bow beams, temporary dual wielding and the trident's thunderstorm. */
public class Arsenal implements Listener {
    private final BrawlPlugin plugin;
    private final NamespacedKey phantom, offhand;
    private final Map<UUID, Long> storms = new HashMap<>();
    private final Map<World, boolean[]> weather = new HashMap<>();
    private final Set<Entity> props = new HashSet<>();

    Arsenal(BrawlPlugin plugin) {
        this.plugin = plugin;
        phantom = new NamespacedKey(plugin, "phantom_sword");
        offhand = new NamespacedKey(plugin, "stashed_offhand");
    }

    // ---- bow: three beams ----

    void beams(Player p) {
        for (int i = 0; i < 3; i++)
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline() && !p.isDead()) beam(p); }, i * 12L);
    }

    private BlockDisplay slab(Location at, Material material, float width, float length) {
        BlockDisplay d = at.getWorld().spawn(at, BlockDisplay.class, b -> {
            b.setBlock(material.createBlockData());
            b.setTransformation(new Transformation(new Vector3f(-width / 2, -width / 2, 0), new Quaternionf(),
                    new Vector3f(width, width, length), new Quaternionf()));
            b.setBrightness(new Display.Brightness(15, 15));
            b.setPersistent(false);
        });
        props.add(d);
        return d;
    }

    private void beam(Player p) {
        Location eye = p.getEyeLocation().subtract(0, 0.4, 0);
        var dir = eye.getDirection();
        var wall = p.rayTraceBlocks(30);
        double length = wall == null ? 30 : Math.max(2, wall.getHitPosition().distance(eye.toVector()));
        Location start = eye.clone().add(dir.clone().multiply(1.5));
        float reach = (float) Math.max(1, length - 1.5);
        BlockDisplay core = slab(start, Material.RED_CONCRETE, 0.8f, reach);
        BlockDisplay shell = slab(start, Material.WHITE_STAINED_GLASS, 1.35f, reach);
        p.getWorld().playSound(eye, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.2f, 1.5f);
        Set<UUID> done = new HashSet<>();
        for (double d = 1; d <= length; d += 1) {
            for (LivingEntity t : plugin.powers.enemies(p, eye.clone().add(dir.clone().multiply(d)), 1.2)) {
                if (!done.add(t.getUniqueId())) continue;
                if (t instanceof Player o) o.clearActiveItem();
                plugin.weapons.strike(p, t, Weapon.BOW, 4);
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            core.remove();
            shell.remove();
            props.remove(core);
            props.remove(shell);
        }, 9L);
    }

    // ---- trident: a real thunderstorm for 20 seconds ----

    boolean storming(Player p) {
        return storms.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis() || p.getWorld().isThundering();
    }

    void storm(Player p) {
        storms.put(p.getUniqueId(), System.currentTimeMillis() + 20_000);
        World w = p.getWorld();
        if (w.getEnvironment() != World.Environment.NORMAL) return; // no weather there, hits still strike
        weather.putIfAbsent(w, new boolean[]{w.hasStorm(), w.isThundering()});
        w.setStorm(true);
        w.setThundering(true);
        w.setWeatherDuration(400);
        w.setThunderDuration(400);
        w.playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 3f, 0.8f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (storms.values().stream().noneMatch(end -> end > System.currentTimeMillis() + 500)) restore(w);
        }, 401L);
    }

    private void restore(World w) {
        boolean[] old = weather.remove(w);
        if (old == null) return;
        w.setStorm(old[0]);
        w.setThundering(old[1]);
    }

    // ---- sword: a borrowed second blade ----

    private boolean isPhantom(ItemStack s) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(phantom, PersistentDataType.BYTE);
    }

    void dualWield(Player p) {
        restoreHand(p);
        ItemStack copy = p.getInventory().getItemInMainHand().clone();
        if (copy.getType().isAir()) return;
        var meta = copy.getItemMeta();
        meta.getPersistentDataContainer().set(phantom, PersistentDataType.BYTE, (byte) 1);
        copy.setItemMeta(meta);
        p.getPersistentDataContainer().set(offhand, PersistentDataType.BYTE_ARRAY,
                ItemStack.serializeItemsAsBytes(new ItemStack[]{p.getInventory().getItemInOffHand()}));
        p.getInventory().setItemInOffHand(copy);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) restoreHand(p); }, 160L);
    }

    private ItemStack takeStash(Player p) {
        byte[] data = p.getPersistentDataContainer().get(offhand, PersistentDataType.BYTE_ARRAY);
        if (data == null) return null;
        p.getPersistentDataContainer().remove(offhand);
        return ItemStack.deserializeItemsFromBytes(data)[0];
    }

    /** Destroys every borrowed blade and gives the shield (or whatever was there) back. */
    private void restoreHand(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) if (isPhantom(inv.getItem(i))) inv.setItem(i, null);
        if (isPhantom(p.getItemOnCursor())) p.setItemOnCursor(null);
        ItemStack old = takeStash(p);
        if (old == null || old.getType().isAir()) return;
        if (inv.getItemInOffHand().getType().isAir()) inv.setItemInOffHand(old);
        else Economy.give(p, old);
    }

    @EventHandler public void drop(PlayerDropItemEvent ev) { if (isPhantom(ev.getItemDrop().getItemStack())) ev.setCancelled(true); }
    @EventHandler public void swap(PlayerSwapHandItemsEvent ev) {
        if (isPhantom(ev.getMainHandItem()) || isPhantom(ev.getOffHandItem())) ev.setCancelled(true);
    }
    @EventHandler public void click(InventoryClickEvent ev) {
        Player p = (Player) ev.getWhoClicked();
        ItemStack hot = ev.getHotbarButton() >= 0 ? p.getInventory().getItem(ev.getHotbarButton()) : null;
        if (isPhantom(ev.getCurrentItem()) || isPhantom(ev.getCursor()) || isPhantom(hot)
                || ev.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND && isPhantom(p.getInventory().getItemInOffHand()))
            ev.setCancelled(true);
    }
    @EventHandler public void death(PlayerDeathEvent ev) {
        if (ev.getKeepInventory()) { restoreHand(ev.getEntity()); return; }
        ev.getDrops().removeIf(this::isPhantom);
        ItemStack old = takeStash(ev.getEntity());
        if (old != null && !old.getType().isAir()) ev.getDrops().add(old);
    }
    @EventHandler public void quit(PlayerQuitEvent ev) { restoreHand(ev.getPlayer()); }
    @EventHandler public void join(PlayerJoinEvent ev) { restoreHand(ev.getPlayer()); }

    void shutdown() {
        Bukkit.getOnlinePlayers().forEach(this::restoreHand);
        new ArrayList<>(weather.keySet()).forEach(this::restore);
        props.forEach(Entity::remove);
    }
}
