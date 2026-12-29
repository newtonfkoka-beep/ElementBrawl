package me.brawl;

import java.io.File;
import java.io.IOException;
import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;

/** Aghanim ownership: killers take them, other deaths leave a glowing barrel shrine. */
public class Shrines implements Listener {
    private record Shrine(Element element, Block block, BlockDisplay glow, BlockDisplay beam, BossBar bar) {}

    private final BrawlPlugin plugin;
    private final File file;
    private final YamlConfiguration data;
    private final Map<String, Shrine> shrines = new HashMap<>();
    private final Set<UUID> marked = new HashSet<>();
    private final Map<String, org.bukkit.entity.ItemDisplay> scepters = new HashMap<>();

    Shrines(BrawlPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "shrines.yml");
        data = YamlConfiguration.loadConfiguration(file);
        for (String id : data.getKeys(false)) {
            Location at = data.getLocation(id + ".at");
            String name = data.getString(id + ".element");
            if (at != null && at.getWorld() != null) show(id, "NONE".equals(name) ? null : Element.valueOf(name), at.getBlock());
        }
    }

    private void save() {
        try { data.save(file); } catch (IOException e) { plugin.getLogger().warning("Could not save shrines: " + e.getMessage()); }
    }

    private void show(String id, Element e, Block block) {
        block.setType(Material.BARREL, false);
        BlockDisplay glow = block.getWorld().spawn(block.getLocation().add(-0.005, -0.005, -0.005), BlockDisplay.class, d -> {
            d.setBlock(Material.BARREL.createBlockData());
            var shape = d.getTransformation();
            shape.getScale().set(1.01f, 1.01f, 1.01f);
            d.setTransformation(shape);
            d.setGlowing(true);
            d.setGlowColorOverride(e == null ? Color.AQUA : Color.fromRGB(e.color.value()));
            d.setViewRange(8f);
            d.setPersistent(false);
        });
        BlockDisplay beam = block.getWorld().spawn(block.getLocation().add(0.35, 1, 0.35), BlockDisplay.class, d -> {
            d.setBlock(Material.SEA_LANTERN.createBlockData());
            var shape = d.getTransformation();
            shape.getScale().set(0.3f, 256f, 0.3f);
            d.setTransformation(shape);
            d.setViewRange(16f);
            d.setPersistent(false);
        });
        block.getChunk().addPluginChunkTicket(plugin);
        if (e == null) scepters.put(id, block.getWorld().spawn(block.getLocation().add(0.5, 1.8, 0.5), org.bukkit.entity.ItemDisplay.class, d -> {
            ItemStack icon = new ItemStack(Material.PAPER);
            var meta = icon.getItemMeta();
            meta.setItemModel(new NamespacedKey("brawl", "aghanim_scepter"));
            icon.setItemMeta(meta);
            d.setItemStack(icon);
            d.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
            d.setPersistent(false);
        }));
        BossBar bar = BossBar.bossBar(Component.text((e == null ? "Aghanim's Scepter" : e.title + " Aghanim") + " at " + block.getX() + " " + block.getY() + " "
                + block.getZ() + " (" + block.getWorld().getName() + ")", e == null ? NamedTextColor.AQUA : e.color), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        Bukkit.getOnlinePlayers().forEach(p -> p.showBossBar(bar));
        shrines.put(id, new Shrine(e, block, glow, beam, bar));
    }

    void createScepter(Location at) { create(null, at); }

    boolean take(String id) {
        Shrine s = shrines.remove(id);
        if (s == null) return false;
        s.block().setType(Material.AIR);
        s.glow().remove();
        s.beam().remove();
        var floating = scepters.remove(id);
        if (floating != null) floating.remove();
        s.block().getChunk().removePluginChunkTicket(plugin);
        Bukkit.getOnlinePlayers().forEach(p -> p.hideBossBar(s.bar()));
        data.set(id, null);
        save();
        return true;
    }

    private void create(Element e, Location death) {
        World w = death.getWorld();
        int y = Math.max(w.getMinHeight() + 1, Math.min(w.getMaxHeight() - 2, death.getBlockY()));
        Block block = w.getBlockAt(death.getBlockX(), y, death.getBlockZ());
        // never overwrite a player's block
        while (!block.getType().isAir() && !block.isLiquid() && block.getY() < w.getMaxHeight() - 1) block = block.getRelative(0, 1, 0);
        String id = UUID.randomUUID().toString();
        data.set(id + ".element", e == null ? "NONE" : e.name());
        data.set(id + ".at", block.getLocation());
        save();
        show(id, e, block);
    }

    @EventHandler(priority = EventPriority.HIGH) public void death(PlayerDeathEvent ev) {
        Player victim = ev.getEntity(), killer = victim.getKiller();
        List<ItemStack> source = ev.getKeepInventory() ? Arrays.asList(victim.getInventory().getContents()) : ev.getDrops();
        List<Element> lost = new ArrayList<>();
        for (ItemStack item : source) {
            Element e = plugin.mythics.elementOf(item);
            if (e != null) lost.add(e);
        }
        if (lost.isEmpty()) return;
        ev.getDrops().removeIf(i -> plugin.mythics.elementOf(i) != null);
        for (ItemStack item : victim.getInventory().getContents())
            if (plugin.mythics.elementOf(item) != null) victim.getInventory().removeItem(item);
        for (Element e : lost) {
            if (killer != null && !killer.equals(victim)) {
                force(killer, plugin.mythics.item(e));
                Bukkit.broadcast(Component.text(killer.getName() + " took the " + e.title + " Aghanim from " + victim.getName(), e.color));
            } else create(e, victim.getLocation());
        }
    }

    /** Full inventory: the item in the last hotbar slot is dropped to make room. */
    void force(Player p, ItemStack item) {
        if (p.getInventory().addItem(item).isEmpty()) return;
        for (int slot = 8; slot >= 0; slot--) {
            ItemStack old = p.getInventory().getItem(slot);
            if (plugin.mythics.elementOf(old) != null) continue;
            if (old != null) p.getWorld().dropItemNaturally(p.getLocation(), old);
            p.getInventory().setItem(slot, item);
            return;
        }
        p.getWorld().dropItemNaturally(p.getLocation(), item);
    }

    @EventHandler public void claim(PlayerInteractEvent ev) {
        if (ev.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        for (var entry : shrines.entrySet()) {
            Shrine s = entry.getValue();
            if (!s.block().equals(ev.getClickedBlock())) continue;
            ev.setCancelled(true);
            if (s.element() == null) plugin.event.openChoice(ev.getPlayer(), entry.getKey());
            else {
                force(ev.getPlayer(), plugin.mythics.item(s.element()));
                Bukkit.broadcast(Component.text(ev.getPlayer().getName() + " claimed the " + s.element().title + " Aghanim", s.element().color));
                take(entry.getKey());
            }
            return;
        }
    }

    private boolean isShrine(Block b) { return shrines.values().stream().anyMatch(s -> s.block().equals(b)); }

    @EventHandler public void broke(BlockBreakEvent ev) { if (isShrine(ev.getBlock())) ev.setCancelled(true); }
    @EventHandler public void boom(EntityExplodeEvent ev) { ev.blockList().removeIf(this::isShrine); }
    @EventHandler public void boom2(BlockExplodeEvent ev) { ev.blockList().removeIf(this::isShrine); }
    @EventHandler public void push(BlockPistonExtendEvent ev) { if (ev.getBlocks().stream().anyMatch(this::isShrine)) ev.setCancelled(true); }
    @EventHandler public void pull(BlockPistonRetractEvent ev) { if (ev.getBlocks().stream().anyMatch(this::isShrine)) ev.setCancelled(true); }
    @EventHandler public void join(PlayerJoinEvent ev) { shrines.values().forEach(s -> ev.getPlayer().showBossBar(s.bar())); }

    /** Once a second: holders glow and are highlighted on the tab list. */
    void tick(Player p) {
        Element held = null;
        for (ItemStack item : p.getInventory().getContents()) {
            Element e = plugin.mythics.elementOf(item);
            if (e != null) held = e;
        }
        if (held != null) {
            marked.add(p.getUniqueId());
            p.setGlowing(true);
            p.playerListName(Component.text("\u2726 " + p.getName() + " \u2726", held.color).decorate(TextDecoration.BOLD));
        } else if (marked.remove(p.getUniqueId())) {
            p.setGlowing(false);
            p.playerListName(null);
        }
    }

    void shutdown() { scepters.values().forEach(org.bukkit.entity.Entity::remove); shrines.values().forEach(s -> { s.glow().remove(); s.beam().remove(); }); }
}
